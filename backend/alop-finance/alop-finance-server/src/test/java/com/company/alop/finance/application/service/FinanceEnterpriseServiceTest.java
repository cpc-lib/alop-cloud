package com.company.alop.finance.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class FinanceEnterpriseServiceTest {

  @Test
  void managesSecurityDepositsAndUnidentifiedCollectionsWithOptimisticCas() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:finent_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE security_deposit_account (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, required_amount DECIMAL(18,2) NOT NULL, received_amount DECIMAL(18,2) NOT NULL DEFAULT 0, deducted_amount DECIMAL(18,2) NOT NULL DEFAULT 0, refunded_amount DECIMAL(18,2) NOT NULL DEFAULT 0, reserved_refund_amount DECIMAL(18,2) NOT NULL DEFAULT 0, available_balance DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE security_deposit_transaction (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, deposit_account_id BIGINT NOT NULL, transaction_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NULL, amount DECIMAL(18,2) NOT NULL, currency CHAR(3) NOT NULL, occurred_at TIMESTAMP NOT NULL, reason VARCHAR(512) NULL, idempotency_key VARCHAR(128) NULL, created_by BIGINT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE unidentified_collection (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, payer_name_raw VARCHAR(256) NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, received_at TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, claimed_customer_id BIGINT NULL, claimed_agreement_id BIGINT NULL, resulting_collection_id BIGINT NULL, claimed_by BIGINT NULL, claimed_at TIMESTAMP NULL, claim_reason VARCHAR(512) NULL, version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE collection_record (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, collection_no VARCHAR(64) NOT NULL, customer_id BIGINT NOT NULL, collection_type VARCHAR(32) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NOT NULL, currency CHAR(3) NOT NULL, amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, unallocated_amount DECIMAL(18,2) NOT NULL, collection_date TIMESTAMP NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0)");
      st.execute("CREATE TABLE receivable (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, outstanding_amount DECIMAL(18,2) NOT NULL, allocated_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, version INT NOT NULL DEFAULT 0, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE audit_log (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, operator_id BIGINT NULL, support_session_id BIGINT NULL, business_type VARCHAR(32) NOT NULL, business_id BIGINT NOT NULL, action VARCHAR(128) NOT NULL, before_snapshot JSON NULL, after_snapshot JSON NULL, reason VARCHAR(1024) NULL, ip VARCHAR(64) NULL, device VARCHAR(256) NULL, trace_id VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("INSERT INTO security_deposit_account VALUES (1, 10, 200, 300, 'CNY', 10000.00, 10000.00, 0.00, 0.00, 0.00, 10000.00, 'PAID', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO unidentified_collection VALUES (2, 10, 'BANK', 901, 'Acme', 'CNY', 3000.00, CURRENT_TIMESTAMP, 'OPEN', NULL, NULL, NULL, NULL, NULL, NULL, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
      st.execute("INSERT INTO unidentified_collection VALUES (3, 10, 'BANK', 902, 'Acme', 'CNY', 1000.00, CURRENT_TIMESTAMP, 'OPEN', NULL, NULL, NULL, NULL, NULL, NULL, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }

    AtomicLong ids = new AtomicLong(100L);
    FinanceEnterpriseService service = new FinanceEnterpriseService(
        ds, ids::incrementAndGet, Clock.systemUTC(), null, null, new JdbcAuditLogWriter(ids::incrementAndGet));
    FinanceEnterpriseService.SecurityDepositAccountView afterDeduct =
        service.deductSecurityDeposit(10L, 1L, 801L, new BigDecimal("2000.00"), "damage", 0, 1L);
    assertEquals(new BigDecimal("8000.00"), afterDeduct.availableBalance());
    assertEquals("PARTIALLY_DEDUCTED", afterDeduct.status());

    FinanceEnterpriseService.SecurityDepositAccountView settled =
        service.settleSecurityDeposit(10L, 200L, 1,
            List.of(new FinanceEnterpriseService.DepositDeductionItemCmd(802L, new BigDecimal("1000.00"))),
            true, "lease end", 1L);
    assertEquals("REFUNDED", settled.status());
    assertEquals(new BigDecimal("0.00"), settled.availableBalance());

    assertEquals(2, service.listUnidentifiedCollections(10L, "OPEN", 1, 20).size());
    FinanceEnterpriseService.UnidentifiedCollectionView claimed =
        service.claimUnidentifiedCollection(10L, 2L, 300L, 200L, "matched bank slip", 0, 1L);
    assertEquals("CLAIMED", claimed.status());
    assertNotNull(claimed.resultingCollectionId());
    FinanceEnterpriseService.UnidentifiedCollectionView duplicateClaim =
        service.claimUnidentifiedCollection(10L, 2L, 300L, 200L, "matched bank slip", 1, 1L);
    assertEquals(claimed.resultingCollectionId(), duplicateClaim.resultingCollectionId());
    assertThrows(BusinessException.class, () -> service.refundUnidentifiedCollection(
        10L, 2L, new BigDecimal("3000.00"), "return to sender", 1));
    assertEquals("REFUNDED", service.refundUnidentifiedCollection(
        10L, 3L, new BigDecimal("1000.00"), "return to sender", 0).status());
    try (Connection conn = ds.getConnection();
         Statement st = conn.createStatement();
         java.sql.ResultSet rs = st.executeQuery(
             "SELECT COUNT(1) FROM audit_log WHERE tenant_id = 10 AND business_type = 'SECURITY_DEPOSIT' AND action = 'DEPOSIT_DEDUCTED'")) {
      rs.next();
      assertEquals(1, rs.getInt(1));
    }
  }
}
