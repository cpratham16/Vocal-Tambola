package com.wordbingo;

import com.wordbingo.service.GameControl;
import com.wordbingo.service.GameOrchestrator;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RoundSchedulingTest {
    @Test void aSlowCloseDoesNotBlockOrDuplicateOtherDueWork() throws Exception {
        var db = mock(JdbcTemplate.class);
        var clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
        var meters = new SimpleMeterRegistry();
        var control = new GameControl(db,meters,null,2,"");
        control.markReady();
        when(db.queryForList(anyString(),eq(String.class),eq(0L)))
                .thenReturn(List.of("FIRST")).thenReturn(List.of("FIRST","SECOND"));
        var workers = Executors.newFixedThreadPool(2);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        var attempts = new AtomicInteger();
        var games = new GameOrchestrator(null,null,null,db,null,null,clock,workers,control,meters) {
            @Override public void advance(String code) {
                if (code.equals("FIRST")) {
                    attempts.incrementAndGet();
                    started.countDown();
                    try { release.await(10,TimeUnit.SECONDS); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                } else {
                    finished.countDown();
                }
            }
        };
        try {
            CompletableFuture.runAsync(games::tick).get(3,TimeUnit.SECONDS);
            assertThat(started.await(3,TimeUnit.SECONDS)).isTrue();
            games.tick();
            assertThat(finished.await(3,TimeUnit.SECONDS)).isTrue();
        } finally {
            release.countDown();
            workers.shutdown();
            assertThat(workers.awaitTermination(3,TimeUnit.SECONDS)).isTrue();
        }
        assertThat(attempts).hasValue(1);
    }
}
