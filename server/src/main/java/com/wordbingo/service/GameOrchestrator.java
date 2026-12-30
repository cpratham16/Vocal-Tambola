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
    private final GameControl control;
    private final io.micrometer.core.instrument.MeterRegistry metrics;

    // Single-instance policy. Never silently continue a round across process failure.
    @EventListener(ApplicationReadyEvent.class)
    public void recover() {
        control.acquire();
        tx.executeWithoutResult(t -> {
            db.update("update game_sessions set phase='ABORTED',ended_at=now() where ended_at is null");
            db.update("""
                update rooms set status='LOBBY', attempt_id=null,started_at=null,failure='INTERRUPTED'
                where status in ('ACTIVE','PREPARING')
                """);
        });
        control.markReady();
    }

    @Async("preparationExecutor")
    public void initializeGame(Room room) {
        long start = System.nanoTime();
        try {
            if (!control.isReady()) return;
            var bank = banks.generateWordBank(room.getDifficulty(), room.getQuestionCount(), room.getQuestionType());
            var grid = GridPolicy.forCount(room.getQuestionCount()).build(bank, new Random());
            if (!control.isReady() || !Boolean.TRUE.equals(tx.execute(t -> store.begin(room, grid, bank, clock.millis() + 5000)))) return;
            metrics.counter("game.started").increment();
            notifyRoom(room.getCode(), "GAME_STARTING", room.getAttemptId(), 1);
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

    @Scheduled(fixedDelay = 100)
    public void tick() {
        if (!control.isReady()) return;
        var due = db.queryForList("""
            select r.code from game_sessions g join rooms r on r.attempt_id=g.id
            where g.ended_at is null and g.deadline_ms<=?
            """, String.class, clock.millis());
        for (String code : due) {
            try { advance(code); }
            catch (RuntimeException ex) { log.error("Round transition failed ({})",ex.getClass().getSimpleName()); }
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
            db.update("""
                update game_sessions set phase=?,current_round=?,deadline_ms=?,revision=revision+1,
                    ended_at=case when ? then now() end where id=?
                """,next,game.round() + (closing ? 0 : 1),deadline,finished,game.id());
            if (finished) db.update("""
                update rooms set status='FINISHED',ended_at=now(),expires_at=now()+interval '2 hours'
                where attempt_id=?
                """,game.id());
            RoomService.afterCommit(() -> {
                if (finished) metrics.counter("game.completed").increment();
                notifyRoom(code,next,game.id(),game.revision()+1);
            });
        });
    }

    public record Answer(UUID sessionId, int round, Integer cellIndex, UUID commandId) {}
    public record Receipt(UUID commandId, boolean accepted, String reason) {}

    public Receipt receiveAnswer(String code, UUID player, Answer command) {
        if (!control.isReady()) return new Receipt(command.commandId(),false,"NOT_READY");
        Receipt receipt = tx.execute(t -> {
            var game = store.forAnswer(code);
            UUID id = command.commandId();
            if (id == null || command.cellIndex() == null || !game.id().equals(command.sessionId()) ||
                !Boolean.TRUE.equals(db.queryForObject("""
                    select exists(select 1 from player_scores s join players p on p.id=s.player_id
                    where s.session_id=? and s.player_id=? and not p.is_kicked for update of s)
                    """,Boolean.class,game.id(),player)))
                return new Receipt(id,false,"INVALID_SESSION");
            var previous = db.queryForList("""
                select round_index,cell_index from player_responses where session_id=? and player_id=? and command_id=?
                """,game.id(),player,id);
            if (!previous.isEmpty()) {
                var row = previous.get(0);
                boolean same = ((Number)row.get("round_index")).intValue() == command.round()
                        && ((Number)row.get("cell_index")).intValue() == command.cellIndex();
                return new Receipt(id,same,same ? "ACCEPTED" : "COMMAND_CONFLICT");
            }
            long now = clock.millis();
            if (!game.accepting(command.round(), now)) return new Receipt(id,false,"ROUND_CLOSED");
            var cells = game.cells();
            int index = command.cellIndex();
            if (index < 0 || index >= cells.size()) return new Receipt(id,false,"INVALID_CELL");
            int inserted = db.update("""
                insert into player_responses(session_id,player_id,round_index,command_id,cell_index,
                    selected_word,received_ms,answered_at,remaining_sec)
                values (?,?,?,?,?,?,?,to_timestamp(? / 1000.0),?) on conflict do nothing
                """,game.id(),player,game.round(),id,index,cells.get(index),now,now,(game.deadline()-now)/1000);
            return new Receipt(id, inserted==1, inserted==1 ? "ACCEPTED" : "ALREADY_ANSWERED");
        });
        metrics.counter("game.answers","outcome",receipt.reason()).increment();
        return receipt;
    }
}
