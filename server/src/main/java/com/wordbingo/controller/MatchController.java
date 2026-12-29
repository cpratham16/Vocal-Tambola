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
@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
public class MatchController {
    private final JdbcTemplate db;
    private final GameStore store;
    private final Clock clock;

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
            var q = game.questions().get(game.round()-1);
            state.put("currentQuestion",Map.of("clueType",q.clueType(),"clueWord",q.clueWord()));
            var selection = db.queryForList("""
                select cell_index from player_responses where session_id=? and player_id=? and round_index=?
                """, Integer.class, game.id(), UUID.fromString(principal.getName()), game.round());
            if (!selection.isEmpty()) state.put("myCell",selection.get(0));
        }
        return state;
    }

    @GetMapping("/results")
    public Map<String,Object> results(@PathVariable String code, Principal principal) {
        var game = store.get(code.toUpperCase(Locale.ROOT),false);
        if (!game.phase().equals("GAME_END"))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"GAME_IN_PROGRESS");
        var scores = db.queryForList("""
            select s.rank,s.player_id as "playerId",p.display_name as "displayName",s.total_score as "totalScore",
                s.correct_count as "correctCount",s.max_streak as "maxStreak",s.bingo_achieved as "bingoAchieved"
            from player_scores s join players p on p.id=s.player_id
            where s.session_id=? and s.rank is not null order by s.rank,p.connected_at,p.id
            """,game.id());
        var attempts = db.queryForList("""
            select round_index as round,cell_index as "cellIndex",selected_word as "selectedWord",
                is_correct as correct,score_earned as points from player_responses
            where session_id=? and player_id=? order by round_index
            """,game.id(),UUID.fromString(principal.getName()));
        return Map.of("sessionId",game.id(),"scores",scores,"grid",game.grid(),
                "questions",game.questions(),"attempts",attempts);
    }
}
