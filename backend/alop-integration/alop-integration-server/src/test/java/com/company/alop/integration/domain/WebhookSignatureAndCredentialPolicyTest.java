package com.company.alop.integration.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.api.enums.CredentialStatus;
import com.company.alop.integration.domain.credentialmetadata.CredentialMetadata;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import com.company.alop.integration.domain.policy.CredentialReferencePolicy;
import com.company.alop.integration.domain.policy.WebhookSignaturePolicy;
import com.company.alop.integration.domain.service.IntegrationDomainService;
import com.company.alop.integration.domain.webhook.WebhookEndpoint;
import com.company.alop.integration.infrastructure.client.ProviderSecretResolver;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WebhookSignatureAndCredentialPolicyTest {

    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-01T01:00:00Z");

    @Test
    void hmacPolicyVerifiesRawPayloadAndFailsClosed() {
        byte[] payload = "{\"event\":\"paid\",\"amount\":100}".getBytes(StandardCharsets.UTF_8);
        String secret = "test-webhook-secret-value";
        String hexSig = WebhookSignaturePolicy.signHex(payload, secret);

        // Valid raw hex and prefixed sha256=
        WebhookSignaturePolicy.verifyOrThrow(payload, secret, hexSig);
        WebhookSignaturePolicy.verifyOrThrow(payload, secret, "sha256=" + hexSig);
        assertTrue(WebhookSignaturePolicy.isValid(payload, secret, hexSig));

        // Fail-closed 503 when secret missing or blank
        BusinessException missingSecret = assertThrows(BusinessException.class,
                () -> WebhookSignaturePolicy.verifyOrThrow(payload, null, hexSig));
        assertEquals(503, missingSecret.error().httpStatus());
        assertEquals(IntegrationErrorCodes.WEBHOOK_VERIFIER_NOT_CONFIGURED.code(), missingSecret.error().code());
        assertFalse(WebhookSignaturePolicy.isValid(payload, "   ", hexSig));

        // Fail-closed 403 when signature missing, blank, tampered, or payload mutated
        BusinessException missingSig = assertThrows(BusinessException.class,
                () -> WebhookSignaturePolicy.verifyOrThrow(payload, secret, ""));
        assertEquals(403, missingSig.error().httpStatus());

        BusinessException badSig = assertThrows(BusinessException.class,
                () -> WebhookSignaturePolicy.verifyOrThrow(payload, secret, "sha256=deadbeef"));
        assertEquals(403, badSig.error().httpStatus());

        byte[] tampered = "{\"event\":\"paid\",\"amount\":999}".getBytes(StandardCharsets.UTF_8);
        assertFalse(WebhookSignaturePolicy.isValid(tampered, secret, hexSig));
    }

    @Test
    void domainServiceEnforcesEndpointEnabledTenantAndSecretResolverFailClosed() {
        IntegrationDomainService domainService = new IntegrationDomainService();
        ProviderSecretResolver resolver = new ProviderSecretResolver(Map.of("TEST_HOOK_SECRET", "s3cr3t")::get);
        WebhookEndpoint endpoint = new WebhookEndpoint(
                1L, 10L, "ALIPAY", "/api/public/v1/webhooks/alipay", "env://TEST_HOOK_SECRET", true, 0, T0);
        byte[] raw = "{\"id\":\"evt-1\"}".getBytes(StandardCharsets.UTF_8);
        String validSig = "sha256=" + WebhookSignaturePolicy.signHex(raw, "s3cr3t");

        domainService.verifyWebhookRequest(10L, endpoint, raw, validSig, resolver);

        // Unconfigured vault reference fails closed with 503
        WebhookEndpoint unconfigured = new WebhookEndpoint(
                2L, 10L, "SMS", "/api/public/v1/webhooks/sms", "vault://missing/key", true, 0, T0);
        assertNull(resolver.apply(unconfigured.signingSecretReference()));
        assertEquals(503, assertThrows(BusinessException.class,
                () -> domainService.verifyWebhookRequest(10L, unconfigured, raw, validSig, resolver)).error().httpStatus());

        // Cross-tenant denied
        assertEquals(IntegrationErrorCodes.TENANT_SCOPE_MISMATCH.code(),
                assertThrows(BusinessException.class,
                        () -> domainService.verifyWebhookRequest(20L, endpoint, raw, validSig, resolver)).error().code());

        // Disabled endpoint denied
        endpoint.disable(T1);
        assertEquals(IntegrationErrorCodes.WEBHOOK_DISABLED.code(),
                assertThrows(BusinessException.class,
                        () -> domainService.verifyWebhookRequest(10L, endpoint, raw, validSig, resolver)).error().code());
    }

    @Test
    void credentialMetadataRejectsPlaintextAndSupportsRotationExpiryAndRevocation() {
        // Allowed reference schemes
        assertTrue(CredentialReferencePolicy.isValid("vault://secret/alop/pay"));
        assertTrue(CredentialReferencePolicy.isValid("kms://key/123"));
        assertTrue(CredentialReferencePolicy.isValid("env://ALOP_PAYMENT_KEY"));
        assertTrue(CredentialReferencePolicy.isValid("k8s-secret://alop/payment-secret"));
        assertTrue(CredentialReferencePolicy.isValid("sm://prod/esign"));

        // Plaintext / malformed references rejected
        assertFalse(CredentialReferencePolicy.isValid("sk_live_plaintext_secret_12345"));
        assertFalse(CredentialReferencePolicy.isValid("-----BEGIN PRIVATE KEY-----\nabc"));
        assertFalse(CredentialReferencePolicy.isValid("vault://"));
        assertFalse(CredentialReferencePolicy.isValid(""));
        assertFalse(CredentialReferencePolicy.isValid(null));

        CredentialMetadata meta = CredentialMetadata.register(
                100L, 10L, "ALIPAY", "primary", "vault://secret/pay/v1", T0.plusSeconds(3600), T0);
        assertEquals(1, meta.keyVersion());
        assertTrue(meta.isUsable(T0));

        // Rotate: ACTIVE -> ROTATING -> ACTIVE (v2)
        meta.beginRotation(T0.plusSeconds(60));
        assertEquals(CredentialStatus.ROTATING, meta.status());
        meta.completeRotation("vault://secret/pay/v2", T0.plusSeconds(7200), T1);
        assertEquals(CredentialStatus.ACTIVE, meta.status());
        assertEquals(2, meta.keyVersion());
        assertEquals("vault://secret/pay/v2", meta.secretReference());

        // Reject plaintext during rotation
        assertThrows(BusinessException.class,
                () -> meta.completeRotation("raw-plaintext-secret", T1.plusSeconds(3600), T1));

        // Expiry check
        assertTrue(meta.isExpired(T0.plusSeconds(7200)));
        meta.markExpired(T0.plusSeconds(7200));
        assertEquals(CredentialStatus.EXPIRED, meta.status());
        assertFalse(meta.isUsable(T0.plusSeconds(7200)));

        // Revoke is terminal
        meta.revoke("key compromised", T0.plusSeconds(7300));
        assertEquals(CredentialStatus.REVOKED, meta.status());
        assertEquals("key compromised", meta.revokeReason());
        assertThrows(BusinessException.class, () -> meta.markExpired(T0.plusSeconds(7400)));
        assertThrows(BusinessException.class, () -> meta.revoke("again", T0.plusSeconds(7400)));
    }
}
