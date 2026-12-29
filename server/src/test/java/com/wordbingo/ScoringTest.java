package com.wordbingo;

import com.wordbingo.service.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class ScoringTest {
    @Test void boundariesAndBonusCap() {
        var match = new GameStore.Match(UUID.randomUUID(),"ROOM","ROUND_ACTIVE",3,20000,5,10,List.of(),List.of());
        assertThat(match.accepting(3,9999)).isFalse();
        assertThat(match.accepting(3,10000)).isTrue();
        assertThat(match.accepting(3,19999)).isTrue();
        assertThat(match.accepting(3,20000)).isFalse();
        assertThat(match.accepting(2,15000)).isFalse();
        assertThat(ScoringEngine.points(5000,10000,1)).isEqualTo(135);
        assertThat(ScoringEngine.points(10000,10000,6)).isEqualTo(200);
    }
}
