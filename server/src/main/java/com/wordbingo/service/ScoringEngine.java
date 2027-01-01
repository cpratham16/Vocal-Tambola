package com.wordbingo.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ScoringEngine {
    private final JdbcTemplate db;

    public static int points(long remainingMs, int durationMs, int streak) {
        long remaining = Math.max(0, Math.min(durationMs,remainingMs));
        return 100 + (int)(50L * remaining / durationMs) + Math.min(50,streak * 10);
    }

    private record Entry(UUID player, int streak, String word, long received, int index) {}

    // Caller holds the room/session lock. The close and the revision change commit together.
    void close(GameStore.Match game, boolean finished) {
        UUID id = game.id();
        int round = game.round();
        db.update("""
            insert into player_responses(session_id,player_id,round_index)
            select s.session_id,s.player_id,? from player_scores s join players p on p.id=s.player_id
            where s.session_id=? and not p.is_kicked
              and not exists (select from player_responses a where a.session_id=s.session_id
                              and a.player_id=s.player_id and a.round_index=?)
            on conflict do nothing
            """, round,id,round);
        var entries = db.query("""
            select s.player_id,s.current_streak,a.selected_word,a.received_ms,a.cell_index
            from player_scores s join players p on p.id=s.player_id
            join player_responses a using(session_id,player_id)
            where s.session_id=? and a.round_index=? and not p.is_kicked order by a.receipt_order
            """,(rs,n) -> new Entry(rs.getObject(1,UUID.class),rs.getInt(2),rs.getString(3),
                    rs.getLong(4),rs.getInt(5)),id,round);
        boolean won = Boolean.TRUE.equals(db.queryForObject("""
            select exists(select 1 from player_scores where session_id=? and bingo_achieved)
            """, Boolean.class,id));
        Map<UUID,Set<Integer>> marks = new HashMap<>();
        if (!won) db.query("""
            select player_id,cell_index from player_responses where session_id=? and is_correct
            """, rs -> { marks.computeIfAbsent(rs.getObject(1,UUID.class), k -> new HashSet<>()).add(rs.getInt(2)); },id);
        var lines = GridPolicy.forCount(game.questions().size()).lines();
        String answer = game.questions().get(round - 1).answer();
        List<Object[]> updates = new ArrayList<>(), totals = new ArrayList<>();
        for (Entry entry : entries) {
            boolean correct = answer.equals(entry.word());
            int streak = correct ? entry.streak() + 1 : 0;
            int score = correct ? points(game.deadline()-entry.received(), game.seconds()*1000, streak) : 0;
            int bonus = 0;
            if (correct && !won) {
                var cells = marks.computeIfAbsent(entry.player(), k -> new HashSet<>());
                cells.add(entry.index());
                if (lines.stream().anyMatch(cells::containsAll)) {
                    bonus = 200;
                    won = true;
                }
            }
            // New response rows already represent zero points, no mark and no streak.
            // A miss still resets a nonzero streak, even if no score is awarded.
            if (!correct && entry.streak() == 0) continue;
            if (correct) updates.add(new Object[]{true,score,streak,id,entry.player(),round});
            totals.add(new Object[]{score+bonus,correct ? 1 : 0,streak,streak,bonus>0,bonus,id,entry.player()});
        }
        if (!updates.isEmpty()) db.batchUpdate("""
            update player_responses set is_correct=?, score_earned=?, streak_at_time=?
            where session_id=? and player_id=? and round_index=?
            """,updates);
        if (!totals.isEmpty()) db.batchUpdate("""
            update player_scores set total_score=total_score+?,correct_count=correct_count+?,
                current_streak=?,max_streak=greatest(max_streak,?),bingo_achieved=bingo_achieved or ?,
                bingo_bonus=bingo_bonus+? where session_id=? and player_id=?
            """,totals);
        if (finished) db.update("""
            update player_scores s set rank=r.position from (
                select s.id,rank() over(order by total_score desc) as position
                from player_scores s join players p on p.id=s.player_id
                where s.session_id=? and not p.is_kicked
            ) r where s.id=r.id
            """,id);
    }
}
