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

    // One statement per accepted answer. The shared locks exclude round closure and
    // moderation until commit. Unique constraints arbitrate simultaneous retries.
    private static final String SLOT = """
            with slot as materialized (
                select g.id,g.current_round,g.deadline_ms,
                    g.phase='ROUND_ACTIVE' and g.current_round=? and
                      ? >= g.deadline_ms-r.time_per_question*1000 and ? < g.deadline_ms as open,
                    case when ? between 0 and g.grid_rows*g.grid_cols-1 then
                        g.grid -> (? / g.grid_cols) ->> (? % g.grid_cols) end as word
                from rooms r join game_sessions g on g.id=r.attempt_id
                join player_scores s on s.session_id=g.id
                join players p on p.id=s.player_id and p.room_id=r.id
                where r.code=? and g.id=? and p.id=? and not p.is_kicked
                  and (r.status='ACTIVE' or (r.status='FINISHED' and r.expires_at>now()))
                for share of g,p
            )
            """;
    private static final String INSERT = """
                insert into player_responses(session_id,player_id,round_index,command_id,cell_index,
                    selected_word,received_ms,answered_at,remaining_sec)
                select id,?,current_round,?,?,word,?,to_timestamp(? / 1000.0),(deadline_ms-?)/1000
                from slot where open and word is not null
                on conflict do nothing
                """;

    record Submission(String code, UUID player, GameOrchestrator.Answer answer, long now) {
        Object[] parameters() {
            int index = answer.cellIndex();
            return new Object[]{answer.round(),now,now,index,index,index,code,answer.sessionId(),player,
                    player,answer.commandId(),index,now,now,now};
        }
    }

    // JDBC pipelines the statements and commits the group before returning.
    @org.springframework.transaction.annotation.Transactional
    public int[] recordBatch(List<Submission> items) {
        return db.batchUpdate(SLOT + INSERT,items.stream().map(Submission::parameters).toList());
    }

    String recordAnswer(String code, UUID player, GameOrchestrator.Answer answer, long now) {
        int index = answer.cellIndex();
        String outcome = db.queryForObject(SLOT + ", saved as (" + INSERT + """
                returning 1
            )
            select case when exists(select from saved) then 'ACCEPTED'
                        when not exists(select from slot) then 'INVALID_SESSION'
                        when not (select open from slot) then 'ROUND_CLOSED'
                        when (select word from slot) is null then 'INVALID_CELL'
                        else 'ALREADY_ANSWERED' end
            """,String.class,new Submission(code,player,answer,now).parameters());
        if ("ACCEPTED".equals(outcome) || "INVALID_SESSION".equals(outcome)) return outcome;
        // Use a fresh snapshot after ON CONFLICT waits for a concurrent writer.
        var previous = db.query("""
            select round_index,cell_index from player_responses
            where session_id=? and player_id=? and command_id=?
            """,(rs,n) -> rs.getInt(1)==answer.round() && rs.getInt(2)==index,
            answer.sessionId(),player,answer.commandId());
        if (previous.isEmpty()) return outcome;
        return previous.get(0) ? "ACCEPTED" : "COMMAND_CONFLICT";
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
