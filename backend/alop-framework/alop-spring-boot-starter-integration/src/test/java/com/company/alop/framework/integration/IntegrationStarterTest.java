package com.company.alop.framework.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class IntegrationStarterTest {

    private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

    @Test
    void integrationOutcomeFactoriesNormalizeFieldsAndFlagUnknown() {
        IntegrationOutcome ok = IntegrationOutcome.succeeded(" ext-1 ", NOW);
        assertEquals(IntegrationOutcome.Status.SUCCEEDED, ok.status());
        assertEquals("ext-1", ok.externalReference());
        assertFalse(ok.isUnknown());

        IntegrationOutcome retryable = IntegrationOutcome.retryableFailure(" TIMEOUT ", " temporary ", NOW);
        assertEquals(IntegrationOutcome.Status.RETRYABLE_FAILED, retryable.status());
        assertEquals("TIMEOUT", retryable.errorCode());
        assertEquals("temporary", retryable.errorMessage());
        assertFalse(retryable.isUnknown());

        IntegrationOutcome nonRetryable = IntegrationOutcome.nonRetryableFailure(null, null, NOW);
        assertEquals("", nonRetryable.errorCode());
        assertEquals("", nonRetryable.errorMessage());
        assertFalse(nonRetryable.isUnknown());

        IntegrationOutcome unknown = IntegrationOutcome.unknown("NET_DROP", "response lost", NOW);
        assertTrue(unknown.isUnknown());

        assertThrows(NullPointerException.class, () ->
                new IntegrationOutcome(null, "ref", "", "", NOW));
        assertThrows(NullPointerException.class, () ->
                new IntegrationOutcome(IntegrationOutcome.Status.SUCCEEDED, "ref", "", "", null));
    }

    @Test
    void retryPolicyBlocksBlindRetriesOnUnknownAndNonRetryableOutcomes() {
        IntegrationRetryPolicy policy = IntegrationRetryPolicy.standard();
        assertEquals(3, policy.maxAttempts());
        assertEquals(Duration.ofMillis(200), policy.initialBackoff());
        assertEquals(2.0, policy.multiplier());
        assertEquals(Duration.ofSeconds(10), policy.maxBackoff());

        assertTrue(policy.shouldRetry(IntegrationOutcome.Status.RETRYABLE_FAILED, 1));
        assertTrue(policy.shouldRetry(IntegrationOutcome.Status.RETRYABLE_FAILED, 2));
        assertFalse(policy.shouldRetry(IntegrationOutcome.Status.RETRYABLE_FAILED, 3));
        assertFalse(policy.shouldRetry(IntegrationOutcome.Status.RETRYABLE_FAILED, 0));

        assertFalse(policy.shouldRetry(IntegrationOutcome.Status.UNKNOWN, 1));
        assertFalse(policy.shouldRetry(IntegrationOutcome.Status.UNKNOWN, 2));
        assertFalse(policy.shouldRetry(IntegrationOutcome.Status.NON_RETRYABLE_FAILED, 1));
        assertFalse(policy.shouldRetry(IntegrationOutcome.Status.SUCCEEDED, 1));
        assertThrows(NullPointerException.class, () -> policy.shouldRetry(null, 1));
    }

    @Test
    void retryPolicyComputesBoundedExponentialBackoffAndValidatesConfig() {
        IntegrationRetryPolicy policy = new IntegrationRetryPolicy(
                5, Duration.ofMillis(100), 2.0, Duration.ofMillis(500));

        assertEquals(Duration.ofMillis(100), policy.nextBackoff(1));
        assertEquals(Duration.ofMillis(200), policy.nextBackoff(2));
        assertEquals(Duration.ofMillis(400), policy.nextBackoff(3));
        assertEquals(Duration.ofMillis(500), policy.nextBackoff(4));
        assertEquals(Duration.ofMillis(500), policy.nextBackoff(2000));
        assertThrows(IllegalArgumentException.class, () -> policy.nextBackoff(0));

        assertThrows(IllegalArgumentException.class, () ->
                new IntegrationRetryPolicy(0, Duration.ofMillis(100), 2.0, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () ->
                new IntegrationRetryPolicy(1, Duration.ZERO, 2.0, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () ->
                new IntegrationRetryPolicy(1, Duration.ofSeconds(2), 2.0, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () ->
                new IntegrationRetryPolicy(1, Duration.ofMillis(100), 0.5, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () ->
                new IntegrationRetryPolicy(1, Duration.ofMillis(100), Double.NaN, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () ->
                new IntegrationRetryPolicy(1, Duration.ofMillis(100), Double.POSITIVE_INFINITY, Duration.ofSeconds(1)));
    }

    @Test
    void integrationTaskSpecDefensivelyCopiesHeadersAndValidatesInputs() {
        Map<String, String> sourceHeaders = new HashMap<>();
        sourceHeaders.put("X-Source", "alop");

        IntegrationTaskSpec spec = new IntegrationTaskSpec(
                42L, " wechatpay ", " charge ", " idem-1 ", sourceHeaders, Duration.ofSeconds(5));
        sourceHeaders.put("X-Mutated", "bad");

        assertEquals("wechatpay", spec.provider());
        assertEquals("charge", spec.operation());
        assertEquals("idem-1", spec.idempotencyKey());
        assertEquals(Map.of("X-Source", "alop"), spec.headers());
        assertThrows(UnsupportedOperationException.class, () -> spec.headers().put("k", "v"));

        IntegrationTaskSpec noHeaders = new IntegrationTaskSpec(
                1L, "sms", "send", "idem-2", null, Duration.ofSeconds(1));
        assertEquals(Map.of(), noHeaders.headers());

        assertThrows(IllegalArgumentException.class, () ->
                new IntegrationTaskSpec(0L, "p", "op", "k", null, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () ->
                new IntegrationTaskSpec(1L, " ", "op", "k", null, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () ->
                new IntegrationTaskSpec(1L, "p", "", "k", null, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () ->
                new IntegrationTaskSpec(1L, "p", "op", " ", null, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () ->
                new IntegrationTaskSpec(1L, "p", "op", "k", null, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () ->
                new IntegrationTaskSpec(1L, "p", "op", "k", null, Duration.ofSeconds(-1)));
    }
}
