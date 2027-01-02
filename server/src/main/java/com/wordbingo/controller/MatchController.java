package com.wordbingo.controller;

import com.wordbingo.service.GameStore;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.security.Principal;
import java.time.Clock;
import java.util.*;

@RestController
@RequestMapping("/api/game/{code}")
@RequiredArgsConstructor
public class MatchController {
    private final JdbcTemplate db;
    private final GameStore store;
    private final Clock clock;

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    @GetMapping("/state")
    public Map<String,Object> state(@PathVariable String code, Principal principal) {
        var game = store.get(code.toUpperCase(Locale.ROOT),false);
        var state = new LinkedHashMap<String,Object>();
        state.put("sessionId",game.id());
        state.put("phase",game.phase());
        state.put("revision",game.revision());
        state.put("serverTime",clock.millis());
        state.put("deadline",game.deadline());
        state.put("currentRound",game.round());
        state.put("totalRounds",game.questions().size());
        state.put("totalSec",game.seconds());
        state.put("grid",game.grid());
        if (game.round() > 0 && !game.phase().equals("GAME_END")) {
            state.put("currentQuestion",game.clue(game.round()));
            var selection = db.queryForList("""
                select cell_index from player_responses where session_id=? and player_id=? and round_index=?
                """, Integer.class, game.id(), UUID.fromString(principal.getName()), game.round());
            if (!selection.isEmpty()) state.put("myCell",selection.get(0));
        }
        return state;
    }

    // Only completed games are immutable. Keep the shared board and standings
    // for the short burst of reads after GAME_END. Never cache private attempts.
    private record Shared(GameStore.Match game, List<Map<String,Object>> scores) {}
    private final java.util.concurrent.ConcurrentMap<UUID,Shared> completed =
            new java.util.concurrent.ConcurrentHashMap<>();

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=15000)
    void clearReviews() { completed.clear(); }

    private Shared loadShared(String code, UUID id) {
        var game = store.get(code,false);
        if (!game.id().equals(id) || !game.phase().equals("GAME_END"))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"GAME_IN_PROGRESS");
        var scores = db.queryForList("""
            select s.rank,s.player_id as "playerId",p.display_name as "displayName",s.total_score as "totalScore",
                s.correct_count as "correctCount",s.max_streak as "maxStreak",s.bingo_achieved as "bingoAchieved"
            from player_scores s join players p on p.id=s.player_id
            where s.session_id=? and s.rank is not null order by s.rank,p.connected_at,p.id
            """,id);
        return new Shared(game,scores);
    }

    private record ClassRoom(UUID session, boolean finished, boolean host) {}

    @GetMapping("/insights")
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> insights(@PathVariable String code, Principal principal) {
        UUID teacher = UUID.fromString(principal.getName());
        var room = db.query("""
            select r.attempt_id,r.status='FINISHED',r.host_player_id=p.id
            from rooms r join players p on p.room_id=r.id
            where r.code=? and p.id=? and not p.is_kicked and r.status<>'EXPIRED'
              and (r.status in ('ACTIVE','PREPARING') or r.expires_at>now())
            """,(rs,n) -> new ClassRoom(rs.getObject(1,UUID.class),rs.getBoolean(2),rs.getBoolean(3)),
                code.toUpperCase(Locale.ROOT),teacher).stream().findFirst();
        if (room.isEmpty() || !room.get().host())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"NOT_HOST");
        if (!room.get().finished()) throw new ResponseStatusException(HttpStatus.CONFLICT,"GAME_IN_PROGRESS");
        UUID id = room.get().session();
        // Only ranked participants completed the match. Never include the host's own picks.
        int learners = db.queryForObject("""
            select count(*) from player_scores where session_id=? and rank is not null and player_id<>?
            """,Integer.class,id,teacher);
        if (learners < 3) return Map.of("sessionId",id,"suppressed",true);
        var rounds = db.queryForList("""
            select a.round_index as round, count(*) filter (where a.is_correct) as correct,
                   count(*) filter (where a.cell_index is null) as skipped
            from player_responses a join player_scores s using(session_id,player_id)
            where a.session_id=? and s.rank is not null and a.player_id<>?
            group by a.round_index order by a.round_index
            """,id,teacher);
        return Map.of("sessionId",id,"suppressed",false,"learners",learners,"rounds",rounds);
    }

    private record Attempt(int round, Integer cellIndex, String selectedWord, boolean correct, int points) {}
    private record Review(UUID sessionId, Attempt attempt) {}

    @GetMapping("/results")
    public Map<String,Object> results(@PathVariable String code, Principal principal) {
        String room = code.toUpperCase(Locale.ROOT);
        // The outer join distinguishes a valid member with no final results
        // from a removed, expired or foreign member. No private rows are cached.
        var rows = db.query("""
            select r.attempt_id, a.round_index, a.cell_index, a.selected_word,
                   a.is_correct, a.score_earned
            from players p join rooms r on r.id=p.room_id
            left join player_responses a on r.status='FINISHED' and
                a.session_id=r.attempt_id and a.player_id=p.id
            where r.code=? and p.id=? and not p.is_kicked and r.status<>'EXPIRED'
              and (r.status in ('ACTIVE','PREPARING') or r.expires_at>now())
            order by a.round_index
            """,(rs,n) -> new Review(rs.getObject(1,UUID.class),
                rs.getObject(2)==null ? null : new Attempt(rs.getInt(2),rs.getObject(3,Integer.class),
                        rs.getString(4),rs.getBoolean(5),rs.getInt(6))),
                room,UUID.fromString(principal.getName()));
        if (rows.isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"MEMBERSHIP_REQUIRED");
        if (rows.get(0).attempt()==null)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"GAME_IN_PROGRESS");
        UUID id = rows.get(0).sessionId();
        var attempts = rows.stream().map(Review::attempt).toList();
        // Do not hold a JDBC connection while waiting for the first reader.
        var summary = completed.get(id);
        if (summary == null) {
            summary = completed.size() >= 256 ? loadShared(room,id)
                    : completed.computeIfAbsent(id,key -> loadShared(room,key));
        }
        return Map.of("sessionId",id,"scores",summary.scores(),"grid",summary.game().grid(),
                "questions",summary.game().questions(),"attempts",attempts);
    }
}
