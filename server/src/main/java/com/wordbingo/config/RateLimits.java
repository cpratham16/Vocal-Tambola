package com.wordbingo.config;

import org.springframework.stereotype.Component;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

@Component
public class RateLimits {
    @org.springframework.beans.factory.annotation.Value("${app.rate-keys:20000}")
    private int maxKeys = 20_000;
    private final Clock clock;
    private final Map<String,Integer> counts = new HashMap<>();
    private long minute;

    public RateLimits(Clock clock) {
        this.clock = clock;
    }

    public synchronized boolean allow(String key, int limit) {
        long now = clock.millis() / 60_000;
        // Share one fixed window. Never scan all keys per request when the map is full.
        if (minute != now) {
            counts.clear();
            minute = now;
        }
        int seen = counts.getOrDefault(key,0);
        if (seen >= limit || (seen == 0 && counts.size() >= maxKeys)) return false;
        counts.put(key,seen+1);
        return true;
    }
}
