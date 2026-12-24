package com.company.alop.tenant.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.tenant.domain.config.TenantConfigEntry;
import com.company.alop.tenant.domain.config.TenantConfigKey;
import com.company.alop.tenant.domain.model.SupportSession;
import com.company.alop.tenant.domain.model.TenantBranding;
import com.company.alop.tenant.domain.model.TenantId;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TenantModelAndConfigTest {

    @Test
    void tenantIdAndBrandingValidationAndUpdateIncrementVersion() {
        TenantId id = TenantId.of(42L);
        assertEquals("42", id.toString());
        assertThrows(IllegalArgumentException.class, () -> TenantId.of(0L));

        TenantBranding branding = new TenantBranding(id, "Acme Rent",
                "https://cdn.example.com/logo.png", "#1677FF", null, "help@acme.example", 0L);
        TenantBranding updated = branding.update("Acme Living",
                "https://cdn.example.com/logo-v2.png", "#0050B3", null, "support@acme.example");
        assertEquals(1L, updated.version());
        assertEquals("Acme Living", updated.displayName());
        assertThrows(IllegalArgumentException.class,
                () -> branding.update("Acme", null, "not-a-color", null, null));
    }

    @Test
    void configKeyAndEntryValidationAndVersionIncrement() {
        assertEquals(TenantConfigKey.RETENTION_DAYS,
                TenantConfigKey.requireValid(TenantConfigKey.RETENTION_DAYS));
        assertThrows(IllegalArgumentException.class, () -> TenantConfigKey.requireValid("INVALID KEY!"));

        Instant t1 = Instant.parse("2026-12-23T05:00:00Z");
        TenantConfigEntry entry = new TenantConfigEntry(TenantId.of(1L),
                TenantConfigKey.RETENTION_DAYS, "30", "compliance", false, 0L, t1);
        assertEquals("COMPLIANCE", entry.category());

        TenantConfigEntry updated = entry.withValue("60", false, t1.plusSeconds(60));
        assertEquals("60", updated.configValue());
        assertEquals(1L, updated.version());
    }

    @Test
    void supportSessionChecksTimeWindowAndRevocation() {
        Instant start = Instant.parse("2026-12-23T05:00:00Z");
        Instant end = start.plusSeconds(3600);
        SupportSession session = new SupportSession(1L, 99L, TenantId.of(5L),
                "Read-only audit", Set.of("tenant:read"), start, end,
                SupportSession.Status.ACTIVE, start);

        assertTrue(session.isActiveAt(start.plusSeconds(60)));
        assertTrue(session.grants("tenant:read", start.plusSeconds(60)));
        assertFalse(session.grants("tenant:delete", start.plusSeconds(60)));
        assertFalse(session.isActiveAt(end));

        session.revoke();
        assertEquals(SupportSession.Status.REVOKED, session.status());
        assertFalse(session.isActiveAt(start.plusSeconds(60)));
        assertThrows(IllegalStateException.class, session::revoke);
    }
}
