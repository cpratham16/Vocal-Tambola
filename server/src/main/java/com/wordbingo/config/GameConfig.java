package com.wordbingo.config;

import org.springframework.context.annotation.*;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import java.time.Clock;

@Configuration
public class GameConfig {
    @Bean Clock gameClock() { return Clock.systemUTC(); }

    @Bean(destroyMethod="shutdown")
    java.util.concurrent.ExecutorService roundWorkers() {
        return java.util.concurrent.Executors.newFixedThreadPool(4);
    }

    @Bean ThreadPoolTaskExecutor preparationExecutor() {
        var pool = new ThreadPoolTaskExecutor();
        pool.setCorePoolSize(4);
        pool.setMaxPoolSize(8);
        pool.setQueueCapacity(32);
        pool.setThreadNamePrefix("prepare-");
        return pool;
    }
}
