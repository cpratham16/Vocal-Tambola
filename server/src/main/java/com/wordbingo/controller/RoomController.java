package com.wordbingo.controller;

import com.wordbingo.dto.*;
import com.wordbingo.service.RoomService;
import com.wordbingo.service.GameOrchestrator;
import com.wordbingo.util.JwtUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/rooms")
@RequiredArgsConstructor
@CrossOrigin(originPatterns = "*")
public class RoomController {

    private final RoomService roomService;
    private final GameOrchestrator gameOrchestrator;
    private final JwtUtil jwtUtil;

    @PostMapping
    public ResponseEntity<Map<String, Object>> createRoom(@Valid @RequestBody CreateRoomRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(roomService.createRoom(req));
    }

    @PostMapping("/{code}/join")
    public ResponseEntity<Map<String, Object>> joinRoom(
            @PathVariable String code,
            @Valid @RequestBody JoinRoomRequest req) {
        return ResponseEntity.ok(roomService.joinRoom(code.toUpperCase(), req));
    }

    @GetMapping("/{code}")
    public ResponseEntity<RoomResponse> getRoom(@PathVariable String code) {
        return ResponseEntity.ok(roomService.getRoom(code.toUpperCase()));
    }

    @DeleteMapping("/{code}/players/{playerId}")
    public ResponseEntity<Void> kickPlayer(
            @PathVariable String code,
            @PathVariable UUID playerId,
            Authentication auth) {
        UUID requesterId = UUID.fromString(auth.getName());
        roomService.kickPlayer(code.toUpperCase(), playerId, requesterId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{code}/start")
    public ResponseEntity<Map<String, Object>> startGame(
            @PathVariable String code,
            Authentication auth) {
        UUID requesterId = UUID.fromString(auth.getName());
        var room = roomService.markGameStarted(code.toUpperCase(), requesterId);
        // Asynchronously initialize game (LLM + grid + broadcast)
        gameOrchestrator.initializeGame(room);
        return ResponseEntity.ok(Map.of("message", "Game starting"));
    }
}
