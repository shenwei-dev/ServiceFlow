package com.serviceflow.sla;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class SlaCalculatorTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 1, 1, 9, 0);

    @Test
    void dueTimesAreCalculatedFromMinutes() {
        assertThat(SlaCalculator.responseDue(START, 120)).isEqualTo(START.plusHours(2));
        assertThat(SlaCalculator.resolutionDue(START, 1440)).isEqualTo(START.plusDays(1));
    }

    @Test
    void exactlyDueIsNotBreachedButOneNanoAfterIs() {
        LocalDateTime due = START.plusHours(2);
        assertThat(SlaCalculator.isBreached(due, due)).isFalse();
        assertThat(SlaCalculator.isBreached(due, due.plusNanos(1))).isTrue();
        assertThat(SlaCalculator.isBreached(due, due.minusNanos(1))).isFalse();
    }

    @Test
    void pauseOnlyExtendsResolutionDueAndClampsNegativeDuration() {
        LocalDateTime due = START.plusDays(1);
        assertThat(SlaCalculator.extendResolutionDue(due, 3600)).isEqualTo(due.plusHours(1));
        assertThat(SlaCalculator.extendResolutionDue(due, 0)).isEqualTo(due);
        assertThat(SlaCalculator.extendResolutionDue(due, -60)).isEqualTo(due);
    }
}
