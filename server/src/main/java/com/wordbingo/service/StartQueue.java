package com.wordbingo.service;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Private capacity for preparation. Never registered as a general Spring task executor. */
@Component
public final class StartQueue {
    private final ThreadPoolExecutor workers;
    private final MeterRegistry meters;

    public StartQueue(MeterRegistry meters) {
        this.meters = meters;
        var sequence = new AtomicInteger();
        workers = new ThreadPoolExecutor(4,4,0,TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(512), task -> new Thread(task,"prepare-"+sequence.incrementAndGet()));
        meters.gauge("game.start.queued",workers,w -> w.getQueue().size());
        meters.gauge("game.start.busy",workers,ThreadPoolExecutor::getActiveCount);
    }

    public void submit(Runnable job) {
        long queued = System.nanoTime();
        try {
            workers.execute(() -> {
                meters.timer("game.start.wait").record(System.nanoTime()-queued,TimeUnit.NANOSECONDS);
                job.run();
            });
        } catch (RejectedExecutionException ex) {
            meters.counter("game.start.rejected").increment();
            throw ex;
        }
    }

    @PreDestroy
    public void stop() {
        workers.shutdownNow();
    }
}
