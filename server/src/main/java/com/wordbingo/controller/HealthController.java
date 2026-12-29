package com.wordbingo.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class HealthController {
    private final JdbcTemplate db;

    @GetMapping("/health")
    public Map<String,String> readiness() {
        db.queryForObject("select 1", Integer.class);
        return Map.of("status","ready");
    }
}
