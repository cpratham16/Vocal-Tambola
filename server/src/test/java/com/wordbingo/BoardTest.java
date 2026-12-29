package com.wordbingo;

import com.wordbingo.service.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class BoardTest {
    @Test void everyConfigurationIsSolvable() {
        for (String difficulty : List.of("EASY","MEDIUM","HARD"))
        for (String mode : List.of("SYNONYM","ANTONYM","MIXED"))
        for (int count : List.of(10,15,20,25,30))
        for (int seed = 0; seed < 20; seed++) {
            var random = new Random(seed);
            var bank = LlmService.offline(difficulty, count, mode, random);
            var policy = GridPolicy.forCount(count);
            var cells = policy.build(bank, random).stream().flatMap(List::stream).toList();
            assertThat(cells).hasSize(policy.size()).doesNotHaveDuplicates().doesNotContain("---");
            var answers = bank.questions().stream().map(LlmService.Question::answer).toList();
            assertThat(cells).containsAll(answers);
            assertThat(policy.lines().stream().anyMatch(line ->
                    line.stream().allMatch(i -> answers.contains(cells.get(i))))).isTrue();
        }
    }

    @Test void rejectsRepeatedAnswerAsDistractor() {
        var bank = LlmService.offline("MEDIUM", 20, "MIXED", new Random(1));
        bank.distractors().set(0, bank.questions().get(0).answer().toUpperCase(Locale.ROOT));
        assertThatThrownBy(() -> LlmService.validate(bank, 20, "MIXED")).isInstanceOf(IllegalArgumentException.class);
    }
}
