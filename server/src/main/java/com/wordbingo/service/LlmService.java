package com.wordbingo.service;

import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

@Service
@RequiredArgsConstructor
public class LlmService {
    private final WebClient.Builder webClientBuilder;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final io.micrometer.core.instrument.MeterRegistry metrics;

    private void count(String outcome) {
        metrics.counter("game.bank","outcome",outcome).increment();
    }
    @Value("${app.mcp.url}") private String url;
    @Value("${BANK_TOKEN:}") private String token;
    @Value("${BANK_CACHE:false}") private boolean cache;

    public record Question(int round, String clueType, String clueWord, String answer,
                           String definition, String example) {}
    public record WordBank(List<Question> questions, List<String> distractors) {}
    private record Response(WordBank content) {}

    public WordBank forRoom(com.wordbingo.entity.Room room) {
        if (room.getCustomBank() == null)
            return generateWordBank(room.getDifficulty(),room.getQuestionCount(),room.getQuestionType());
        // A teacher's list never goes to the provider or shared cache.
        return validate(json.readValue(room.getCustomBank(),WordBank.class),
                room.getQuestionCount(),room.getQuestionType());
    }

    public String encodeVocabulary(String text, String level, int count, String type) {
        return json.writeValueAsString(custom(text,level,count,type,new Random()));
    }

    /** Preserve lesson order. Mixed lessons alternate, beginning with a synonym. */
    public static WordBank custom(String text, String level, int count, String type, Random random) {
        var lines = text.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
        if (lines.size()!=count || text.length()>24000) throw new IllegalArgumentException("Wrong size");
        var questions = new ArrayList<Question>();
        var reserved = new HashSet<String>();
        for (int i=0; i<count; i++) {
            var fields = lines.get(i).split("[|\\t]",-1);
            if (fields.length!=4) throw new IllegalArgumentException("Invalid vocabulary row");
            Arrays.setAll(fields,j -> fields[j].strip());
            for (String value : fields)
                if (value.codePoints().anyMatch(Character::isISOControl))
                    throw new IllegalArgumentException("Invalid control character");
            String mode = "MIXED".equals(type) ? (i%2==0 ? "SYNONYM" : "ANTONYM") : type;
            questions.add(new Question(i+1,mode,fields[1],fields[0],fields[2],fields[3]));
            reserved.add(fields[0].toLowerCase(Locale.ROOT));
            reserved.add(fields[1].toLowerCase(Locale.ROOT));
        }
        int extras = GridPolicy.forCount(count).size()-count;
        var distractors = new ArrayList<String>();
        // Prefer extras of the chosen difficulty, then fill any gaps from other levels.
        for (String difficulty : new LinkedHashSet<>(List.of(level,"EASY","MEDIUM","HARD"))) {
            var entries = new ArrayList<>(vocabulary.computeIfAbsent(difficulty,LlmService::loadVocabulary));
            Collections.shuffle(entries,random);
            for (var entry : entries) {
                if (distractors.size()==extras) break;
                if (reserved.add(entry[0].toLowerCase(Locale.ROOT))) distractors.add(entry[0]);
            }
            if (distractors.size()==extras) break;
        }
        return validate(new WordBank(questions,distractors),count,type);
    }

