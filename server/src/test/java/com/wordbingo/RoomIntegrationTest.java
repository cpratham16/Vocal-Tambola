package com.wordbingo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.Map;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties={"app.retention-hours=24","app.batch-answers=true","app.batch-presence=true"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "RUN_DB_TESTS", matches = "true")
class RoomIntegrationTest {
    private final org.springframework.web.client.RestTemplate http = new org.springframework.web.client.RestTemplate();

    @org.junit.jupiter.api.BeforeEach
    void connectToTestServer() {
        http.setUriTemplateHandler(new org.springframework.web.util.DefaultUriBuilderFactory("http://127.0.0.1:" + port));
        http.setErrorHandler(new org.springframework.web.client.NoOpResponseErrorHandler());
    }
    @Autowired com.wordbingo.service.GameOrchestrator games;
    @Autowired com.wordbingo.service.GameStore store;
    @Autowired com.wordbingo.service.AnswerWriter writer;
    @Autowired com.wordbingo.service.RoomService rooms;
    @Autowired org.springframework.transaction.support.TransactionTemplate transactions;
    @Autowired MutableClock clock;

    @org.springframework.boot.test.context.TestConfiguration
    static class TestClockConfig {
        @org.springframework.context.annotation.Bean @org.springframework.context.annotation.Primary
        MutableClock clock() { return new MutableClock(); }
    }
    static class MutableClock extends java.time.Clock {
        volatile long now = System.currentTimeMillis();
        public java.time.ZoneId getZone() { return java.time.ZoneOffset.UTC; }
        public java.time.Clock withZone(java.time.ZoneId zone) { return java.time.Clock.fixed(instant(), zone); }
        public java.time.Instant instant() { return java.time.Instant.ofEpochMilli(now); }
    }
    @Autowired JdbcTemplate db;
    @Autowired com.wordbingo.service.ActivePresence activePresence;
    @Autowired com.wordbingo.service.PresenceService presence;

    @Test void duplicateOwnerIsRefusedAndExistingGameSurvives() {
        var host = create();
        var code = host.get("roomCode");
        assertThat(db.queryForObject("select pg_try_advisory_xact_lock(78264011)",Boolean.class)).isFalse();
        assertThat(http.exchange("/api/rooms/" + code,HttpMethod.GET,bearer(host),String.class)
                .getStatusCode().value()).isEqualTo(200);
    }

    @Test void purgeOnlyDeletesExpiredRoomsAfterRetention() {
        var host = create();
        var stay = create();
        var id = java.util.UUID.fromString(host.get("playerId").toString());
        db.update("update rooms set status='EXPIRED', expires_at=now()-interval '23 hours' where code=?",host.get("roomCode"));
        presence.purge();
        assertThat(db.queryForObject("select count(*) from players where id=?",Integer.class,id)).isEqualTo(1);
        db.update("update rooms set expires_at=now()-interval '25 hours' where code=?",host.get("roomCode"));
        presence.purge();
        assertThat(db.queryForObject("select count(*) from players where id=?",Integer.class,id)).isZero();
        assertThat(db.queryForObject("select count(*) from rooms where code=?",Integer.class,stay.get("roomCode"))).isEqualTo(1);
    }

    @Test void outdatedPreparationIsFenced() {
        var host = create();
        String code = host.get("roomCode").toString();
        var id = java.util.UUID.fromString(host.get("playerId").toString());
        http.postForObject("/api/rooms/" + code + "/join", Map.of("displayName","Guest"), Map.class);
        var old = rooms.markGameStarted(code,id);
        games.fail(old);
        var fresh = rooms.markGameStarted(code,id);
        var bank = com.wordbingo.service.LlmService.offline("HARD",10,"SYNONYM",new java.util.Random(1));
        var grid = com.wordbingo.service.GridPolicy.forCount(10).build(bank,new java.util.Random(1));
        Boolean stale = transactions.execute(t -> store.begin(old,grid,bank,clock.now+5000));
        assertThat(stale).isFalse();
        games.fail(fresh);
        assertThat(db.queryForObject("select status from rooms where code=?",String.class,code)).isEqualTo("LOBBY");
    }

