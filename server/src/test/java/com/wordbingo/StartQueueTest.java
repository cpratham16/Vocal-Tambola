package com.wordbingo;

import com.wordbingo.service.StartQueue;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

class StartQueueTest {
    @Test void reservesPreparationCapacityForAllFiveHundredRooms() throws Exception {
        var meters = new SimpleMeterRegistry();
        var queue = new StartQueue(meters);
        var gate = new CountDownLatch(1);
        var complete = new CountDownLatch(500);
        try {
            for (int n = 0; n < 500; n++) {
                queue.submit(() -> {
                    try {
                        gate.await();
                        complete.countDown();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            assertThat(meters.get("game.start.queued").gauge().value()).isGreaterThanOrEqualTo(496);
            gate.countDown();
            assertThat(complete.await(10,TimeUnit.SECONDS)).isTrue();
        } finally {
            gate.countDown();
            queue.stop();
        }
        assertThatThrownBy(() -> queue.submit(() -> {})).isInstanceOf(RejectedExecutionException.class);
        assertThat(meters.get("game.start.rejected").counter().count()).isEqualTo(1);
    }
}
