package com.wordbingo.service;

import com.wordbingo.dto.*;
import com.wordbingo.entity.*;
import com.wordbingo.repository.*;
import com.wordbingo.util.JwtUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class RoomService {

    private final RoomRepository roomRepository;
    private final GameControl control;
    private final PlayerRepository playerRepository;
    private final JwtUtil jwtUtil;
    private final com.wordbingo.config.SocketAccess sockets;
    private final java.security.SecureRandom random = new java.security.SecureRandom();
    private final SimpMessagingTemplate broker;

    @Value("${app.room.expire-hours:2}")
    private int expireHours;

    private static final Set<Integer> VALID_MAX_PLAYERS = Set.of(20, 30, 40);
    private static final Set<Integer> VALID_QUESTION_COUNTS = Set.of(10, 15, 20, 25, 30);
    private static final Set<Integer> VALID_TIMERS = Set.of(10, 15, 20, 25);

    @Transactional
    public Map<String, Object> createRoom(CreateRoomRequest req) {
        validate(req);
        control.admit(true);
        String code = generateUniqueCode();
        Room room = Room.builder()
                .code(code)
                .difficulty(req.getDifficulty())
                .maxPlayers((short) req.getMaxPlayers().intValue())
                .questionCount((short) req.getQuestionCount().intValue())
                .timePerQuestion((short) req.getTimePerQuestion().intValue())
                .questionType(req.getQuestionType())
                .createdAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(expireHours * 3600L))
                .build();
        room = roomRepository.save(room);

        Player host = Player.builder()
                .room(room)
                .displayName(req.getHostDisplayName())
                .isHost(true)
                .connectedAt(Instant.now())
                .build();
        host = playerRepository.save(host);

        // Update host reference in room
        room.setHostPlayerId(host.getId());
        roomRepository.save(room);

        String token = jwtUtil.generate(host.getId(), code, true);
        return Map.of("roomCode", code, "playerId", host.getId().toString(), "isHost", true, "token", token);
    }

    @Transactional
    public Map<String, Object> joinRoom(String code, JoinRoomRequest req) {
        control.admit(false);
        Room room = lock(code);
        if (!"LOBBY".equals(room.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "GAME_ALREADY_STARTED");

        long playerCount = playerRepository.countByRoomIdAndIsKickedFalse(room.getId());
        if (playerCount >= room.getMaxPlayers())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "ROOM_FULL");

        Player player = Player.builder()
                .room(room)
                .displayName(req.getDisplayName())
                .isHost(false)
                .connectedAt(Instant.now())
                .build();
        playerRepository.save(player);

        long updatedPlayerCount = playerRepository.countByRoomIdAndIsKickedFalse(room.getId());
        afterCommit(() -> broker.convertAndSend("/topic/room/" + code, (Object) Map.of(
            "event", "PLAYER_JOINED",
            "playerId", player.getId().toString(),
            "displayName", player.getDisplayName(),
            "playerCount", updatedPlayerCount)));

        String token = jwtUtil.generate(player.getId(), code, false);
        return Map.of("roomCode", code, "playerId", player.getId().toString(), "isHost", false, "token", token);
    }

    @Transactional(readOnly = true)
    public RoomResponse getRoom(String code) {
        Room room = findRoomByCode(code);
        List<Player> players = playerRepository.findByRoomIdAndIsKickedFalse(room.getId());
        return RoomResponse.builder()
                .roomCode(room.getCode())
                .status(room.getStatus())
                .failure(room.getFailure())
                .sessionId(room.getAttemptId() == null ? null : room.getAttemptId().toString())
                .difficulty(room.getDifficulty())
                .questionCount(room.getQuestionCount())
                .timePerQuestion(room.getTimePerQuestion())
                .questionType(room.getQuestionType())
                .maxPlayers(room.getMaxPlayers())
                .players(players.stream().map(p -> RoomResponse.PlayerDto.builder()
                        .playerId(p.getId().toString())
                        .displayName(p.getDisplayName())
                        .isHost(p.isHost())
                        .build()).collect(Collectors.toList()))
                .build();
    }

    @Transactional
    public void kickPlayer(String code, UUID targetPlayerId, UUID requestingPlayerId) {
        Room room = lock(code);
        if (!room.getHostPlayerId().equals(requestingPlayerId))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "NOT_HOST");
        if ("FINISHED".equals(room.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "GAME_FINISHED");
        if (targetPlayerId.equals(requestingPlayerId))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CANNOT_KICK_HOST");

        Player target = playerRepository.findByIdAndRoomCode(targetPlayerId, code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "PLAYER_NOT_FOUND"));
        if (target.isKicked()) return;
        target.setKicked(true);
        afterCommit(() -> sockets.revoke(targetPlayerId));
        playerRepository.save(target);

        long updatedPlayerCount = playerRepository.countByRoomIdAndIsKickedFalse(room.getId());
        afterCommit(() -> broker.convertAndSend("/topic/room/" + code, (Object) Map.of(
            "event", "PLAYER_LEFT",
            "playerId", targetPlayerId.toString(),
            "displayName", target.getDisplayName(),
            "playerCount", updatedPlayerCount)));
    }

    @Transactional
    public Room markGameStarted(String code, UUID requestingPlayerId) {
        control.admit(false);
        Room room = lock(code);
        if (!room.getHostPlayerId().equals(requestingPlayerId))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "NOT_HOST");
        if (!"LOBBY".equals(room.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "ALREADY_STARTED");

        long players = playerRepository.countByRoomIdAndIsKickedFalse(room.getId());
        if (players < 2)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "NOT_ENOUGH_PLAYERS");

        room.setStatus("PREPARING");
        room.setAttemptId(UUID.randomUUID());
        room.setFailure(null);
        room.setStartedAt(Instant.now());
        return roomRepository.save(room);
    }

    public static void afterCommit(Runnable task) {
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
            new org.springframework.transaction.support.TransactionSynchronization() {
                public void afterCommit() { task.run(); }
            });
    }

    private Room lock(String code) {
        if (!code.matches("[A-HJ-NP-Z2-9]{6}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_CODE");
        Room room = roomRepository.findLockedByCode(code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND"));
        if (room.getStatus().equals("EXPIRED") ||
                (room.getStatus().equals("LOBBY") && !room.getExpiresAt().isAfter(Instant.now())))
            throw new ResponseStatusException(HttpStatus.GONE, "ROOM_EXPIRED");
        room.setExpiresAt(Instant.now().plusSeconds(expireHours * 3600L));
        return room;
    }

    private Room findRoomByCode(String code) {
        return roomRepository.findByCode(code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND"));
    }

    private void validate(CreateRoomRequest req) {
        if (!VALID_MAX_PLAYERS.contains(req.getMaxPlayers()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid maxPlayers");
        if (!VALID_QUESTION_COUNTS.contains(req.getQuestionCount()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid questionCount");
        if (!VALID_TIMERS.contains(req.getTimePerQuestion()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid timePerQuestion");
    }

    private String generateUniqueCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        Random rng = random;
        String code;
        do {
            StringBuilder sb = new StringBuilder(6);
            for (int i = 0; i < 6; i++)
                sb.append(chars.charAt(rng.nextInt(chars.length())));
            code = sb.toString();
        } while (roomRepository.existsByCode(code));
        return code;
    }
}
