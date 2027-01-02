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

    private final LlmService banks;
    private final ActivePresence activePresence;
    private final RoomRepository roomRepository;
    private final org.springframework.jdbc.core.JdbcTemplate db;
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
        String customBank = null;
        if (req.getVocabulary() != null) {
            try {
                customBank = banks.encodeVocabulary(req.getVocabulary(),req.getDifficulty(),
                        req.getQuestionCount(),req.getQuestionType());
            } catch (IllegalArgumentException invalid) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_VOCABULARY");
            }
        }
        // Sign before taking the global admission lock. The deferred host
        // constraint permits creating the room and its host in one statement.
        UUID host = UUID.randomUUID();
        String code = generateCode();
        String token = jwtUtil.generate(host,code,true);
        control.admit(true);
        for (int attempt=0; attempt<8; attempt++) {
            int inserted = db.update("""
                with created as (
                    insert into rooms(code,host_player_id,difficulty,max_players,question_count,
                            time_per_question,question_type,expires_at,custom_bank)
                    values (?,?,?,?,?,?,?,now()+? * interval '1 hour',?)
                    on conflict(code) do nothing returning id
                )
                insert into players(id,room_id,display_name,is_host)
                select ?,id,?,true from created
                """,code,host,req.getDifficulty(),req.getMaxPlayers(),req.getQuestionCount(),
                    req.getTimePerQuestion(),req.getQuestionType(),expireHours,customBank,host,req.getHostDisplayName());
            if (inserted == 1)
                return Map.of("roomCode",code,"playerId",host.toString(),"isHost",true,"token",token);
            code = generateCode();
            token = jwtUtil.generate(host,code,true);
        }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"ROOM_CAPACITY");
    }

    @Transactional
    public Map<String, Object> joinRoom(String code, JoinRoomRequest req) {
        control.admit(false);
        if (!code.matches("[A-HJ-NP-Z2-9]{6}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_CODE");
        // Lock first, then count in a fresh READ COMMITTED snapshot so two
        // arrivals competing for the final seat cannot both succeed.
        var rooms = db.queryForList("""
            select id,status,max_players,expires_at<=now() as expired
            from rooms where code=? for update
            """,code);
        if (rooms.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"ROOM_NOT_FOUND");
        var room = rooms.get(0);
        if ("EXPIRED".equals(room.get("status")) ||
                ("LOBBY".equals(room.get("status")) && Boolean.TRUE.equals(room.get("expired"))))
            throw new ResponseStatusException(HttpStatus.GONE,"ROOM_EXPIRED");
        if (!"LOBBY".equals(room.get("status")))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "GAME_ALREADY_STARTED");
        UUID player = UUID.randomUUID();
        var counts = db.queryForList("""
            with slots as (
                select count(*) as used from players where room_id=? and not is_kicked
            ), joined as (
                insert into players(id,room_id,display_name)
                select ?,?,? from slots where used < ? returning room_id
            )
            update rooms set expires_at=now()+? * interval '1 hour' from joined
            where rooms.id=joined.room_id returning (select used+1 from slots)
            """,Long.class,room.get("id"),player,room.get("id"),req.getDisplayName(),
                    room.get("max_players"),expireHours);
        if (counts.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT,"ROOM_FULL");
        afterCommit(() -> broker.convertAndSend("/topic/room/" + code, (Object) Map.of(
            "event", "PLAYER_JOINED", "playerId",player.toString(),
            "displayName",req.getDisplayName(),"playerCount",counts.get(0))));
        return Map.of("roomCode",code,"playerId",player.toString(),"isHost",false,
                "token",jwtUtil.generate(player,code,false));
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
                .customVocabulary(room.getCustomBank()!=null)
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
        // Evict under the room lock. A rollback safely falls back to PostgreSQL.
        activePresence.invalidate(code);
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
        if (!code.matches("[A-HJ-NP-Z2-9]{6}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_CODE");
        var rooms = db.query("""
            select id,host_player_id,status,expires_at,difficulty,max_players,question_count,
                time_per_question,question_type,custom_bank from rooms where code=? for update
            """,(rs,n) -> Room.builder().id(rs.getObject(1,UUID.class)).code(code)
                .hostPlayerId(rs.getObject(2,UUID.class)).status(rs.getString(3))
                .expiresAt(rs.getTimestamp(4).toInstant()).difficulty(rs.getString(5))
                .maxPlayers(rs.getShort(6)).questionCount(rs.getShort(7))
                .timePerQuestion(rs.getShort(8)).questionType(rs.getString(9)).customBank(rs.getString(10)).build(),code);
        if (rooms.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"ROOM_NOT_FOUND");
        Room room = rooms.get(0);
        if ("EXPIRED".equals(room.getStatus()) ||
                ("LOBBY".equals(room.getStatus()) && !room.getExpiresAt().isAfter(Instant.now())))
            throw new ResponseStatusException(HttpStatus.GONE,"ROOM_EXPIRED");
        if (!requestingPlayerId.equals(room.getHostPlayerId()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"NOT_HOST");
        if (!"LOBBY".equals(room.getStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"ALREADY_STARTED");
        room.setAttemptId(UUID.randomUUID());
        // The roster is stable under the room lock. Count in a new snapshot
        // so a concurrent final join is included after the lock is granted.
        int updated = db.update("""
            update rooms set status='PREPARING',attempt_id=?,failure=null,started_at=now(),
                expires_at=now()+? * interval '1 hour'
            where id=? and (select count(*) from players where room_id=? and not is_kicked)>=2
            """,room.getAttemptId(),expireHours,room.getId(),room.getId());
        if (updated != 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"NOT_ENOUGH_PLAYERS");
        room.setStatus("PREPARING");
        room.setStartedAt(Instant.now());
        return room;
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

    private String generateCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder(6);
        for (int i=0; i<6; i++) sb.append(chars.charAt(random.nextInt(chars.length())));
        return sb.toString();
    }
}
