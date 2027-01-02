package com.wordbingo.service;

import com.wordbingo.service.GameOrchestrator.Answer;
import com.wordbingo.service.GameOrchestrator.Receipt;
import com.wordbingo.service.GameStore.Submission;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;

/** Bound concurrent database commits while leaving the WebSocket workers free. */
@Service
@RequiredArgsConstructor
public class AnswerWriter {
    private record Pending(Submission item, CompletableFuture<Receipt> result) {}
    private final BlockingQueue<Pending> pending = new ArrayBlockingQueue<>(2048);
    private static final int WRITERS = 3;
    private static final int FLUSH_MS = 24;
    private final ScheduledExecutorService writers = Executors.newScheduledThreadPool(WRITERS);
    private final GameOrchestrator games;
    private final GameStore store;
    private final GameControl control;
    private final Clock clock;

    @Value("${app.batch-answers:false}")
    private boolean enabled;

    @PostConstruct
    void start() {
        if (!enabled) return;
        // Stagger commits so independent submissions share a statement under load.
        for (int i=0; i<WRITERS; i++)
            writers.scheduleWithFixedDelay(this::flush,i*FLUSH_MS/WRITERS,FLUSH_MS,TimeUnit.MILLISECONDS);
    }

    public CompletableFuture<Receipt> submit(String code, UUID player, Answer answer) {
        if (!enabled || !control.isReady() || answer.commandId()==null ||
                answer.cellIndex()==null || answer.sessionId()==null)
            return CompletableFuture.completedFuture(games.receiveAnswer(code,player,answer));
        var result = new CompletableFuture<Receipt>();
        var work = new Pending(new Submission(code,player,answer,clock.millis()),result);
        if (!pending.offer(work) || (writers.isShutdown() && pending.remove(work)))
            result.complete(games.receipt(answer.commandId(),"BUSY"));
        return result;
    }

    private void flush() {
        if (pending.isEmpty()) return;
        var batch = new ArrayList<Pending>(64);
        pending.drainTo(batch,64);
        if (batch.isEmpty()) return;
        try {
            if (!control.isReady()) {
                batch.forEach(p -> p.result.complete(games.receipt(p.item.answer().commandId(),"NOT_READY")));
                return;
            }
            int[] saved = store.recordBatch(batch.stream().map(Pending::item).toList());
            for (int i=0; i<batch.size(); i++) {
                var p = batch.get(i);
                var a = p.item;
                // A zero update can mean a duplicate, invalid cell, kick or
                // closed round. Resolve with the same timestamp and command ID.
                p.result.complete(saved[i] == 1 ? games.receipt(a.answer().commandId(),"ACCEPTED")
                        : games.receiveAnswer(a.code(),a.player(),a.answer(),a.now()));
            }
        } catch (RuntimeException ex) {
            // No positive acknowledgement on a failed or ambiguous commit.
            batch.forEach(p -> p.result.completeExceptionally(ex));
        }
    }

    @PreDestroy
    void stop() {
        writers.shutdown();
        for (Pending p; (p = pending.poll()) != null;)
            p.result.complete(games.receipt(p.item.answer().commandId(),"NOT_READY"));
    }
}
