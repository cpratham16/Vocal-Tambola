package com.wordbingo.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class LlmService {

    private final WebClient.Builder webClientBuilder;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    @Value("${app.mcp.url}")
    private String mcpUrl;

    // ─── Records ───────────────────────────────────────────────────────────────
    public record Question(int round, String clueType, String clueWord, String answer,
            String definition, String example) {
    }

    public record WordBank(List<Question> questions, List<String> distractors) {
    }

    // ─── Redis cache TTL ───────────────────────────────────────────────────────
    private static final Duration CACHE_TTL = Duration.ofHours(1);

    public WordBank generateWordBank(String difficulty, int questionCount, String questionType) {
        String cacheKey = "wbank:" + difficulty + ":" + questionCount + ":" + questionType;
        try {
            String cached = redis.opsForValue().get(cacheKey);
            if (cached != null) {
                log.info("[LLM] Cache hit for {}", cacheKey);
                return objectMapper.readValue(cached, WordBank.class);
            }
        } catch (Exception e) {
            log.warn("[LLM] Cache read failed: {}", e.getMessage());
        }

        try {
            WordBank wordBank = callMcpServer(difficulty, questionCount, questionType);
            redis.opsForValue().set(cacheKey, objectMapper.writeValueAsString(wordBank), CACHE_TTL);
            return wordBank;
        } catch (Exception e) {
            log.error("[LLM] MCP call failed, using fallback: {}", e.getMessage());
            return getFallbackWordBank(difficulty, questionCount);
        }
    }

    private WordBank callMcpServer(String difficulty, int questionCount, String questionType) {
        WebClient client = webClientBuilder.baseUrl(mcpUrl).build();
        var request = Map.of(
                "tool", "generate_word_bank",
                "input", Map.of(
                        "difficulty", difficulty.toLowerCase(),
                        "question_count", questionCount,
                        "question_types",
                        questionType.equals("MIXED") ? List.of("synonym", "antonym")
                                : List.of(questionType.toLowerCase()),
                        "grid_size", gridSize(difficulty, questionCount)));
        String response = client.post()
                .uri("/call")
                .bodyValue(request)
                .retrieve()
                .bodyToMono(String.class)
                .block(Duration.ofSeconds(30));

        try {
            var result = objectMapper.readValue(response, new TypeReference<Map<String, Object>>() {
            });
            return parseWordBankFromMcpResponse(result);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse MCP response", e);
        }
    }

    @SuppressWarnings("unchecked")
    private WordBank parseWordBankFromMcpResponse(Map<String, Object> result) throws Exception {
        var content = (Map<String, Object>) result.get("content");
        String json = objectMapper.writeValueAsString(content);
        return objectMapper.readValue(json, WordBank.class);
    }

    private WordBank getFallbackWordBank(String difficulty, int questionCount) {
        // Minimal hardcoded fallback
        List<Question> questions = new ArrayList<>();
        List<String[]> bankData = List.of(
                new String[] { "SYNONYM", "Happy", "Jovial", "Cheerful and friendly.", "She was in a jovial mood." },
                new String[] { "ANTONYM", "Happy", "Sullen", "Morose and unfriendly.", "He gave a sullen reply." },
                new String[] { "SYNONYM", "Big", "Colossal", "Extremely large.", "A colossal statue stood there." },
                new String[] { "ANTONYM", "Fast", "Sluggish", "Moving slowly.", "Progress was sluggish." },
                new String[] { "SYNONYM", "Smart", "Astute", "Clever and perceptive.", "She was an astute observer." },
                new String[] { "ANTONYM", "Brave", "Timid", "Lacking confidence.", "He was too timid to speak." },
                new String[] { "SYNONYM", "Tired", "Weary", "Exhausted.", "She felt weary after work." },
                new String[] { "ANTONYM", "Kind", "Callous", "Insensitive to others.", "A callous remark." },
                new String[] { "SYNONYM", "Angry", "Irate", "Extremely angry.", "The irate customer complained." },
                new String[] { "ANTONYM", "Noisy", "Hushed", "Quiet and subdued.", "A hushed library." },
                new String[] { "SYNONYM", "Old", "Ancient", "Very old.", "An ancient artifact." },
                new String[] { "ANTONYM", "Simple", "Complex", "Not easy to understand.", "A complex problem." },
                new String[] { "SYNONYM", "Poor", "Destitute", "In extreme poverty.", "A destitute family." },
                new String[] { "ANTONYM", "Light", "Ponderous", "Heavy and unwieldy.", "A ponderous load." },
                new String[] { "SYNONYM", "Calm", "Serene", "Peaceful and untroubled.", "A serene landscape." },
                new String[] { "ANTONYM", "Clear", "Murky", "Dark and dirty.", "Murky water." },
                new String[] { "SYNONYM", "Evil", "Wicked", "Morally wrong.", "A wicked plan." },
                new String[] { "ANTONYM", "Dull", "Vivid", "Intensely bright.", "Vivid colours." },
                new String[] { "SYNONYM", "Strange", "Peculiar", "Unusual and puzzling.", "A peculiar smell." },
                new String[] { "ANTONYM", "Rigid", "Flexible", "Able to bend.", "A flexible approach." },
                new String[] { "SYNONYM", "Quick", "Swift", "Moving at speed.", "A swift runner." },
                new String[] { "ANTONYM", "Loud", "Muted", "Quiet and low.", "A muted response." },
                new String[] { "SYNONYM", "Hate", "Detest", "To feel strong dislike.", "She detests dishonesty." },
                new String[] { "ANTONYM", "Wet", "Parched", "Extremely dry.", "Parched earth." },
                new String[] { "SYNONYM", "Begin", "Commence", "To start.", "The lecture will commence soon." },
                new String[] { "ANTONYM", "Agree", "Dissent", "To disagree.", "He chose to dissent." },
                new String[] { "SYNONYM", "Help", "Assist", "To give support.", "She assisted the teacher." },
                new String[] { "ANTONYM", "Honest", "Deceitful", "Misleading others.", "A deceitful person." },
                new String[] { "SYNONYM", "Small", "Petite", "Attractively small.", "A petite figure." },
                new String[] { "ANTONYM", "Hot", "Frigid", "Intensely cold.", "A frigid winter." });
        for (int i = 0; i < Math.min(questionCount, bankData.size()); i++) {
            var d = bankData.get(i);
            questions.add(new Question(i + 1, d[0], d[1], d[2], d[3], d[4]));
        }
        List<String> distractors = List.of("Pensive", "Morose", "Gloomy", "Radiant", "Stoic",
                "Austere", "Cryptic", "Languid", "Sombre", "Terse");
        return new WordBank(questions, distractors);
    }

    private int gridSize(String difficulty, int questionCount) {
        return switch (difficulty.toUpperCase()) {
            case "EASY" -> 20;
            case "HARD" -> 36;
            default -> 30;
        };
    }
}
