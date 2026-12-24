package com.company.alop.integration.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.api.enums.IntegrationHealthStatus;
import com.company.alop.integration.api.enums.IntegrationTaskStatus;
import com.company.alop.integration.api.enums.ProviderType;
import com.company.alop.integration.application.assembler.IntegrationDtoAssembler;
import com.company.alop.integration.domain.credentialmetadata.CredentialMetadata;
import com.company.alop.integration.domain.integrationtask.IntegrationTask;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import com.company.alop.integration.domain.provider.ExternalProvider;
import com.company.alop.integration.domain.repository.IntegrationTaskRepository;
import com.company.alop.integration.domain.webhook.WebhookEndpoint;
import com.company.alop.integration.infrastructure.integration.ProviderHealthProbeAdapter;
import com.company.alop.integration.infrastructure.mq.IntegrationEventEnvelope;
import com.company.alop.integration.infrastructure.persistence.converter.IntegrationPersistenceConverter;
import com.company.alop.integration.infrastructure.persistence.repository.InMemoryCredentialMetadataRepository;
import com.company.alop.integration.infrastructure.persistence.repository.InMemoryExternalProviderRepository;
import com.company.alop.integration.infrastructure.persistence.repository.InMemoryWebhookEndpointRepository;
import com.company.alop.integration.interfaces.mq.IntegrationDeadLetterHandler;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class IntegrationPersistenceAndTenantIsolationTest {

    private static final Instant T0 = Instant.parse("2026-12-01T12:00:00Z");

    @Test
    void convertersRoundTripAllAggregatesInUtc() {
        ExternalProvider provider = ExternalProvider.registerDraft(
                1L, 10L, "SMS_CN", "SMS Gateway", ProviderType.SMS, "https://sms.example.com", 50L, T0);
        ExternalProvider roundTrippedProvider = IntegrationPersistenceConverter.toDomain(
                IntegrationPersistenceConverter.toEntity(provider));
        assertEquals(provider.providerCode(), roundTrippedProvider.providerCode());
        assertEquals(provider.updatedAt(), roundTrippedProvider.updatedAt());
        assertEquals("SMS_CN", IntegrationDtoAssembler.toDto(roundTrippedProvider).providerCode());

        CredentialMetadata cred = CredentialMetadata.register(
                50L, 10L, "SMS_CN", "sms-key", "kms://keys/sms-1", T0.plusSeconds(3600), T0);
        CredentialMetadata roundTrippedCred = IntegrationPersistenceConverter.toDomain(
                IntegrationPersistenceConverter.toEntity(cred));
        assertEquals(cred.secretReference(), roundTrippedCred.secretReference());
        assertEquals(cred.expiresAt(), roundTrippedCred.expiresAt());

        WebhookEndpoint hook = new WebhookEndpoint(
                70L, 10L, "SMS_CN", "/api/public/v1/webhooks/sms", "env://SMS_HOOK_SECRET", true, 0, T0);
        WebhookEndpoint roundTrippedHook = IntegrationPersistenceConverter.toDomain(
                IntegrationPersistenceConverter.toEntity(hook));
        assertEquals(hook.callbackPath(), roundTrippedHook.callbackPath());
        assertEquals(hook.signingSecretReference(), roundTrippedHook.signingSecretReference());

        IntegrationTask task = IntegrationTask.open(90L, 10L, "DLQ_RECOVERY", "SMS", 5L, "evt-90", T0);
        IntegrationTask roundTrippedTask = IntegrationPersistenceConverter.toDomain(
                IntegrationPersistenceConverter.toEntity(task));
        assertEquals(task.status(), roundTrippedTask.status());
        assertEquals(task.eventId(), roundTrippedTask.eventId());
    }

    @Test
    void repositoriesEnforceTenantIsolationAndOptimisticVersionCas() {
        InMemoryExternalProviderRepository providerRepo = new InMemoryExternalProviderRepository();
        ExternalProvider p1 = ExternalProvider.registerDraft(
                1L, 10L, "PAY_A", "Pay A", ProviderType.PAYMENT, "https://a.example.com", 10L, T0);
        providerRepo.save(p1);

        assertTrue(providerRepo.findByCode(10L, "PAY_A").isPresent());
        assertTrue(providerRepo.findByCode(20L, "PAY_A").isEmpty());
        assertTrue(providerRepo.findById(20L, 1L).isEmpty());

        p1.activate(T0.plusSeconds(5));
        // Wrong expectedVersion rejected
        assertEquals(IntegrationErrorCodes.OPTIMISTIC_VERSION_CONFLICT.code(),
                assertThrows(BusinessException.class, () -> providerRepo.updateWithVersion(p1, 99)).error().code());
        providerRepo.updateWithVersion(p1, 0);
        assertEquals(IntegrationHealthStatus.UP,
                new ProviderHealthProbeAdapter(Clock.fixed(T0, ZoneOffset.UTC)).probe(p1).status());

        InMemoryCredentialMetadataRepository credRepo = new InMemoryCredentialMetadataRepository();
        CredentialMetadata c1 = CredentialMetadata.register(
                10L, 10L, "PAY_A", "k1", "vault://pay/a/k1", T0.plusSeconds(3600), T0);
        credRepo.save(c1);
        assertEquals(1, credRepo.findByProviderCode(10L, "PAY_A").size());
        assertEquals(0, credRepo.findByProviderCode(20L, "PAY_A").size());

        InMemoryWebhookEndpointRepository hookRepo = new InMemoryWebhookEndpointRepository();
        WebhookEndpoint h1 = new WebhookEndpoint(
                100L, 10L, "PAY_A", "/api/public/v1/webhooks/pay-a", "env://PAY_A_SECRET", true, 0, T0);
        hookRepo.save(h1);
        assertTrue(hookRepo.findByPath(10L, "/api/public/v1/webhooks/pay-a").isPresent());
        assertTrue(hookRepo.findByPath(20L, "/api/public/v1/webhooks/pay-a").isEmpty());
    }

    @Test
    void deadLetterHandlerMaterializesVisibleOpenIntegrationTask() {
        List<IntegrationTask> saved = new ArrayList<>();
        IntegrationTaskRepository repo = new IntegrationTaskRepository() {
            @Override public Optional<IntegrationTask> findById(long tenantId, long id) { return Optional.empty(); }
            @Override public List<IntegrationTask> listByTenant(long tenantId, IntegrationTaskStatus s) { return saved; }
            @Override public void save(IntegrationTask task) { saved.add(task); }
        };
        IntegrationDeadLetterHandler handler = new IntegrationDeadLetterHandler(
                repo, new AtomicLong(500L)::incrementAndGet, Clock.fixed(T0, ZoneOffset.UTC));

        IntegrationTask task = handler.recordDeadLetter(
                new IntegrationEventEnvelope("evt-dlq-1", 10L, "PaymentSucceeded", "tr-1", "{}", T0),
                "max retries exceeded");
        assertEquals(IntegrationTaskStatus.OPEN, task.status());
        assertEquals("DLQ_RECOVERY", task.taskType());
        assertEquals("evt-dlq-1", task.eventId());
        assertEquals(1, saved.size());
    }
}
