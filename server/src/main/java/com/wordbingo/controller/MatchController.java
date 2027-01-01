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

    @GetMapping("/results")
    public Map<String,Object> results(@PathVariable String code, Principal principal) {
        String room = code.toUpperCase(Locale.ROOT);
        // A finished session contains one row per round, including missed turns.
        // Resolve its identity and this player's history in the same snapshot.
        var attempts = db.queryForList("""
            select a.session_id, a.round_index as round,a.cell_index as "cellIndex",
                a.selected_word as "selectedWord",a.is_correct as correct,a.score_earned as points
            from rooms r join player_responses a on a.session_id=r.attempt_id
            where r.code=? and r.status='FINISHED' and r.expires_at>now() and a.player_id=?
            order by a.round_index
            """,room,UUID.fromString(principal.getName()));
        if (attempts.isEmpty())
            throw new ResponseStatusException(HttpStatus.CONFLICT,"GAME_IN_PROGRESS");
        UUID id = (UUID) attempts.get(0).get("session_id");
        attempts.forEach(a -> a.remove("session_id"));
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
