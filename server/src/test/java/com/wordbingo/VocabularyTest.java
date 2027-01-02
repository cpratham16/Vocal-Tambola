package com.wordbingo;

import com.wordbingo.service.GridPolicy;
import com.wordbingo.service.LlmService;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.stream.*;
import static org.assertj.core.api.Assertions.*;

class VocabularyTest {
    static String list(int count) {
        return IntStream.range(0,count).mapToObj(i -> {
            String suffix = ""+(char)('a'+i/26)+(char)('a'+i%26);
            return "Word"+suffix+"|Clue"+suffix+"|Meaning.|Example.";
        }).collect(Collectors.joining("\r\n"));
    }

    @Test void validatesEveryCountLevelAndMode() {
        for (int count : List.of(10,15,20,25,30))
            for (String level : List.of("EASY","MEDIUM","HARD"))
                for (String type : List.of("SYNONYM","ANTONYM","MIXED")) {
                    var bank = LlmService.custom(list(count).replace('|','\t'),level,count,type,new Random(1));
                    var grid = GridPolicy.forCount(count).build(bank,new Random(2));
                    var cells = grid.stream().flatMap(List::stream).toList();
                    assertThat(cells).doesNotHaveDuplicates().hasSize(GridPolicy.forCount(count).size());
                    assertThat(bank.questions()).hasSize(count);
                    for (var q : bank.questions()) {
                        assertThat(cells).contains(q.answer()).doesNotContain(q.clueWord());
                        assertThat(q.clueType()).isEqualTo(type.equals("MIXED") ?
                                (q.round()%2==1 ? "SYNONYM" : "ANTONYM") : type);
                    }
                }
    }

    @Test void rejectsBadFieldsAndCrossRowAmbiguity() {
        String valid = list(10);
        for (String data : List.of(list(9), valid.replace("Wordaa","WORDAB"),
                valid.replace("Clueaa","wordAB"),valid.replace("Clueab","CLUEAA"),
                valid.replace("Meaning."," "),valid.replace("Example.","x".repeat(301)),
                valid.replace("Clueaa","<b>"),valid.replace("Wordaa","bad word"),valid+"|extra"))
            assertThatIllegalArgumentException().isThrownBy(() ->
                    LlmService.custom(data,"EASY",10,"MIXED",new Random()));
    }
}
