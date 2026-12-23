package com.company.alop.asset.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class UtilityParkingServiceTest {

  @Test
  void managesMetersBindingsReadingsVerifyCorrectAndParkingProfiles() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:util_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE utility_meter (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, meter_no VARCHAR(64) NOT NULL, utility_type VARCHAR(32) NOT NULL, unit_code VARCHAR(16) NOT NULL, meter_scope VARCHAR(32) NOT NULL, reading_mode VARCHAR(32) NOT NULL, multiplier DECIMAL(20,8) NOT NULL DEFAULT 1, serial_no VARCHAR(128) NULL, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE utility_meter_binding (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, meter_id BIGINT NOT NULL, asset_id BIGINT NULL, space_id BIGINT NULL, resource_unit_id BIGINT NULL, allocation_method VARCHAR(32) NOT NULL, allocation_ratio DECIMAL(20,8) NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE utility_meter_reading (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, meter_id BIGINT NOT NULL, reading_no VARCHAR(64) NOT NULL, period_start TIMESTAMP NOT NULL, period_end TIMESTAMP NOT NULL, previous_reading DECIMAL(20,6) NOT NULL, current_reading DECIMAL(20,6) NOT NULL, consumption DECIMAL(20,6) NOT NULL, source_type VARCHAR(32) NOT NULL, version_no INT NOT NULL DEFAULT 1, supersedes_reading_id BIGINT NULL, handover_order_id BIGINT NULL, evidence_file_id BIGINT NULL, status VARCHAR(32) NOT NULL, submitted_by BIGINT NULL, submitted_at TIMESTAMP NULL, verified_by BIGINT NULL, verified_at TIMESTAMP NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE parking_space_profile (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, parking_no VARCHAR(64) NOT NULL, zone VARCHAR(64) NULL, floor_no VARCHAR(32) NULL, parking_type VARCHAR(32) NOT NULL, indoor TINYINT NOT NULL DEFAULT 1, charging_supported TINYINT NOT NULL DEFAULT 0, charger_meter_id BIGINT NULL, vehicle_size_limit VARCHAR(32) NULL, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, version INT NOT NULL DEFAULT 0)");
    }

    UtilityParkingService svc = new UtilityParkingService(ds, new AtomicLong(100L)::incrementAndGet, Clock.systemUTC());
    UtilityParkingService.MeterView meter = svc.registerMeter(
        10L, "ELEC-101", "ELECTRICITY", "KWH", "RESOURCE", "MANUAL", new BigDecimal("1.50"), "SN-01");
    assertEquals("ACTIVE", svc.bindMeter(10L, meter.id(), 1L, null, 201L, "DIRECT", BigDecimal.ONE,
        Instant.parse("2026-12-01T00:00:00Z"), null).status());

    UtilityParkingService.MeterReadingView r1 = svc.submitReading(
        10L, meter.id(), Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-31T00:00:00Z"),
        new BigDecimal("100.0"), new BigDecimal("250.0"), "MANUAL", null, null, 1L);
    assertEquals(0, new BigDecimal("225.0").compareTo(r1.consumption()));
    assertEquals("VERIFIED", svc.verifyReading(10L, r1.id(), 2L).status());

    UtilityParkingService.MeterReadingView r2 = svc.correctReading(
        10L, r1.id(), new BigDecimal("100.0"), new BigDecimal("240.0"), null, 2L);
    assertEquals(2, r2.versionNo());
    assertEquals(0, new BigDecimal("210.0").compareTo(r2.consumption()));

    assertEquals(0, svc.upsertParkingProfile(10L, 201L, "B2-001", "B2", "-2", "EV_CHARGING", true, true, meter.id(), "SUV").version());
    assertEquals(1, svc.upsertParkingProfile(10L, 201L, "B2-001", "B2", "-2", "STANDARD", true, false, null, "SUV").version());
  }
}
