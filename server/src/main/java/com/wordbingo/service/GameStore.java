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
        public Map<String,String> clue(int number) {
            var q = questions.get(number - 1);
            return Map.of("clueType",q.clueType(),"clueWord",q.clueWord());
        }
        public List<String> cells() { return grid.stream().flatMap(List::stream).toList(); }
        public boolean accepting(int requestedRound, long now) {
            return isOpen(phase,round,deadline,seconds,requestedRound,now);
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

    private static boolean isOpen(String phase, int round, long deadline, int seconds, int requested, long now) {
        return "ROUND_ACTIVE".equals(phase) && round == requested &&
                now >= deadline - seconds * 1000L && now < deadline;
    }

    record AnswerSlot(UUID id, String phase, int round, long deadline, int seconds, String word) {
        boolean accepting(int requested, long now) {
            return isOpen(phase,round,deadline,seconds,requested,now);
        }
    }

    // Read just the selected word. Lock the round against closure and serialize
    // retries for this player without blocking answers from other participants.
    Optional<AnswerSlot> forAnswer(String code, UUID session, UUID player, int cell) {
        return db.query("""
                select g.id,g.phase,g.current_round,g.deadline_ms,r.time_per_question,
                    case when ? between 0 and g.grid_rows*g.grid_cols-1 then
                        g.grid -> (? / g.grid_cols) ->> (? % g.grid_cols) end
                from rooms r join game_sessions g on g.id=r.attempt_id
                join player_scores s on s.session_id=g.id
                join players p on p.id=s.player_id and p.room_id=r.id
                where r.code=? and g.id=? and p.id=? and not p.is_kicked
                for share of r,g for update of s
                """,(rs,n) -> new AnswerSlot(rs.getObject(1,UUID.class),rs.getString(2),
                    rs.getInt(3),rs.getLong(4),rs.getInt(5),rs.getString(6)),
                cell,cell,cell,code,session,player).stream().findFirst();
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
