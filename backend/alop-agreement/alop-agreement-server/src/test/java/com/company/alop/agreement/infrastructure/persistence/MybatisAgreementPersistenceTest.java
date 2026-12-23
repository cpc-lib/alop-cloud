package com.company.alop.agreement.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.agreement.api.enums.AgreementChangeType;
import com.company.alop.agreement.api.enums.AgreementStatus;
import com.company.alop.agreement.api.enums.AgreementType;
import com.company.alop.agreement.api.enums.PartyRole;
import com.company.alop.agreement.api.enums.PartyType;
import com.company.alop.agreement.api.enums.ResourceTransferStatus;
import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.change.AgreementChange;
import com.company.alop.agreement.domain.handover.HandoverItem;
import com.company.alop.agreement.domain.handover.HandoverOrder;
import com.company.alop.agreement.domain.item.AgreementItem;
import com.company.alop.agreement.domain.party.AgreementParty;
import com.company.alop.agreement.domain.renewal.RenewalPriority;
import com.company.alop.agreement.domain.resourcetransfer.ResourceTransfer;
import com.company.alop.agreement.domain.saga.AgreementSignSaga;
import com.company.alop.agreement.domain.saga.ResourceTransferSaga;
import com.company.alop.agreement.domain.signature.SignatureProcess;
import com.company.alop.agreement.domain.snapshot.AgreementSnapshot;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementChangeRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementItemRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementPartyRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementSessionSupport;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementSignSagaRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisAgreementSnapshotRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisHandoverRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisRenewalPriorityRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisResourceTransferRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisResourceTransferSagaRepository;
import com.company.alop.agreement.infrastructure.persistence.repository.MybatisSignatureProcessRepository;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MybatisAgreementPersistenceTest {

  private static final Instant NOW = Instant.parse("2025-12-01T00:00:00Z");
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("2027-01-01T00:00:00Z");

  private JdbcDataSource ds;
  private MybatisAgreementSessionSupport support;

  @BeforeEach
  void setUp() throws Exception {
    ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:agdom_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
      st.execute("CREATE TABLE agreement (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_no VARCHAR(64) NOT NULL, agreement_type VARCHAR(32) NOT NULL, customer_id BIGINT NOT NULL, source_quotation_version_id BIGINT NOT NULL, source_reservation_id BIGINT NOT NULL, previous_agreement_id BIGINT NULL, sign_time TIMESTAMP NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, currency VARCHAR(8) NOT NULL, total_amount DECIMAL(18,2) NOT NULL, deposit_amount DECIMAL(18,2) NOT NULL, status VARCHAR(32) NOT NULL, expiry_stage VARCHAR(16) NOT NULL, workflow_instance_id VARCHAR(128) NULL, version INT NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE agreement_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, offering_id BIGINT NOT NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, unit_price DECIMAL(20,8) NOT NULL, quantity DECIMAL(20,6) NOT NULL, discount_amount DECIMAL(18,2) NOT NULL, amount DECIMAL(18,2) NOT NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, status VARCHAR(32) NOT NULL, chargeable_area_snapshot DECIMAL(12,2) NULL, property_fee_rate VARCHAR(64) NULL, property_fee_period VARCHAR(32) NULL, utility_meter_refs VARCHAR(1024) NULL, utility_tariff_policy_id VARCHAR(128) NULL, parking_profile_snapshot VARCHAR(2048) NULL)");
      st.execute("CREATE TABLE agreement_party (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, party_role VARCHAR(32) NOT NULL, party_type VARCHAR(32) NOT NULL, customer_id BIGINT NULL, organization_id BIGINT NULL, external_party_ref VARCHAR(128) NULL, legal_name_snapshot VARCHAR(256) NOT NULL, unified_credit_code_snapshot VARCHAR(64) NULL, id_number_masked_snapshot VARCHAR(64) NULL, contact_name_snapshot VARCHAR(128) NULL, phone_masked_snapshot VARCHAR(64) NULL, email_masked_snapshot VARCHAR(128) NULL, address_snapshot VARCHAR(512) NULL, bank_name_snapshot VARCHAR(128) NULL, bank_account_masked_snapshot VARCHAR(64) NULL, tax_no_snapshot VARCHAR(64) NULL, effective_from TIMESTAMP NOT NULL, effective_to TIMESTAMP NULL, status VARCHAR(16) NOT NULL, source_type VARCHAR(32) NOT NULL, source_id BIGINT NULL, version INT NOT NULL, created_by BIGINT NULL, created_at TIMESTAMP NOT NULL, updated_by BIGINT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE agreement_change (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, change_no VARCHAR(64) NOT NULL, change_type VARCHAR(32) NOT NULL, effective_date TIMESTAMP NOT NULL, reason VARCHAR(1024) NULL, before_snapshot VARCHAR(4000) NOT NULL, after_snapshot VARCHAR(4000) NOT NULL, workflow_instance_id VARCHAR(128) NULL, status VARCHAR(32) NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE agreement_snapshot (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, snapshot_version INT NOT NULL, snapshot_type VARCHAR(32) NOT NULL, payload VARCHAR(8000) NOT NULL, created_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE signature_process (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, provider VARCHAR(32) NOT NULL, provider_process_no VARCHAR(128) NULL, status VARCHAR(32) NOT NULL, signed_file_id BIGINT NULL, file_sha256 VARCHAR(128) NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE handover_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, handover_no VARCHAR(64) NOT NULL, agreement_id BIGINT NOT NULL, handover_type VARCHAR(16) NOT NULL, planned_at TIMESTAMP NULL, completed_at TIMESTAMP NULL, status VARCHAR(32) NOT NULL, signed_file_id BIGINT NULL)");
      st.execute("CREATE TABLE handover_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, handover_order_id BIGINT NOT NULL, item_type VARCHAR(32) NOT NULL, item_name VARCHAR(128) NOT NULL, before_value VARCHAR(512) NULL, after_value VARCHAR(512) NULL, amount DECIMAL(18,2) NULL, evidence_file_id BIGINT NULL)");
      st.execute("CREATE TABLE renewal_priority (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, priority_start TIMESTAMP NOT NULL, priority_end TIMESTAMP NOT NULL, priority_mode VARCHAR(16) NOT NULL, status VARCHAR(32) NOT NULL, decision_at TIMESTAMP NULL, decision_by BIGINT NULL, decision_reason VARCHAR(512) NULL)");
      st.execute("CREATE TABLE resource_transfer (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, transfer_no VARCHAR(64) NOT NULL, agreement_id BIGINT NOT NULL, customer_id BIGINT NOT NULL, from_resource_unit_id BIGINT NOT NULL, to_resource_unit_id BIGINT NOT NULL, requested_effective_at TIMESTAMP NOT NULL, actual_effective_at TIMESTAMP NULL, reason_type VARCHAR(32) NOT NULL, reason VARCHAR(512) NULL, price_difference DECIMAL(18,2) NOT NULL, deposit_difference DECIMAL(18,2) NOT NULL, billing_impact_status VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, workflow_instance_id VARCHAR(128) NULL, version INT NOT NULL, created_by BIGINT NULL, created_at TIMESTAMP NOT NULL, updated_by BIGINT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE agreement_sign_process (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, reservation_id BIGINT NOT NULL, process_status VARCHAR(32) NOT NULL, asset_commit_status VARCHAR(32) NOT NULL, agreement_commit_status VARCHAR(32) NOT NULL, retry_count INT NOT NULL, last_error VARCHAR(1024) NULL, request_id VARCHAR(128) NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE agreement_resource_transfer_saga (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, transfer_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, from_resource_unit_id BIGINT NOT NULL, to_resource_unit_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL, source_released BOOLEAN NOT NULL, last_error VARCHAR(512) NULL, updated_at TIMESTAMP NOT NULL)");
    }
    support = new MybatisAgreementSessionSupport(ds);
  }

  @Test
  void agreementRepositoryRoundTripAndOptimisticCas() {
    MybatisAgreementRepository repo = new MybatisAgreementRepository(support);
    Agreement a = Agreement.createDraft(
        1L, 100L, "AGR-001", AgreementType.LEASE, 200L, 1L, 2L, null, START, END, "CNY",
        new BigDecimal("12000"), new BigDecimal("2000"), NOW);
    repo.create(a);
    Agreement loaded = repo.findById(100L, 1L).orElseThrow();
    assertEquals("AGR-001", loaded.agreementNo());
    assertEquals(AgreementStatus.DRAFT, loaded.status());
    assertEquals(0, loaded.version());
    assertTrue(repo.findById(999L, 1L).isEmpty());

    loaded.submit(NOW.plusSeconds(1));
    assertTrue(repo.save(loaded, 0));
    assertFalse(repo.save(loaded, 0));
    Agreement updated = repo.findById(100L, 1L).orElseThrow();
    assertEquals(AgreementStatus.PENDING_APPROVAL, updated.status());
    assertEquals(1, updated.version());
    assertEquals(1, repo.listByCustomer(100L, 200L).size());
    assertEquals(1, repo.findByAgreementNo(100L, "AGR-001").stream().count());
  }

  @Test
  void itemPartyChangeSnapshotSignatureRepositoriesRoundTrip() {
    MybatisAgreementItemRepository items = new MybatisAgreementItemRepository(support);
    AgreementItem item = AgreementItem.create(
        1L, 100L, 10L, 300L, 400L, START, END, new BigDecimal("1000"), BigDecimal.ONE,
        BigDecimal.ZERO, NOW, new BigDecimal("88.5"), "3.2", "MONTH", "electric:M-1", "T-1",
        "{\"plate\":\"A12345\"}");
    items.create(item);
    assertEquals("T-1", items.findById(100L, 1L).orElseThrow().utilityTariffPolicyId());
    assertEquals(1, items.listByAgreement(100L, 10L).size());

    MybatisAgreementPartyRepository parties = new MybatisAgreementPartyRepository(support);
    AgreementParty party = AgreementParty.create(
        1L, 100L, 10L, PartyRole.LESSEE, PartyType.PERSON, 200L, null, null, "张三",
        null, "****1234", "张三", "138****8000", "zh***@example.com", "地址", "银行",
        "****7890", null, NOW, null, "CUSTOMER", 200L);
    parties.create(party);
    assertEquals(1, parties.listByAgreement(100L, 10L, false).size());
    AgreementParty loaded = parties.findById(100L, 1L).orElseThrow();
    loaded.remove(NOW.plusSeconds(5));
    assertTrue(parties.update(loaded, 0));
    assertFalse(parties.update(loaded, 0));
    assertTrue(parties.listByAgreement(100L, 10L, false).isEmpty());
    assertEquals(1, parties.listByAgreement(100L, 10L, true).size());

    MybatisAgreementChangeRepository changes = new MybatisAgreementChangeRepository(support);
    AgreementChange change = AgreementChange.createDraft(
        1L, 100L, 10L, "CHG-1", AgreementChangeType.PARTY_CHANGE, NOW, "reason",
        "{\"a\":1}", "{\"a\":2}", "wf-1", NOW);
    changes.create(change);
    change.submit();
    changes.save(change);
    assertEquals("SUBMITTED", changes.findById(100L, 1L).orElseThrow().status().name());
    assertEquals(1, changes.listByAgreement(100L, 10L).size());

    MybatisAgreementSnapshotRepository snapshots = new MybatisAgreementSnapshotRepository(support);
    snapshots.create(AgreementSnapshot.create(1L, 100L, 10L, 1, "SIGNED", "{\"a\":1}", NOW));
    snapshots.create(AgreementSnapshot.create(2L, 100L, 10L, 2, "SIGNED", "{\"a\":2}", NOW.plusSeconds(1)));
    assertEquals(2, snapshots.findLatest(100L, 10L, "SIGNED").orElseThrow().snapshotVersion());
    assertEquals(2, snapshots.listByAgreement(100L, 10L).size());

    MybatisSignatureProcessRepository signatures = new MybatisSignatureProcessRepository(support);
    SignatureProcess process = SignatureProcess.create(1L, 100L, 10L, "esign", "ELECTRONIC", NOW);
    signatures.create(process);
    process.start("P-1", NOW);
    process.markSigned(77L, "a".repeat(64), NOW.plusSeconds(2));
    signatures.save(process);
    SignatureProcess loadedProcess = signatures.findByAgreementId(100L, 10L).orElseThrow();
    assertEquals(SignatureProcess.Status.SIGNED, loadedProcess.status());
    assertEquals(77L, loadedProcess.signedFileId());
  }

  @Test
  void handoverRenewalTransferAndSagaRepositoriesRoundTrip() {
    MybatisHandoverRepository handovers = new MybatisHandoverRepository(support);
    HandoverOrder order = HandoverOrder.create(1L, 100L, "HO-1", 10L, "MOVE_IN", START);
    handovers.create(order);
    HandoverItem item = new HandoverItem(
        2L, 100L, 1L, "METER_ELECTRIC", "电表读数", "100", "120",
        new BigDecimal("20.00"), 5L);
    handovers.addItem(item);
    order.addItem(item);
    order.start(NOW);
    order.complete(77L, NOW.plusSeconds(10));
    handovers.save(order);
    HandoverOrder loadedOrder = handovers.findById(100L, 1L).orElseThrow();
    assertEquals(HandoverOrder.Status.COMPLETED, loadedOrder.status());
    assertEquals(1, loadedOrder.items().size());
    assertEquals(1, handovers.listByAgreement(100L, 10L).size());

    MybatisRenewalPriorityRepository renewals = new MybatisRenewalPriorityRepository(support);
    RenewalPriority priority = RenewalPriority.create(
        1L, 100L, 10L, 200L, 300L, NOW, END, "VIP");
    renewals.create(priority);
    priority.decide(true, 9L, "ok", NOW.plusSeconds(1));
    renewals.save(priority);
    assertEquals(RenewalPriority.Status.DECIDED, renewals.findById(100L, 1L).orElseThrow().status());
    assertEquals(1, renewals.listByAgreement(100L, 10L).size());

    MybatisResourceTransferRepository transfers = new MybatisResourceTransferRepository(support);
    ResourceTransfer transfer = ResourceTransfer.createDraft(
        1L, 100L, "RT-1", 10L, 200L, 300L, 301L, START, "UPGRADE", "upgrade", NOW);
    transfers.create(transfer);
    transfer.quote(new BigDecimal("100.005"), BigDecimal.ZERO, NOW);
    assertTrue(transfers.save(transfer, 0));
    assertFalse(transfers.save(transfer, 0));
    ResourceTransfer loadedTransfer = transfers.findById(100L, 1L).orElseThrow();
    assertEquals(ResourceTransferStatus.QUOTED, loadedTransfer.status());
    assertEquals(new BigDecimal("100.01"), loadedTransfer.priceDifference());
    assertEquals(1, transfers.listByAgreement(100L, 10L).size());

    MybatisAgreementSignSagaRepository signSagas = new MybatisAgreementSignSagaRepository(support);
    AgreementSignSaga signSaga = AgreementSignSaga.start(1L, 100L, 10L, 20L, "req-1", NOW);
    signSagas.create(signSaga);
    signSaga.requestAssetCommit(NOW);
    signSagas.save(signSaga);
    assertEquals(AgreementSignSaga.Status.ASSET_COMMIT_REQUESTED,
        signSagas.findByRequestId(100L, "req-1").orElseThrow().status());
    assertEquals(1, signSagas.findByAgreementId(100L, 10L).stream().count());

    MybatisResourceTransferSagaRepository transferSagas = new MybatisResourceTransferSagaRepository(support);
    ResourceTransferSaga transferSaga = ResourceTransferSaga.start(1L, 100L, 1L, 10L, 300L, 301L, NOW);
    transferSagas.create(transferSaga);
    transferSaga.startTargetCommit(NOW);
    transferSaga.markTargetCommitted(NOW);
    transferSaga.moveOutSource(false, NOW);
    transferSagas.save(transferSaga);
    ResourceTransferSaga loadedSaga = transferSagas.findByTransferId(100L, 1L).orElseThrow();
    assertEquals(ResourceTransferSaga.Status.SOURCE_MOVED_OUT, loadedSaga.status());
    assertTrue(loadedSaga.sourceReleased());
  }

  @Test
  void transactionRollsBackAllRepositoryWrites() {
    MybatisAgreementRepository repo = new MybatisAgreementRepository(support);
    Agreement a = Agreement.createDraft(
        2L, 100L, "AGR-ROLLBACK", AgreementType.LEASE, 200L, 1L, 2L, null, START, END, "CNY",
        new BigDecimal("100"), BigDecimal.ZERO, NOW);
    assertThrows(IllegalStateException.class, () -> support.inTransaction(() -> {
      repo.create(a);
      throw new IllegalStateException("rollback");
    }));
    assertTrue(repo.findById(100L, 2L).isEmpty());
  }
}
