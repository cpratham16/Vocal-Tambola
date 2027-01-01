package com.wordbingo.config;

import org.springframework.context.annotation.*;
import java.time.Clock;

@Configuration
public class GameConfig {
    @Bean Clock gameClock() { return Clock.systemUTC(); }

    @Bean(destroyMethod="shutdown")
    java.util.concurrent.ExecutorService roundWorkers() {
        return java.util.concurrent.Executors.newFixedThreadPool(4);
    }
}
