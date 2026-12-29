package com.wordbingo.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
@Slf4j
public class ScoringEngine {

    private static final int BASE_SCORE = 100;
    private static final int TIME_BONUS_MAX = 50;
    private static final int STREAK_BONUS_PER = 10;
    private static final int STREAK_BONUS_MAX = 50;
    private static final int BINGO_BONUS = 200;

    /**
     * Evaluate all player responses for one round.
     * Returns a ROUND_END event payload ready for WebSocket broadcast.
     */
    public Map<String, Object> evaluateRound(GameOrchestrator.GameState state, LlmService.Question question) {
        List<Map<String, Object>> roundResults = new ArrayList<>();
        long roundStartMs = System.currentTimeMillis() - (long) state.getTimeSec() * 1000;

        for (var entry : state.getResponses().entrySet()) {
            String playerId = entry.getKey();
            var answer = entry.getValue();
            boolean correct = question.answer().equalsIgnoreCase(answer.word());

            // Time bonus
            long elapsedMs = Math.max(0, answer.answeredAtMs() - roundStartMs);
            double remaining = Math.max(0, state.getTimeSec() - elapsedMs / 1000.0);
            int timeBonus = (int) Math.floor((remaining / state.getTimeSec()) * TIME_BONUS_MAX);

            // Streak
            int streak = state.getStreaks().getOrDefault(playerId, 0);
            int streakBonus = 0;
            if (correct) {
                streak++;
                streakBonus = Math.min(streak * STREAK_BONUS_PER, STREAK_BONUS_MAX);
            } else {
                streak = 0;
            }
            state.getStreaks().put(playerId, streak);

            int roundScore = correct ? (BASE_SCORE + timeBonus + streakBonus) : 0;
            int newTotal = state.getScores().merge(playerId, roundScore, Integer::sum);

            roundResults.add(Map.of(
                    "playerId", playerId,
                    "selectedWord", answer.word(),
                    "isCorrect", correct,
                    "scoreEarned", roundScore,
                    "totalScore", newTotal,
                    "streak", streak));
        }

        // Also add players who didn't answer
        // (No action needed — they just get 0)

        return Map.of(
                "event", "ROUND_END",
                "round", state.getCurrentRound(),
                "correctAnswer", question.answer(),
                "roundResults", roundResults);
    }

    /**
     * Build the GAME_END payload with final rankings.
     */
    public Map<String, Object> buildGameEnd(GameOrchestrator.GameState state) {
        List<Map<String, Object>> scores = new ArrayList<>();
        state.getScores().forEach((pid, total) -> {
            scores.add(new HashMap<>(Map.of(
                    "playerId", pid,
                    "displayName", "Player", // enriched by controller
                    "totalScore", total,
                    "correctCount", 0, // placeholder
                    "maxStreak", state.getStreaks().getOrDefault(pid, 0),
                    "bingoAchieved", pid.equals(state.getBingoWinner()))));
        });

        // Sort by total score descending
        scores.sort((a, b) -> Integer.compare((int) b.get("totalScore"), (int) a.get("totalScore")));
        for (int i = 0; i < scores.size(); i++)
            scores.get(i).put("rank", i + 1);

        return Map.of(
                "event", "GAME_END",
                "scores", scores,
                "revealData", List.of() // populated by LLM definitions
        );
    }

    public int computeBingoBonus() {
        return BINGO_BONUS;
    }
}
