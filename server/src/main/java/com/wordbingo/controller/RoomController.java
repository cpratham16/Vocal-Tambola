package com.wordbingo.controller;

import com.wordbingo.dto.*;
import com.wordbingo.service.RoomService;
import com.wordbingo.service.GameOrchestrator;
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
public class RoomController {

    private final RoomService roomService;
    private final com.wordbingo.service.PresenceService presence;

    @PostMapping("/{code}/presence")
    public Map<String,Object> presence(Authentication auth) {
        return presence.heartbeat((com.wordbingo.config.Membership.Member) auth.getPrincipal());
    }

    @PostMapping("/{code}/leave")
    public ResponseEntity<Void> leave(@PathVariable String code,Authentication auth) {
        presence.leave(code.toUpperCase(java.util.Locale.ROOT),UUID.fromString(auth.getName()));
        return ResponseEntity.noContent().build();
    }
    private final GameOrchestrator gameOrchestrator;
    private final com.wordbingo.service.StartQueue starts;

    @PostMapping
    public ResponseEntity<Map<String, Object>> createRoom(@Valid @RequestBody CreateRoomRequest req) {
        for (int attempt = 0; ; attempt++) {
            try {
                return ResponseEntity.status(HttpStatus.CREATED).body(roomService.createRoom(req));
            } catch (org.springframework.dao.DataIntegrityViolationException conflict) {
                if (attempt >= 2 || !conflict.getMostSpecificCause().getMessage().contains("rooms_code_key"))
                    throw conflict;
            }
        }
    }

    @PostMapping("/{code}/join")
    public ResponseEntity<Map<String, Object>> joinRoom(
            @PathVariable String code,
            @Valid @RequestBody JoinRoomRequest req) {
        return ResponseEntity.ok(roomService.joinRoom(code.toUpperCase(java.util.Locale.ROOT), req));
    }

    @GetMapping("/{code}")
    public ResponseEntity<RoomResponse> getRoom(@PathVariable String code) {
        return ResponseEntity.ok(roomService.getRoom(code.toUpperCase(java.util.Locale.ROOT)));
    }

    @DeleteMapping("/{code}/players/{playerId}")
    public ResponseEntity<Void> kickPlayer(
            @PathVariable String code,
            @PathVariable UUID playerId,
            Authentication auth) {
        UUID requesterId = UUID.fromString(auth.getName());
        roomService.kickPlayer(code.toUpperCase(java.util.Locale.ROOT), playerId, requesterId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{code}/start")
    public ResponseEntity<Map<String, Object>> startGame(
            @PathVariable String code,
            Authentication auth) {
        UUID requesterId = UUID.fromString(auth.getName());
        var room = roomService.markGameStarted(code.toUpperCase(java.util.Locale.ROOT), requesterId);
        try {
            starts.submit(() -> gameOrchestrator.initializeGame(room));
        } catch (java.util.concurrent.RejectedExecutionException ex) {
            gameOrchestrator.fail(room);
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "BUSY");
        }
        return ResponseEntity.accepted().body(Map.of("attemptId", room.getAttemptId()));
    }
}