    public WordBank generateWordBank(String difficulty, int count, String type) {
        if (token.isBlank()) {
            count("offline");
            return offline(difficulty, count, type, new Random());
        }
        String key = "wbank:v2:" + difficulty + ":" + count + ":" + type;
        if (cache) {
            try {
                var saved = redis.opsForValue().get(key);
                if (saved != null) {
                    var hit = validate(json.readValue(saved, WordBank.class), count, type);
                    count("hit");
                    return hit;
                }
            } catch (Exception ignored) { count("cache_read_error"); }
        }
        WordBank bank;
        try {
            var types = type.equals("MIXED") ? List.of("SYNONYM", "ANTONYM") : List.of(type);
            var input = Map.of("difficulty", difficulty, "question_types", types, "question_count", count,
                    "grid_size", GridPolicy.forCount(count).size());
            var result = webClientBuilder.clone().baseUrl(url).build().post().uri("/call")
                    .headers(h -> h.setBearerAuth(token))
                    .bodyValue(Map.of("tool", "generate_word_bank", "input", input))
                    .retrieve().bodyToMono(Response.class).block(Duration.ofSeconds(12));
            bank = validate(Objects.requireNonNull(result).content(), count, type);
        } catch (RuntimeException ignored) {
            count("fallback");
            return offline(difficulty, count, type, new Random());
        }
        count("generated");
        if (cache) {
            try { redis.opsForValue().set(key, json.writeValueAsString(bank), Duration.ofHours(1)); }
            catch (Exception ignored) { count("cache_write_error"); }
        }
        return bank;
    }

    private static final java.util.regex.Pattern CLUE = java.util.regex.Pattern.compile("[A-Za-z][A-Za-z '-]{0,49}");
    private static final java.util.regex.Pattern CELL = java.util.regex.Pattern.compile("[A-Za-z][A-Za-z'-]{0,29}");
    private static final Map<String,List<String[]>> vocabulary = new java.util.concurrent.ConcurrentHashMap<>();

    private static List<String[]> loadVocabulary(String difficulty) {
        var file = new ClassPathResource("banks/v1/" + difficulty + ".txt");
        try (var in = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            return in.lines().map(line -> line.split("\\|")).toList();
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    public static WordBank offline(String difficulty, int count, String type, Random random) {
        if (!Set.of("EASY","MEDIUM","HARD").contains(difficulty)) throw new IllegalArgumentException();
        var entries = new ArrayList<>(vocabulary.computeIfAbsent(difficulty,LlmService::loadVocabulary));
        Collections.shuffle(entries, random);
        List<Question> questions = new ArrayList<>();
        List<String> distractors = new ArrayList<>();
        for (int i = 0; i < GridPolicy.forCount(count).size(); i++) {
            var row = entries.get(i);
            if (i >= count) distractors.add(row[0]);
            else {
                String mode = type.equals("MIXED") ? (i % 2 == 0 ? "SYNONYM" : "ANTONYM") : type;
                questions.add(new Question(i+1, mode, row[mode.equals("SYNONYM") ? 1 : 2], row[0], row[3], row[4]));
            }
        }
        return validate(new WordBank(questions, distractors), count, type);
    }

    public static WordBank validate(WordBank bank, int count, String type) {
        var words = new HashSet<String>();
        var clues = new HashSet<String>();
        var modes = new HashSet<String>();
        if (bank.questions().size() != count || bank.distractors().size() != GridPolicy.forCount(count).size() - count)
            throw new IllegalArgumentException("Wrong size");
        for (int i = 0; i < count; i++) {
            var q = bank.questions().get(i);
            if (q.round() != i+1 || !Set.of("SYNONYM", "ANTONYM").contains(q.clueType())
                    || !(type.equals("MIXED") || type.equals(q.clueType()))
                    || !clues.add(q.clueWord().toLowerCase(Locale.ROOT))
                    || !CLUE.matcher(q.clueWord()).matches()
                    || q.definition().isBlank() || q.example().isBlank()
                    || q.definition().length() > 300 || q.example().length() > 300)
                throw new IllegalArgumentException("Invalid question");
            modes.add(q.clueType());
            addWord(words, q.answer());
        }
        bank.distractors().forEach(w -> addWord(words, w));
        if (!Collections.disjoint(words, clues) || (type.equals("MIXED") && modes.size() < 2))
            throw new IllegalArgumentException("Ambiguous bank");
        return bank;
    }

    private static void addWord(Set<String> words, String word) {
        if (!CELL.matcher(word).matches() || !words.add(word.toLowerCase(Locale.ROOT)))
            throw new IllegalArgumentException("Duplicate or invalid cell");
    }
}
