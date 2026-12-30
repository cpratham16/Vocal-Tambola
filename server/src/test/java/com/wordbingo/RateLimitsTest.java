package com.wordbingo;

import com.wordbingo.config.RateLimits;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimitsTest {
    @Test void fullWindowStillServesKnownKeysAndResetsAtMinuteBoundary() {
        Clock clock = mock(Clock.class);
        when(clock.millis()).thenReturn(59_999L);
        var limits = new RateLimits(clock);
        for (int i = 0; i < 20_000; i++) assertThat(limits.allow("member"+i,2)).isTrue();
        assertThat(limits.allow("new",2)).isFalse();
        assertThat(limits.allow("member0",2)).isTrue();
        assertThat(limits.allow("member0",2)).isFalse();
        when(clock.millis()).thenReturn(60_000L);
        assertThat(limits.allow("new",2)).isTrue();
        assertThat(limits.allow("member0",2)).isTrue();
        assertThat(limits.allow("disabled",0)).isFalse();
    }
}
