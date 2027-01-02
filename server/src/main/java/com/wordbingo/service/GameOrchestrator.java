package com.wordbingo.service;

import com.wordbingo.entity.Room;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class GameOrchestrator {
    private final LlmService banks;
    private final ScoringEngine scores;
    private final GameStore store;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final SimpMessagingTemplate broker;
    private final Clock clock;
    private final java.util.concurrent.ExecutorService roundWorkers;
    private final GameControl control;
    private final io.micrometer.core.instrument.MeterRegistry metrics;

    // Check packaged fallback banks and countdown serialization before accepting
    // the first classroom. No provider call, database write or broker publication.
    private void checkOfflineStart() {
        var rng = new Random(0);
        for (var level : List.of("EASY", "MEDIUM", "HARD")) {
            var bank = LlmService.offline(level, 30, "MIXED", rng);
            var grid = GridPolicy.forCount(30).build(bank, rng);
            store.encode(bank.questions());
            store.encode(grid);
            var countdown = new Countdown("GAME_STARTING", new UUID(0,0), 1, "COUNTDOWN",
                    0, 5000, 0, 10, bank.questions().size(), grid);
            if (broker.getMessageConverter().toMessage(countdown, null) == null)
                throw new IllegalStateException("No countdown message converter");
        }
    }

    // Single-instance policy. Never silently continue a round across process failure.
    @EventListener(ApplicationReadyEvent.class)
    public void recover() {
        checkOfflineStart();
        control.acquire();
        tx.executeWithoutResult(t -> {
            // Only lobbies need durable presence. Give interrupted players the
            // normal reconnection window when their game returns to the lobby.
            db.update("""
                update players p set last_seen_at=now() from rooms r
                where r.id=p.room_id and r.status in ('ACTIVE','PREPARING') and not p.is_kicked
                """);
            db.update("update game_sessions set phase='ABORTED',ended_at=now() where ended_at is null");
            db.update("""
                update rooms set status='LOBBY', attempt_id=null,started_at=null,failure='INTERRUPTED'
                where status in ('ACTIVE','PREPARING')
                """);
        });
        control.markReady();
    }

    public void initializeGame(Room room) {
        long start = System.nanoTime();
        try {
            if (!control.isReady()) return;
            var bank = banks.generateWordBank(room.getDifficulty(), room.getQuestionCount(), room.getQuestionType());
            var grid = GridPolicy.forCount(room.getQuestionCount()).build(bank, new Random());
            long deadline = clock.millis() + 5000;
            if (!control.isReady() || !Boolean.TRUE.equals(tx.execute(t -> store.begin(room, grid, bank, deadline)))) return;
            metrics.counter("game.started").increment();
            var countdown = new Countdown("GAME_STARTING",room.getAttemptId(),1,"COUNTDOWN",0,
                    deadline,clock.millis(),room.getTimePerQuestion(),room.getQuestionCount(),grid);
            broker.convertAndSend("/topic/game/"+room.getCode(),countdown);
        } catch (RuntimeException e) {
            log.warn("Game preparation failed ({})", e.getClass().getSimpleName());
            fail(room);
        } finally {
            metrics.timer("game.preparation").record(System.nanoTime()-start,java.util.concurrent.TimeUnit.NANOSECONDS);
        }
    }

    public void fail(Room room) {
        metrics.counter("game.preparation.failures").increment();
        if (db.update("""
            update rooms set status='LOBBY',attempt_id=null,failure='PREPARATION_FAILED',started_at=null
            where attempt_id=? and status='PREPARING'
            """, room.getAttemptId()) == 1)
            notifyRoom(room.getCode(), "PREPARATION_FAILED", room.getAttemptId(), 0);
    }

    private void notifyRoom(String code, String event, UUID id, long version) {
        broker.convertAndSend("/topic/game/" + code, (Object) Map.of("event",event,"sessionId",id,"revision",version));
    }

    private final Set<String> advancing = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @Scheduled(fixedDelay = 15)
    public void tick() {
        if (!control.isReady()) return;
        var due = db.queryForList("""
            select r.code from game_sessions g join rooms r on r.attempt_id=g.id
            where g.ended_at is null and g.deadline_ms<=?
            order by g.deadline_ms limit 64
            """, String.class, clock.millis());
        // A slow close must not delay other rooms. Bound outstanding work and
        // keep each code reserved until its transaction and publication finish.
        for (String code : due) {
            if (advancing.size() >= 64) break;
            if (!advancing.add(code)) continue;
            try {
                roundWorkers.execute(() -> {
                    try {
                        if (control.isReady()) advance(code);
                    } catch (RuntimeException ex) {
                        metrics.counter("game.transition.failures").increment();
                        log.error("Round transition failed ({})",ex.getClass().getSimpleName());
                    } finally {
                        advancing.remove(code);
                    }
                });
            } catch (java.util.concurrent.RejectedExecutionException ex) {
                advancing.remove(code);
                throw ex;
            }
        }
    }

    @Scheduled(fixedDelay = 10000)
    public void expirePreparation() {
        if (!control.isReady()) return;
        int expired = db.update("""
            update rooms set status='LOBBY',attempt_id=null,failure='PREPARATION_FAILED',started_at=null
            where status='PREPARING' and started_at < now() - interval '45 seconds'
            """);
        if (expired > 0) metrics.counter("game.preparation.failures").increment(expired);
    }

    public void advance(String code) {
        tx.executeWithoutResult(t -> {
            var game = store.get(code,true);
            long now = clock.millis();
            if (now < game.deadline() || Set.of("GAME_END","ABORTED").contains(game.phase())) return;
            metrics.timer("game.scheduler.lag").record(now-game.deadline(),java.util.concurrent.TimeUnit.MILLISECONDS);
            boolean closing = "ROUND_ACTIVE".equals(game.phase());
            boolean finished = closing && game.round() == game.questions().size();
            if (closing) scores.close(game, finished);
            String next = finished ? "GAME_END" : closing ? "ROUND_END" : "ROUND_ACTIVE";
            long deadline = finished ? 0 : clock.millis() + (closing ? 2000 : game.seconds() * 1000L);
            int round = game.round() + (closing ? 0 : 1);
            db.update("""
                update game_sessions set phase=?,current_round=?,deadline_ms=?,revision=revision+1,
                    ended_at=case when ? then now() end where id=?
                """,next,round,deadline,finished,game.id());
            if (finished) db.update("""
                update rooms set status='FINISHED',ended_at=now(),expires_at=now()+interval '2 hours'
                where attempt_id=?
                """,game.id());
            RoomService.afterCommit(() -> {
                store.publishPresence(code, game.id(), game.revision()+1, finished);
                if (finished) {
                    metrics.counter("game.completed").increment();
                    notifyRoom(code,next,game.id(),game.revision()+1);
                } else {
                    var phase = new Phase(next,game.id(),game.revision()+1,round,deadline,
                            clock.millis(),game.clue(round));
                    broker.convertAndSend("/topic/game/" + code, phase);
                }
            });
        });
    }

    // The board is shared. Never put the bank, answers or private selections in this frame.
    public record Countdown(String event, UUID sessionId, long revision, String phase, int currentRound,
                            long deadline, long serverTime, int totalSec, int totalRounds,
                            List<List<String>> grid) {}

    // Public progress contains only the current clue. Choices and results stay private.
    public record Phase(String event, UUID sessionId, long revision, int currentRound, long deadline,
                        long serverTime, Map<String,String> currentQuestion) {}

    public record Answer(UUID sessionId, int round, Integer cellIndex, UUID commandId) {}
    public record Receipt(UUID commandId, boolean accepted, String reason) {}

    public Receipt receiveAnswer(String code, UUID player, Answer command) {
        return receiveAnswer(code,player,command,clock.millis());
    }

    Receipt receiveAnswer(String code, UUID player, Answer command, long received) {
        if (!control.isReady()) return new Receipt(command.commandId(),false,"NOT_READY");
        UUID id = command.commandId();
        if (id == null || command.cellIndex() == null || command.sessionId() == null)
            return new Receipt(id,false,"INVALID_SESSION");
        return receipt(id,store.recordAnswer(code,player,command,received));
    }

    Receipt receipt(UUID id, String outcome) {
        metrics.counter("game.answers","outcome",outcome).increment();
        return new Receipt(id,"ACCEPTED".equals(outcome),outcome);
    }
}
