package com.company.alop.infra.domain.secretref;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.infra.api.enums.ConfigValueType;
import com.company.alop.infra.api.enums.JobStatus;
import com.company.alop.infra.api.enums.SecretRefStatus;
import com.company.alop.infra.domain.config.ConfigRecord;
import com.company.alop.infra.domain.jobmeta.JobMeta;
import com.company.alop.infra.domain.model.InfraErrors;
import com.company.alop.infra.infrastructure.integration.VaultSecretReferenceValidator;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class SecretRefAndConfigDomainTest {

    private static final Instant T0 = Instant.parse("2026-06-01T02:00:00Z");

    @Test
    void secretRefRejectsPlaintextSecretsAndAllowsOpaqueUris() {
        VaultSecretReferenceValidator validator = new VaultSecretReferenceValidator();
        assertEquals("vault://kv/t10/alipay/v1", validator.validatePath("  vault://kv/t10/alipay/v1  "));
        assertEquals("kms://cn-shanghai/key-1", validator.validatePath("kms://cn-shanghai/key-1"));

        String[] badInputs = {
                "",
                "   ",
                "raw-secret-123",
                "vault://",
                "kms://",
                "vault://kv/secret with spaces",
                "vault://kv/sk_live_abc123",
                "kms://key/AKIA1234567890",
                "-----BEGIN PRIVATE KEY-----"
        };
        for (String bad : badInputs) {
            BusinessException ex = assertThrows(
                    BusinessException.class,
                    () -> SecretRef.register(1L, 10L, "alipay.key", "VAULT", bad, "****", T0),
                    "Should reject: " + bad);
            assertEquals(InfraErrors.SECRET_REF_PLAINTEXT_REJECTED.code(), ex.error().code());
        }

        SecretRef ref = SecretRef.register(1L, 10L, "alipay.key", "VAULT", "vault://kv/t10/alipay/v1", "ali***1", T0);
        ref.rotate("vault://kv/t10/alipay/v2", 0, T0.plusSeconds(10));
        assertEquals(2, ref.keyVersion());
        assertEquals(1, ref.version());
        assertThrows(BusinessException.class, () -> ref.rotate("vault://kv/t10/alipay/v3", 0, T0.plusSeconds(20)));
        assertThrows(BusinessException.class, () -> ref.rotate("plaintext", 1, T0.plusSeconds(20)));

        ref.revoke(1, T0.plusSeconds(30));
        assertEquals(SecretRefStatus.REVOKED, ref.status());
        assertThrows(BusinessException.class, () -> ref.rotate("vault://kv/t10/alipay/v3", 2, T0.plusSeconds(40)));
    }

    @Test
    void configRecordValidatesTypesAndOptimisticVersion() {
        ConfigRecord cfg = ConfigRecord.create(1L, 10L, "billing.grace_days", "7", ConfigValueType.INT, T0);
        assertEquals(0, cfg.version());
        assertThrows(BusinessException.class, () -> cfg.update("not-an-int", ConfigValueType.INT, 0, T0));
        assertThrows(BusinessException.class, () -> cfg.update("14", ConfigValueType.INT, 99, T0));

        cfg.update("14", ConfigValueType.INT, 0, T0.plusSeconds(5));
        assertEquals("14", cfg.configValue());
        assertEquals(1, cfg.version());

        cfg.update("{\"enabled\":true}", ConfigValueType.JSON, 1, T0.plusSeconds(10));
        assertEquals(ConfigValueType.JSON, cfg.valueType());
        assertEquals(2, cfg.version());

        assertThrows(BusinessException.class,
                () -> ConfigRecord.create(2L, 10L, "flag", "maybe", ConfigValueType.BOOLEAN, T0));
        assertThrows(BusinessException.class,
                () -> ConfigRecord.create(3L, 10L, "rate", "abc", ConfigValueType.DECIMAL, T0));
    }

    @Test
    void jobMetaValidatesCronAndLifecycle() {
        assertThrows(BusinessException.class,
                () -> JobMeta.register(1L, 10L, "reconcile", "invalid cron", "alop-finance", T0, T0));

        JobMeta job = JobMeta.register(1L, 10L, "reconcile", "0 0/5 * * * ?", "alop-finance", T0.plusSeconds(300), T0);
        assertEquals(JobStatus.IDLE, job.status());
        assertThrows(BusinessException.class, () -> job.markCompleted(true, T0.plusSeconds(600), T0));

        job.markStarted(T0.plusSeconds(1));
        assertEquals(JobStatus.RUNNING, job.status());
        assertThrows(BusinessException.class, () -> job.disable(T0.plusSeconds(2)));

        job.markCompleted(true, T0.plusSeconds(301), T0.plusSeconds(10));
        assertEquals(JobStatus.SUCCEEDED, job.status());
        assertEquals("SUCCEEDED", job.lastRunStatus());

        job.disable(T0.plusSeconds(20));
        assertEquals(JobStatus.DISABLED, job.status());
        assertThrows(BusinessException.class, () -> job.markStarted(T0.plusSeconds(25)));

        job.enable(T0.plusSeconds(320), T0.plusSeconds(30));
        assertEquals(JobStatus.IDLE, job.status());
    }
}
