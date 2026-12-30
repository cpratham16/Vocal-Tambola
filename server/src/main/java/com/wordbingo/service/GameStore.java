package com.wordbingo.service;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.*;

@Repository
@RequiredArgsConstructor
public class GameStore {
    private final JdbcTemplate db;
    private final ObjectMapper mapper;

    public record Match(UUID id, String code, String phase, int round, long deadline, long revision,
                        int seconds, List<List<String>> grid, List<LlmService.Question> questions) {
        public List<String> cells() { return grid.stream().flatMap(List::stream).toList(); }
        public boolean accepting(int requestedRound, long now) {
            return "ROUND_ACTIVE".equals(phase) && round == requestedRound &&
                    now >= deadline - seconds * 1000L && now < deadline;
        }
    }

    String encode(Object object) {
        try { return mapper.writeValueAsString(object); }
        catch (JacksonException ex) { throw new IllegalStateException(ex); }
    }
    private <T> T read(String raw, TypeReference<T> type) {
        try { return mapper.readValue(raw, type); }
        catch (JacksonException ex) { throw new IllegalStateException(ex); }
    }

    public Match get(String code, boolean lock) {
        return readMatch(code, lock ? " for update of r,g" : "");
    }

    // Concurrent answers may share the round. Closing the round or removing a member
    // still needs an exclusive lock and will wait for accepted answers to commit.
    public Match forAnswer(String code) {
        return readMatch(code, " for share of r,g");
    }

    private Match readMatch(String code, String locking) {
        return db.query("""
                select g.*, r.time_per_question from rooms r join game_sessions g on g.id=r.attempt_id
                where r.code=?
                """ + locking, (rs,n) ->
                new Match(rs.getObject("id", UUID.class), code, rs.getString("phase"), rs.getInt("current_round"),
                    rs.getLong("deadline_ms"), rs.getLong("revision"), rs.getInt("time_per_question"),
                    read(rs.getString("grid"), new TypeReference<>() {}),
                    read(rs.getString("questions"), new TypeReference<>() {})), code)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "NO_GAME"));
    }

    public boolean begin(com.wordbingo.entity.Room room, List<List<String>> grid, LlmService.WordBank bank, long deadline) {
        int updated = db.update("""
            update rooms set status='ACTIVE',started_at=now()
            where id=? and attempt_id=? and status='PREPARING'
            """, room.getId(), room.getAttemptId());
        if (updated == 0) return false;
        db.update("""
            insert into game_sessions(id,room_id,grid,questions,grid_rows,grid_cols,started_at,phase,deadline_ms)
            values (?,?,?::jsonb,?::jsonb,?,?,now(),'COUNTDOWN',?)
            """,room.getAttemptId(),room.getId(),encode(grid),encode(bank.questions()),grid.size(),grid.get(0).size(),deadline);
        int players = db.update("""
            insert into player_scores(session_id,player_id)
            select ?,id from players where room_id=? and not is_kicked
            """,room.getAttemptId(),room.getId());
        if (players < 2) throw new IllegalStateException("Insufficient players");
        return true;
    }
}
