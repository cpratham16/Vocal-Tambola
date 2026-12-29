package com.wordbingo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wordbingo.entity.Room;
import com.wordbingo.entity.GameSession;
import com.wordbingo.repository.GameSessionRepository;
import com.wordbingo.repository.PlayerRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class GameOrchestrator {

    private final LlmService llmService;
    private final ScoringEngine scoringEngine;
    private final GameSessionRepository sessionRepo;
    private final PlayerRepository playerRepo;
    private final SimpMessagingTemplate broker;
    private final ObjectMapper objectMapper;

    // In-memory game state (per room code)
    private final Map<String, GameState> activeGames = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(10);

    @Async
    public void initializeGame(Room room) {
        try {
            String code = room.getCode();
            log.info("[Game] Initializing game for room {}", code);

            // 1. Generate word bank via LLM
            LlmService.WordBank wordBank = llmService.generateWordBank(
                    room.getDifficulty(), room.getQuestionCount(), room.getQuestionType());

            // 2. Build grid
            int[] gridDims = gridDimensions(room.getDifficulty(), room.getQuestionCount());
            int rows = gridDims[0], cols = gridDims[1];
            List<String> allWords = new ArrayList<>();
            for (var q : wordBank.questions())
                allWords.add(q.answer());
            allWords.addAll(wordBank.distractors());
            Collections.shuffle(allWords);
            // Trim/pad to fill grid
            int cells = rows * cols;
            while (allWords.size() < cells)
                allWords.add("---");
            allWords = allWords.subList(0, cells);

            // Reshape into 2D grid
            List<List<String>> grid2d = new ArrayList<>();
            for (int r = 0; r < rows; r++) {
                grid2d.add(new ArrayList<>(allWords.subList(r * cols, r * cols + cols)));
            }

            // 3. Persist game session
            String gridJson = objectMapper.writeValueAsString(grid2d);
            String questionsJson = objectMapper.writeValueAsString(wordBank.questions());

            GameSession session = GameSession.builder()
                    .room(room)
                    .grid(gridJson)
                    .questions(questionsJson)
                    .gridRows((short) rows)
                    .gridCols((short) cols)
                    .startedAt(Instant.now())
                    .build();
            session = sessionRepo.save(session);

            // 4. Set up in-memory game state
            GameState state = new GameState(session.getId(), code, wordBank.questions(), room.getTimePerQuestion());
            activeGames.put(code, state);

            // 5. Broadcast GAME_STARTING
            Map<String, Object> startMsg = Map.of(
                    "event", "GAME_STARTING",
                    "sessionId", session.getId().toString(),
                    "grid", grid2d,
                    "gridRows", rows,
                    "gridCols", cols,
                    "totalRounds", wordBank.questions().size(),
                    "countdownSec", 5);
            broker.convertAndSend("/topic/game/" + code, startMsg);

            // 6. Wait 5 sec, then run rounds
            Thread.sleep(5000);
            runRounds(code, room.getTimePerQuestion());

        } catch (Exception e) {
            log.error("[Game] Error initializing game for room {}: {}", room.getCode(), e.getMessage(), e);
        }
    }

    private void runRounds(String code, int timeSec) throws InterruptedException {
        GameState state = activeGames.get(code);
        if (state == null)
            return;

        for (int round = 1; round <= state.questions().size(); round++) {
            var q = state.questions().get(round - 1);
            state.setCurrentRound(round);
            state.clearResponses();

            // Broadcast QUESTION_START
            broker.convertAndSend("/topic/game/" + code, Map.of(
                    "event", "QUESTION_START",
                    "round", round,
                    "clueType", q.clueType(),
                    "clueWord", q.clueWord(),
                    "totalSec", timeSec));

            // Tick every second
            for (int rem = timeSec; rem >= 0; rem--) {
                broker.convertAndSend("/topic/game/" + code, Map.of(
                        "event", "TIMER_TICK",
                        "round", round,
                        "remaining", rem));
                if (rem > 0)
                    Thread.sleep(1000);
            }

            // Evaluate responses
            Map<String, Object> roundResult = scoringEngine.evaluateRound(state, q);
            broker.convertAndSend("/topic/game/" + code, roundResult);

            // 5-second countdown between rounds
            if (round < state.questions().size()) {
                for (int nextIn = 5; nextIn >= 1; nextIn--) {
                    broker.convertAndSend("/topic/game/" + code, Map.of(
                            "event", "NEXT_ROUND_COUNTDOWN",
                            "round", round,
                            "nextRoundIn", nextIn));
                    Thread.sleep(1000);
                }
            }
        }

        // GAME_END
        Map<String, Object> endPayload = scoringEngine.buildGameEnd(state);
        broker.convertAndSend("/topic/game/" + code, endPayload);
        activeGames.remove(code);
    }

    public void receiveAnswer(String code, String playerId, String selectedWord, long answeredAt) {
        GameState state = activeGames.get(code);
        if (state == null)
            return;
        state.recordResponse(playerId, selectedWord, answeredAt);
    }

    private int[] gridDimensions(String difficulty, int questionCount) {
        return switch (difficulty.toUpperCase()) {
            case "EASY" -> new int[] { 4, 5 };
            case "HARD" -> new int[] { 6, 6 };
            default -> new int[] { 5, 6 }; // MEDIUM
        };
    }

    // ─── Inner record: GameState ───────────────────────────────────────────────
    public static class GameState {
        private final java.util.UUID sessionId;
        private final String roomCode;
        private final List<LlmService.Question> questions;
        private final int timeSec;
        private int currentRound = 0;
        // playerId → { word, answeredAt }
        private final Map<String, PlayerAnswer> responses = new ConcurrentHashMap<>();
        // playerId → running score
        private final Map<String, Integer> scores = new ConcurrentHashMap<>();
        // playerId → streak
        private final Map<String, Integer> streaks = new ConcurrentHashMap<>();
        // first bingo winner
        private String bingoWinner = null;
        // playerId → set of grid indices correctly marked
        private final Map<String, Set<Integer>> correctMarks = new ConcurrentHashMap<>();

        public GameState(java.util.UUID sessionId, String roomCode,
                List<LlmService.Question> questions, int timeSec) {
            this.sessionId = sessionId;
            this.roomCode = roomCode;
            this.questions = questions;
            this.timeSec = timeSec;
        }

        public void setCurrentRound(int r) {
            this.currentRound = r;
        }

        public void clearResponses() {
            responses.clear();
        }

        public void recordResponse(String pid, String word, long ts) {
            responses.compute(pid, (key, existing) -> {
                if (existing == null) {
                    return new PlayerAnswer(word, ts);
                }
                // Allow changing selected option in the same round while preserving
                // earliest response time for fair time-bonus scoring.
                return new PlayerAnswer(word, Math.min(existing.answeredAtMs(), ts));
            });
        }

        public java.util.UUID getSessionId() {
            return sessionId;
        }

        public String getRoomCode() {
            return roomCode;
        }

        public List<LlmService.Question> questions() {
            return questions;
        }

        public int getCurrentRound() {
            return currentRound;
        }

        public int getTimeSec() {
            return timeSec;
        }

        public Map<String, PlayerAnswer> getResponses() {
            return responses;
        }

        public Map<String, Integer> getScores() {
            return scores;
        }

        public Map<String, Integer> getStreaks() {
            return streaks;
        }

        public String getBingoWinner() {
            return bingoWinner;
        }

        public void setBingoWinner(String w) {
            this.bingoWinner = w;
        }

        public Map<String, Set<Integer>> getCorrectMarks() {
            return correctMarks;
        }
    }

    public record PlayerAnswer(String word, long answeredAtMs) {
    }
}
