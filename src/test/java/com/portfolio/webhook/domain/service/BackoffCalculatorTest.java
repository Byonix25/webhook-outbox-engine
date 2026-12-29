package com.portfolio.webhook.domain.service;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class BackoffCalculatorTest {

    @Test
    void shouldComputeExponentialBackoffWithCapAndEqualJitter() {
        BackoffCalculator maxJitter = new BackoffCalculator(1000, 5000, () -> 1.0);
        BackoffCalculator minJitter = new BackoffCalculator(1000, 5000, () -> 0.0);

        assertThat(maxJitter.nextDelay(1)).isEqualTo(Duration.ofMillis(1000));
        assertThat(maxJitter.nextDelay(2)).isEqualTo(Duration.ofMillis(2000));
        assertThat(maxJitter.nextDelay(3)).isEqualTo(Duration.ofMillis(4000));
        assertThat(maxJitter.nextDelay(4)).isEqualTo(Duration.ofMillis(5000)); // capped

        assertThat(minJitter.nextDelay(1)).isEqualTo(Duration.ofMillis(500));
        assertThat(minJitter.nextDelay(4)).isEqualTo(Duration.ofMillis(2500)); // 0.5 * cap
    }
}
