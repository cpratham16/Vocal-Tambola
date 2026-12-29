package com.wordbingo.config;

import org.springframework.stereotype.Component;
import java.util.*;

@Component
public class RateLimits {
    private record Window(long minute, int count) {}
    private final Map<String, Window> windows = new HashMap<>();

    public synchronized boolean allow(String key, int limit) {
        long now = System.currentTimeMillis() / 60000;
        if (windows.size() >= 20000) {
            windows.values().removeIf(w -> w.minute != now);
            if (windows.size() >= 20000 && !windows.containsKey(key)) return false;
        }
        Window w = windows.get(key);
        int count = w == null || w.minute != now ? 1 : w.count + 1;
        windows.put(key, new Window(now, count));
        return count <= limit;
    }
}
