package com.company.alop.asset.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class AssetGovernanceServiceTest {

  private static JdbcDataSource setupDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:asset_gov_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("""
          CREATE TABLE asset_certificate (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_id BIGINT NOT NULL,
            resource_unit_id BIGINT NULL, cert_type VARCHAR(32) NOT NULL, cert_no VARCHAR(128) NOT NULL,
            owner_unit_name VARCHAR(256) NULL, issuing_authority VARCHAR(128) NULL,
            cert_area DECIMAL(12,2) NULL, usage_type VARCHAR(64) NULL,
            issued_date DATE NULL, expire_date DATE NULL,
            encumbrance_status VARCHAR(32) NOT NULL DEFAULT 'CLEAR',
            status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE', file_id BIGINT NULL,
            remark VARCHAR(512) NULL, version INT NOT NULL DEFAULT 0,
            created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
          )
          """);
      st.execute("""
          CREATE TABLE asset_ownership_unit (
            id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, asset_id BIGINT NOT NULL,
            resource_unit_id BIGINT NULL, owner_ref_type VARCHAR(32) NOT NULL, owner_ref_id BIGINT NULL,
            owner_unit_name VARCHAR(256) NOT NULL, owner_credit_code VARCHAR(64) NULL,
            ownership_ratio DECIMAL(5,2) NOT NULL DEFAULT 100.00, is_primary TINYINT NOT NULL DEFAULT 1,
            effective_from DATE NOT NULL, effective_to DATE NULL,
            status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE', version INT NOT NULL DEFAULT 0,
            created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
          )
          """);
    }
    return ds;
  }

  @Test
  void managesCertificatesSealedGuardAndExpiryAlerts() throws Exception {
    JdbcDataSource ds = setupDb();
    Clock fixedClock = Clock.fixed(Instant.parse("2026-12-24T00:00:00Z"), ZoneOffset.UTC);
    AssetGovernanceService svc = new AssetGovernanceService(ds, new AtomicLong(1000L)::incrementAndGet, fixedClock);

    var cert = svc.addCertificate(100L, new AssetGovernanceService.CreateCertificateCmd(
        10L, null, "REAL_ESTATE", "沪(2026)静安不动产权第0001号",
        "上海云杉资产管理有限公司", "静安区自然资源局",
        new BigDecimal("1250.50"), "办公/公寓",
        LocalDate.of(2020, 1, 1), LocalDate.of(2027, 2, 1),
        "CLEAR", 9001L, "主楼不动产证"));
    long certId = ((Number) cert.get("id")).longValue();

    assertFalse(svc.hasSealedCertificate(100L, 10L, null));
    assertEquals(1, svc.listExpiringCertificates(100L, 90).size());
    assertEquals(0, svc.listCertificates(200L, 10L, null).size()); // tenant isolation

    // Seal certificate -> compliance guard blocks
    svc.updateCertificateEncumbrance(100L, certId, "SEALED", 0);
    assertTrue(svc.hasSealedCertificate(100L, 10L, 501L));
    BusinessException sealedEx = assertThrows(BusinessException.class,
        () -> svc.assertNotSealed(100L, 10L, 501L));
    assertEquals("ASSET_CERTIFICATE_SEALED", sealedEx.error().code());

    // Stale version conflict
    assertThrows(BusinessException.class,
        () -> svc.updateCertificateEncumbrance(100L, certId, "CLEAR", 0));

    // Archive with current version=1
    svc.archiveCertificate(100L, certId, 1);
    assertEquals(0, svc.listCertificates(100L, 10L, null).size());
  }

  @Test
  void managesOwnershipUnitsAndEnforcesRatioCap() throws Exception {
    JdbcDataSource ds = setupDb();
    Clock fixedClock = Clock.fixed(Instant.parse("2026-12-24T00:00:00Z"), ZoneOffset.UTC);
    AssetGovernanceService svc = new AssetGovernanceService(ds, new AtomicLong(2000L)::incrementAndGet, fixedClock);

    var u1 = svc.addOwnershipUnit(100L, new AssetGovernanceService.CreateOwnershipUnitCmd(
        10L, null, "ORG_UNIT", 1L, "上海云杉置业有限公司", "91310106MA1TEST001",
        new BigDecimal("60.00"), true, LocalDate.of(2025, 1, 1), null));
    long u1Id = ((Number) u1.get("id")).longValue();

    // Exceeds 100% -> 409 OWNERSHIP_RATIO_EXCEEDED
    BusinessException capEx = assertThrows(BusinessException.class,
        () -> svc.addOwnershipUnit(100L, new AssetGovernanceService.CreateOwnershipUnitCmd(
            10L, null, "PROPERTY_OWNER", 2L, "联合投资公司", null,
            new BigDecimal("50.00"), false, LocalDate.of(2025, 1, 1), null)));
    assertEquals("OWNERSHIP_RATIO_EXCEEDED", capEx.error().code());

    // Exact remaining 40% succeeds
    svc.addOwnershipUnit(100L, new AssetGovernanceService.CreateOwnershipUnitCmd(
        10L, null, "PROPERTY_OWNER", 2L, "联合投资公司", null,
        new BigDecimal("40.00"), false, LocalDate.of(2025, 1, 1), null));
    assertEquals(2, svc.listOwnershipUnits(100L, 10L, null).size());

    // Deactivate primary unit
    svc.deactivateOwnershipUnit(100L, u1Id, 0);
    assertEquals(1, svc.listOwnershipUnits(100L, 10L, null).size());
  }
}