    @LocalServerPort int port;

    @Test void sharedBrowserContract() throws Exception {
        var mapper = new tools.jackson.databind.ObjectMapper();
        var fixture = mapper.readTree(getClass().getResourceAsStream("/room-contract.json"));
        var host = http.postForObject("/api/rooms", fixture.get("request"), Map.class);
        assertThat(host.keySet()).containsExactlyInAnyOrder(mapper.treeToValue(fixture.get("memberKeys"), String[].class));
        var body = http.exchange("/api/rooms/" + host.get("roomCode"), HttpMethod.GET, bearer(host), String.class).getBody();
        var expected = (tools.jackson.databind.node.ObjectNode) fixture.get("room");
        expected.put("roomCode",host.get("roomCode").toString());
        ((tools.jackson.databind.node.ObjectNode) expected.get("players").get(0)).put("playerId",host.get("playerId").toString());
        assertThat(mapper.readTree(body)).isEqualTo(expected);
    }

    Map<?, ?> create() {
        return http.postForObject("/api/rooms", Map.of("hostDisplayName", "Host", "maxPlayers", 20,
                "difficulty", "HARD", "questionCount", 10, "timePerQuestion", 10,
                "questionType", "SYNONYM"), Map.class);
    }

    HttpEntity<Void> bearer(Map<?, ?> user) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth((String) user.get("token"));
        return new HttpEntity<>(h);
    }

    @Test void requiresActiveRoomMembership() {
        var host = create();
        String path = "/api/rooms/" + host.get("roomCode");
        var other = create();
        var guest = http.postForObject(path + "/join", Map.of("displayName", " Guest "), Map.class);
        String results = "/api/game/" + host.get("roomCode") + "/results";
        assertThat(http.getForEntity(results,String.class).getStatusCode().value()).isEqualTo(401);
        assertThat(http.exchange(results,HttpMethod.GET,bearer(other),String.class).getStatusCode().value()).isEqualTo(403);
        assertThat(http.exchange(results,HttpMethod.GET,bearer(guest),String.class).getStatusCode().value()).isEqualTo(409);
        assertThat(http.getForEntity(path, String.class).getStatusCode().value()).isEqualTo(401);
        assertThat(http.exchange(path, HttpMethod.GET, bearer(other), String.class).getStatusCode().value()).isEqualTo(403);
        assertThat(http.exchange(path, HttpMethod.GET, bearer(host), String.class).getBody()).contains("\"isHost\":true");
        assertThat(http.exchange(path + "/start", HttpMethod.POST, bearer(guest), String.class).getStatusCode().value()).isEqualTo(403);
        assertThat(http.exchange(path + "/players/" + other.get("playerId"), HttpMethod.DELETE,
                bearer(host), String.class).getStatusCode().value()).isEqualTo(404);
        assertThat(http.exchange(path + "/players/" + guest.get("playerId"), HttpMethod.DELETE,
                bearer(host), String.class).getStatusCode().value()).isEqualTo(204);
        assertThat(http.exchange(path, HttpMethod.GET, bearer(guest), String.class).getStatusCode().value()).isEqualTo(403);
        assertThat(http.exchange(results,HttpMethod.GET,bearer(guest),String.class).getStatusCode().value()).isEqualTo(403);
    }

    @Test void customWordsSurviveHandoverWithoutLeakingTheBank() {
        var request = new java.util.HashMap<String,Object>(Map.of("hostDisplayName","Teacher",
                "maxPlayers",20,"difficulty","HARD","questionCount",10,"timePerQuestion",10,"questionType","MIXED"));
        request.put("vocabulary",VocabularyTest.list(9));
        assertThat(http.postForEntity("/api/rooms", request,String.class).getStatusCode().value()).isEqualTo(400);
        request.put("vocabulary",VocabularyTest.list(10));
        var host = http.postForObject("/api/rooms",request,Map.class);
        String code = host.get("roomCode").toString();
        String path = "/api/rooms/"+code;
        var deputy = http.postForObject(path+"/join",Map.of("displayName","Deputy"),Map.class);
        var learner = http.postForObject(path+"/join",Map.of("displayName","Learner"),Map.class);
        assertThat(http.exchange(path,HttpMethod.GET,bearer(learner),String.class).getBody())
                .contains("\"customVocabulary\":true").doesNotContain("Wordaa","Clueaa","Meaning.","customBank");
        presence.leave(code,java.util.UUID.fromString(host.get("playerId").toString()));
        var room = rooms.markGameStarted(code,java.util.UUID.fromString(deputy.get("playerId").toString()));
        games.initializeGame(room);
        var match = store.get(code,false);
        assertThat(match.cells()).contains("Wordaa","Wordaj");
        assertThat(match.questions().get(0).clueWord()).isEqualTo("Clueaa");
        assertThat(match.questions().get(1).clueType()).isEqualTo("ANTONYM");
        assertThat(http.exchange("/api/game/"+code+"/state",HttpMethod.GET,bearer(learner),String.class)
                .getBody()).doesNotContain("Clueaa","Meaning.","Example.","questions");
    }

    @Test void onlyHostCanReadAggregateLearnerResultsAfterFinish() {
        var host = create();
        String code = host.get("roomCode").toString();
        String path = "/api/game/"+code+"/insights";
        var hostId = java.util.UUID.fromString(host.get("playerId").toString());
        var guests = new java.util.ArrayList<Map>();
        for (int n=0;n<4;n++) guests.add(http.postForObject("/api/rooms/"+code+"/join",
                Map.of("displayName","Private"+n), Map.class));
        assertThat(http.getForEntity(path,String.class).getStatusCode().value()).isEqualTo(401);
        assertThat(http.exchange(path,HttpMethod.GET,bearer(create()),String.class).getStatusCode().value()).isEqualTo(403);
        assertThat(http.exchange(path,HttpMethod.GET,bearer(guests.get(0)),String.class).getStatusCode().value()).isEqualTo(403);
        var room = rooms.markGameStarted(code,hostId);
        var bank = com.wordbingo.service.LlmService.offline("HARD",10,"SYNONYM",new java.util.Random(42));
        var grid = com.wordbingo.service.GridPolicy.forCount(10).build(bank,new java.util.Random(12));
        transactions.executeWithoutResult(t -> store.begin(room,grid,bank,clock.now+5000));
        assertThat(http.exchange(path,HttpMethod.GET,bearer(host),String.class).getStatusCode().value()).isEqualTo(409);
        rooms.kickPlayer(code,java.util.UUID.fromString(guests.get(3).get("playerId").toString()),hostId);
        for (int round=1;round<=10;round++) {
            clock.now = store.get(code,false).deadline();
            games.advance(code);
            var game = store.get(code,false);
            if (round==1) {
                int cell = game.cells().indexOf(bank.questions().get(0).answer());
                for (int n=0;n<2;n++) {
                    var player = java.util.UUID.fromString(guests.get(n).get("playerId").toString());
                    assertThat(games.receiveAnswer(code,player,new com.wordbingo.service.GameOrchestrator.Answer(
                            game.id(),1,(cell+n)%20,java.util.UUID.randomUUID())).accepted()).isTrue();
                }
            }
            clock.now = game.deadline();
            games.advance(code);
        }
        var report = http.exchange(path,HttpMethod.GET,bearer(host),Map.class).getBody();
        assertThat(report.get("learners")).isEqualTo(3);
        var rounds = (java.util.List<?>)report.get("rounds");
        assertThat(rounds).hasSize(10);
        assertThat(rounds.get(0)).isEqualTo(Map.of("round",1,"correct",1,"skipped",1));
        assertThat(rounds.get(1)).isEqualTo(Map.of("round",2,"correct",0,"skipped",3));
        assertThat(report.toString()).doesNotContain("Private","playerId","selectedWord");
        assertThat(http.exchange(path,HttpMethod.GET,bearer(guests.get(0)),String.class).getStatusCode().value()).isEqualTo(403);
        db.update("update rooms set expires_at=now()-interval '1 minute' where code=?",code);
        assertThat(http.exchange(path,HttpMethod.GET,bearer(host),String.class).getStatusCode().value()).isEqualTo(403);
    }

    @Test void savesEveryRoundAndRestoresResults() {
        var host = create();
        String code = host.get("roomCode").toString();
        var hostId = java.util.UUID.fromString(host.get("playerId").toString());
        var guest = http.postForObject("/api/rooms/" + code + "/join", Map.of("displayName","Silent"), Map.class);
        var room = rooms.markGameStarted(code, hostId);
        var bank = com.wordbingo.service.LlmService.offline("HARD",10,"SYNONYM",new java.util.Random(42));
        var grid = com.wordbingo.service.GridPolicy.forCount(10).build(bank,new java.util.Random(12));
        transactions.executeWithoutResult(t -> store.begin(room,grid,bank,clock.now+5000));
        String path = "/api/game/" + code;
        assertThat(http.exchange(path+"/results",HttpMethod.GET,bearer(host),String.class).getStatusCode().value()).isEqualTo(409);
        for (int i=1;i<=10;i++) {
            clock.now = store.get(code,false).deadline();
            games.advance(code);
            var game = store.get(code,false);
            assertThat(game.round()).isEqualTo(i);
            if (i==1 || i==3) {
                var cmd = new com.wordbingo.service.GameOrchestrator.Answer(game.id(),i,
                        game.cells().indexOf(bank.questions().get(i-1).answer()),java.util.UUID.randomUUID());
                var pulse = http.postForEntity("/api/rooms/"+code+"/presence",bearer(guest),Map.class).getBody();
                assertThat(pulse.get("sessionId")).isEqualTo(game.id().toString());
                assertThat(pulse.get("playerCount")).isEqualTo(2);
                assertThat(((Number)pulse.get("revision")).longValue()).isEqualTo(game.revision());
                assertThat(pulse.keySet()).containsOnly("sessionId","status","revision","playerCount");
                assertThat(game.clue(i)).containsOnlyKeys("clueType","clueWord");
                for (int invalid : new int[]{-1, game.cells().size()}) {
                    var bad = new com.wordbingo.service.GameOrchestrator.Answer(game.id(),i,invalid,java.util.UUID.randomUUID());
                    assertThat(games.receiveAnswer(code,hostId,bad).reason()).isEqualTo("INVALID_CELL");
                }
                // Duplicate frames for the same player must serialize even with shared round locks.
                var first = CompletableFuture.supplyAsync(() -> games.receiveAnswer(code,hostId,cmd));
                var retry = CompletableFuture.supplyAsync(() -> games.receiveAnswer(code,hostId,cmd));
                assertThat(first.join().accepted()).isTrue();
                assertThat(retry.join().accepted()).isTrue();
                var changed = new com.wordbingo.service.GameOrchestrator.Answer(game.id(),i,
                        (cmd.cellIndex()+1)%game.cells().size(),cmd.commandId());
                assertThat(games.receiveAnswer(code,hostId,changed).reason()).isEqualTo("COMMAND_CONFLICT");
                assertThat(games.receiveAnswer(code,hostId,new com.wordbingo.service.GameOrchestrator.Answer(
                        game.id(),i,0,java.util.UUID.randomUUID())).accepted()).isFalse();
                var state = http.exchange(path+"/state",HttpMethod.GET,bearer(guest),String.class).getBody();
                assertThat(state).doesNotContain("myCell","correctAnswer","definition","totalScore");
            }
            clock.now = game.deadline();
            games.advance(code);
        }
        games.advance(code);
        var id = room.getAttemptId();
        assertThat(db.queryForObject("select count(*) from player_responses where session_id=?",Integer.class,id)).isEqualTo(20);
        assertThat(db.queryForObject("select count(*) from player_scores where session_id=?",Integer.class,id)).isEqualTo(2);
        assertThat(db.queryForObject("select count(*) from rooms r join game_sessions g on g.id=r.attempt_id where g.id=? and g.current_round=10 and r.status='FINISHED' and r.ended_at is not null and g.ended_at is not null",Integer.class,id)).isEqualTo(1);
        assertThat(activePresence.current(code,java.util.UUID.fromString(host.get("playerId").toString()))).isNull();
        String results = http.exchange(path+"/results",HttpMethod.GET,bearer(host),String.class).getBody();
        assertThat(results).contains("\"correctCount\":2","\"maxStreak\":1","\"totalScore\":320","Silent","definition");
        assertThat(http.exchange(path+"/results",HttpMethod.GET,bearer(guest),String.class).getBody())
                .contains("\"selectedWord\":null").doesNotContain("\"correct\":true","session_id");
        assertThat(http.exchange(path+"/insights",HttpMethod.GET,bearer(host),String.class).getBody())
                .contains("\"suppressed\":true").doesNotContain("rounds","learners");
        // A warm review must never bypass expiry or expose the previous caller's picks.
        db.update("update rooms set expires_at=now()-interval '1 minute' where code=?",code);
        assertThat(http.exchange(path+"/results",HttpMethod.GET,bearer(host),String.class)
                .getStatusCode().value()).isEqualTo(403);
    }

    @Test void concurrentHeartbeatsKeepMembershipAndRenewalPrivate() throws Exception {
        var first = create();
        var second = create();
        String a = first.get("roomCode").toString(), b = second.get("roomCode").toString();
        var id = java.util.UUID.fromString(first.get("playerId").toString());
        var other = java.util.UUID.fromString(second.get("playerId").toString());
        http.postForObject("/api/rooms/"+a+"/join",Map.of("displayName","Guest"),Map.class);
        var now = java.time.Instant.now();
        var pool = Executors.newFixedThreadPool(16);
        try {
            var tasks = new java.util.ArrayList<Callable<Boolean>>();
            for (int i=0; i<100; i++) {
                int type = i%4;
                tasks.add(() -> {
                    var member = new com.wordbingo.config.Membership.Member(
                            type==2 ? other : id, type>=2 ? b : a, now.plusSeconds(type==1 ? 60 : 3600));
                    if (type==3) {
                        org.assertj.core.api.Assertions.assertThatThrownBy(() -> presence.heartbeat(member))
                                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                                .hasMessageContaining("403");
                    } else {
                        var state = presence.heartbeat(member);
                        assertThat(state).containsEntry("playerCount",type==2 ? 1L : 2L)
                                .doesNotContainKeys("id","code","is_host");
                        assertThat(state.containsKey("token")).isEqualTo(type==1);
                    }
                    return true;
                });
            }
            for (var result : pool.invokeAll(tasks,10,TimeUnit.SECONDS)) assertThat(result.get()).isTrue();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void staleLobbySweepTransfersOwnershipAndPreservesRecentPlayers() {
        var host = create();
        String code = host.get("roomCode").toString();
        var hostId = java.util.UUID.fromString(host.get("playerId").toString());
        var guest = http.postForObject("/api/rooms/"+code+"/join",Map.of("displayName","Guest"),Map.class);
        var guestId = java.util.UUID.fromString(guest.get("playerId").toString());
        db.update("update players set last_seen_at=now()-interval '65 seconds' where id=?",hostId);
        presence.clean();
        var path = "/api/rooms/"+code+"/presence";
        assertThat(http.postForEntity(path,bearer(host),Map.class).getStatusCode().value()).isEqualTo(403);
        assertThat(http.postForEntity(path,bearer(guest),Map.class).getBody().get("playerCount")).isEqualTo(1);
        assertThat(db.queryForObject("select host_player_id from rooms where code=?",
                java.util.UUID.class,code)).isEqualTo(guestId);
    }

    @Test void rolledBackCountdownDoesNotPublishPresence() {
        var host = create();
        String code = host.get("roomCode").toString();
        var id = java.util.UUID.fromString(host.get("playerId").toString());
        http.postForObject("/api/rooms/"+code+"/join",Map.of("displayName","Guest"),Map.class);
        var room = rooms.markGameStarted(code,id);
        var bank = com.wordbingo.service.LlmService.offline("HARD",10,"SYNONYM",new java.util.Random(42));
        var grid = com.wordbingo.service.GridPolicy.forCount(10).build(bank,new java.util.Random(12));
        transactions.executeWithoutResult(t -> {
            assertThat(store.begin(room,grid,bank,clock.now+5000)).isTrue();
            assertThat(activePresence.current(code,id)).isNull();
            t.setRollbackOnly();
        });
        assertThat(activePresence.current(code,id)).isNull();
        assertThat(http.postForEntity("/api/rooms/"+code+"/presence",bearer(host),Map.class)
                .getBody().get("status")).isEqualTo("PREPARING");
    }

    @Test void checksDeadlineAndMembershipAtTheAnswerWrite() {
        var host = create();
        var code = host.get("roomCode").toString();
        var hostId = java.util.UUID.fromString(host.get("playerId").toString());
        var guest = http.postForObject("/api/rooms/"+code+"/join",Map.of("displayName","Guest"), Map.class);
        var guestId = java.util.UUID.fromString(guest.get("playerId").toString());
        var room = rooms.markGameStarted(code,hostId);
        var bank = com.wordbingo.service.LlmService.offline("HARD",10,"SYNONYM",new java.util.Random(42));
        var grid = com.wordbingo.service.GridPolicy.forCount(10).build(bank,new java.util.Random(12));
        transactions.executeWithoutResult(t -> store.begin(room,grid,bank,clock.now+5000));
        clock.now = store.get(code,false).deadline();
        games.advance(code);
        var game = store.get(code,false);
        var answer = new com.wordbingo.service.GameOrchestrator.Answer(game.id(),1,0,java.util.UUID.randomUUID());
        db.update("update players set last_seen_at=now()-interval '5 minutes' where id=?",guestId);
        var before = db.queryForObject("select last_seen_at from players where id=?",java.sql.Timestamp.class,guestId);
        String pulse = "/api/rooms/"+code+"/presence";
        assertThat(http.postForEntity(pulse,bearer(guest),Map.class).getStatusCode().value()).isEqualTo(200);
        assertThat(db.queryForObject("select last_seen_at from players where id=?",java.sql.Timestamp.class,guestId))
                .isEqualTo(before);
        assertThat(activePresence.current(code,guestId)).containsEntry("revision",game.revision())
                .containsEntry("playerCount",2).containsEntry("sessionId",game.id());
        assertThat(activePresence.current(code,java.util.UUID.randomUUID())).isNull();
        rooms.kickPlayer(code,guestId,hostId);
        assertThat(activePresence.current(code,guestId)).isNull();
        assertThat(http.postForEntity(pulse,bearer(host),Map.class).getBody().get("playerCount")).isEqualTo(1);
        assertThat(http.postForEntity(pulse,bearer(guest),Map.class).getStatusCode().value()).isEqualTo(403);
        assertThat(games.receiveAnswer(code,guestId,answer).reason()).isEqualTo("INVALID_SESSION");
        clock.now = game.deadline()-1;
        var valid = writer.submit(code,hostId,answer);
        var duplicate = writer.submit(code,hostId,answer);
        var removed = writer.submit(code,guestId,answer);
        assertThat(valid.orTimeout(3,TimeUnit.SECONDS).join().accepted()).isTrue();
        assertThat(duplicate.orTimeout(3,TimeUnit.SECONDS).join().accepted()).isTrue();
        assertThat(removed.orTimeout(3,TimeUnit.SECONDS).join().reason()).isEqualTo("INVALID_SESSION");
        assertThat(db.queryForObject("select received_ms from player_responses where command_id=?",
                Long.class,answer.commandId())).isEqualTo(clock.now);
        clock.now++;
        var late = new com.wordbingo.service.GameOrchestrator.Answer(game.id(),1,1,java.util.UUID.randomUUID());
        assertThat(games.receiveAnswer(code,hostId,late).reason()).isEqualTo("ROUND_CLOSED");
        assertThat(games.receiveAnswer(code,hostId,answer).accepted()).isTrue();
        assertThat(db.queryForObject("select count(*) from player_responses where session_id=?",Integer.class,game.id()))
                .isEqualTo(1);
    }

    @Test void sameRoundBingoGoesToFirstReceiptOnce() {
        var host = create();
        String code = host.get("roomCode").toString();
        var guest = http.postForObject("/api/rooms/" + code + "/join", Map.of("displayName","Guest"), Map.class);
        var first = java.util.UUID.fromString(guest.get("playerId").toString());
        var second = java.util.UUID.fromString(host.get("playerId").toString());
        var room = rooms.markGameStarted(code,second);
        var bank = com.wordbingo.service.LlmService.offline("EASY",10,"MIXED",new java.util.Random(42));
        var grid = com.wordbingo.service.GridPolicy.forCount(10).build(bank,new java.util.Random(7));
        transactions.executeWithoutResult(t -> store.begin(room,grid,bank,clock.now+5000));
        for (int i=1;i<=10;i++) {
            clock.now = store.get(code,false).deadline();
            games.advance(code);
            var game = store.get(code,false);
            for (var pid : java.util.List.of(first,second)) {
                var cmd = new com.wordbingo.service.GameOrchestrator.Answer(game.id(),i,
                        game.cells().indexOf(bank.questions().get(i-1).answer()),java.util.UUID.randomUUID());
                assertThat(games.receiveAnswer(code,pid,cmd).accepted()).isTrue();
            }
            clock.now = game.deadline();
            games.advance(code);
        }
        games.advance(code);
        assertThat(db.queryForList("select bingo_bonus from player_scores where session_id=? order by rank",
                Integer.class,room.getAttemptId())).containsExactly(200,0);
        assertThat(db.queryForObject("select player_id from player_scores where session_id=? and rank=1",
                java.util.UUID.class,room.getAttemptId())).isEqualTo(first);
    }

    @Test void competingJoinsAndStartsAreSerialized() throws Exception {
        var host = create();
        String path = "/api/rooms/" + host.get("roomCode");
        for (int i=0;i<18;i++)
            assertThat(http.postForEntity(path+"/join",Map.of("displayName","Player"+i),Map.class)
                    .getStatusCode().value()).isEqualTo(200);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> join = () -> http.postForEntity(path+"/join",
                    Map.of("displayName","Last"),Map.class).getStatusCode().value();
            var a = pool.submit(join);
            var b = pool.submit(join);
            assertThat(java.util.List.of(a.get(),b.get())).containsExactlyInAnyOrder(200,409);
            Callable<Integer> start = () -> http.exchange(path+"/start",HttpMethod.POST,
                    bearer(host),String.class).getStatusCode().value();
            var x = pool.submit(start);
            var y = pool.submit(start);
            assertThat(java.util.List.of(x.get(),y.get())).containsExactlyInAnyOrder(202,409);
        } finally { pool.shutdownNow(); }
    }

    @Test void leavingHostTransfersRole() {
        var host = create();
        String path = "/api/rooms/" + host.get("roomCode");
        var guest = http.postForObject(path + "/join",Map.of("displayName","Successor"),Map.class);
        assertThat(http.exchange(path+"/leave",HttpMethod.POST,bearer(host),String.class)
                .getStatusCode().value()).isEqualTo(204);
        String roster = http.exchange(path,HttpMethod.GET,bearer(guest),String.class).getBody();
        assertThat(roster).contains("Successor","\"isHost\":true").doesNotContain("\"Host\"");
    }

    private WebSocket connect(BlockingQueue<String> frames, String credential) throws Exception {
        var ws = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/websocket"), new WebSocket.Listener() {
                    public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
                        frames.add(data.toString());
                        socket.request(1);
                        return null;
                    }
                    public CompletionStage<?> onClose(WebSocket socket, int status, String reason) {
                        frames.add("CLOSED");
                        return null;
                    }
                }).get(10, TimeUnit.SECONDS);
        ws.sendText("CONNECT\naccept-version:1.2\nhost:localhost\n" + credential + "\n\0", true).join();
        return ws;
    }

    @Test void brokerRequiresMembershipOnConnectSubscribeAndSend() throws Exception {
        var responses = new LinkedBlockingQueue<String>();
        var anonymous = connect(responses, "");
        try {
            assertThat(responses.poll(5, TimeUnit.SECONDS)).matches("(?s)^(ERROR|CLOSED).*");
        } finally { anonymous.abort(); }

        var member = create();
        String other = create().get("roomCode").toString();
        for (String frame : java.util.List.of(
                "SUBSCRIBE\nid:other\ndestination:/topic/game/" + other + "\n\n\0",
                "SEND\ndestination:/app/game/" + other + "/answer\n\n{}\0",
                "SEND\ndestination:/topic/game/" + member.get("roomCode") + "\n\n{}\0")) {
            var frames = new LinkedBlockingQueue<String>();
            var socket = connect(frames, "Authorization:Bearer " + member.get("token") + "\n");
            try {
                assertThat(frames.poll(5, TimeUnit.SECONDS)).startsWith("CONNECTED");
                socket.sendText(frame, true).join();
                assertThat(frames.poll(5, TimeUnit.SECONDS)).matches("(?s)^(ERROR|CLOSED).*");
            } finally { socket.abort(); }
        }
    }

    @Test void removalClosesExistingTransport() throws Exception {
        var host = create();
        var path = "/api/rooms/" + host.get("roomCode");
        var guest = http.postForObject(path + "/join",Map.of("displayName","Visitor"), Map.class);
        var frames = new LinkedBlockingQueue<String>();
        var ws = connect(frames, "Authorization:Bearer " + guest.get("token") + "\n");
        try {
            assertThat(frames.poll(5, TimeUnit.SECONDS)).startsWith("CONNECTED");
            assertThat(http.exchange(path + "/players/" + guest.get("playerId"), HttpMethod.DELETE,
                    bearer(host),String.class).getStatusCode().value()).isEqualTo(204);
            assertThat(frames.poll(5, TimeUnit.SECONDS)).isEqualTo("CLOSED");
        } finally { ws.abort(); }
    }

    @Test void receivesJoinOnRealSubscription() throws Exception {
        var host = create();
        var code = host.get("roomCode");
        assertThat(code.toString()).hasSize(6);
        var frames = new LinkedBlockingQueue<String>();
        var socket = HttpClient.newHttpClient().newWebSocketBuilder()
            .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/websocket"), new WebSocket.Listener() {
                public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                    frames.add(data.toString());
                    ws.request(1);
                    return null;
                }
            }).get(10, TimeUnit.SECONDS);
        try {
            socket.sendText("CONNECT\naccept-version:1.2\nhost:localhost\nAuthorization:Bearer "
                    + host.get("token") + "\n\n\0", true).join();
            assertThat(frames.poll(5, TimeUnit.SECONDS)).startsWith("CONNECTED");
            socket.sendText("SUBSCRIBE\nid:room\ndestination:/topic/room/" + code + "\n\n\0", true).join();
            // The simple broker has no subscription receipts.
            Thread.sleep(250);
            var guest = http.postForEntity("/api/rooms/" + code + "/join", Map.of("displayName", "Guest"), Map.class);
            assertThat(guest.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(frames.poll(5, TimeUnit.SECONDS)).contains("PLAYER_JOINED");
        } finally {
            socket.abort();
        }
    }
}
