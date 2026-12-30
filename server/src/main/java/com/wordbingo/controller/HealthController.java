package com.wordbingo.controller;

import com.wordbingo.service.GameControl;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class HealthController {
    private final JdbcTemplate db;
    private final GameControl control;

    @GetMapping("/health")
    public ResponseEntity<?> readiness() {
        if (!control.isReady()) return ResponseEntity.status(503).body(Map.of("status","unavailable"));
        db.queryForObject("select 1",Integer.class);
        return ResponseEntity.ok(Map.of("status", control.draining() ? "draining" : "ready"));
    }

    @GetMapping("/live")
    public Map<String,String> liveness() { return Map.of("status","up"); }
}
