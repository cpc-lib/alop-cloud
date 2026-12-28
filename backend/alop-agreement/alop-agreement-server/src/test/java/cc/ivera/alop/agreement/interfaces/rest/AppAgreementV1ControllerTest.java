package cc.ivera.alop.agreement.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cc.ivera.alop.agreement.application.service.AgreementLifecycleService;
import cc.ivera.alop.agreement.application.service.AgreementRenewalAndHandoverService;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AppAgreementV1ControllerTest {

  @Test
  void listsGetsSignsAgreementAndFetchesHandover() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:app_ag_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE agreement (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_no VARCHAR(64) NOT NULL, agreement_type VARCHAR(32) NOT NULL, customer_id BIGINT NOT NULL, source_quotation_version_id BIGINT NOT NULL, source_reservation_id BIGINT NOT NULL, previous_agreement_id BIGINT NULL, sign_time TIMESTAMP NULL, start_time TIMESTAMP NOT NULL, end_time TIMESTAMP NOT NULL, currency CHAR(3) NOT NULL, total_amount DECIMAL(18,2) NOT NULL, deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0, status VARCHAR(32) NOT NULL, expiry_stage VARCHAR(16) NOT NULL DEFAULT 'NONE', version INT NOT NULL DEFAULT 0, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE agreement_sign_process (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, reservation_id BIGINT NOT NULL, process_status VARCHAR(32) NOT NULL, asset_commit_status VARCHAR(32) NOT NULL, agreement_commit_status VARCHAR(32) NOT NULL, retry_count INT NOT NULL DEFAULT 0, request_id VARCHAR(128) NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE handover_order (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, handover_no VARCHAR(64) NOT NULL, agreement_id BIGINT NOT NULL, handover_type VARCHAR(32) NOT NULL, planned_at TIMESTAMP NULL, completed_at TIMESTAMP NULL, status VARCHAR(32) NOT NULL, signed_file_id BIGINT NULL)");
      st.execute("CREATE TABLE handover_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, handover_order_id BIGINT NOT NULL, item_type VARCHAR(32) NOT NULL, item_name VARCHAR(128) NOT NULL, before_value VARCHAR(512), after_value VARCHAR(512), amount DECIMAL(18,2), evidence_file_id BIGINT)");
    }

    AgreementLifecycleService lifecycle = new AgreementLifecycleService(
        ds, new AtomicLong(1000L)::incrementAndGet, Clock.systemUTC());
    AgreementRenewalAndHandoverService renewalSvc = new AgreementRenewalAndHandoverService(ds);
    AgreementLifecycleService.AgreementRecord ag = lifecycle.createDraft(
        10L, "AG-APP-01", "LEASE", 501L, 601L, 701L,
        Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2027-12-20T00:00:00Z"),
        "CNY", new BigDecimal("120000.00"), new BigDecimal("20000.00"));
    lifecycle.submit(10L, ag.id(), 0);
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("INSERT INTO handover_order VALUES (901, 10, 'HO-901', " + ag.id() + ", 'MOVE_IN', CURRENT_TIMESTAMP, NULL, 'IN_PROGRESS', NULL)");
      st.execute("INSERT INTO handover_order VALUES (902, 10, 'HO-902', " + ag.id() + ", 'MOVE_OUT', CURRENT_TIMESTAMP, NULL, 'DRAFT', NULL)");
      st.execute("INSERT INTO handover_item VALUES (951, 10, 901, 'WATER_METER', '水表初始读数', '100', '110', 45.00, NULL)");
    }

    AppAgreementV1Controller controller = new AppAgreementV1Controller(lifecycle, renewalSvc);

    TenantContext t10 = new TenantContext(10L, 100L, 501L);
    TenantContext otherSameTenant = new TenantContext(10L, 101L, 999L);
    TenantContext t20 = new TenantContext(20L, 200L, 502L);
    ResponseEntity<ApiEnvelope<List<AppAgreementV1Controller.AppAgreementItem>>> listed = controller.listMyAgreements(t10, "t1");
    assertEquals(HttpStatus.OK, listed.getStatusCode());
    List<AppAgreementV1Controller.AppAgreementItem> items = listed.getBody().data();
    assertEquals(1, items.size());

    // Same-tenant different customer MUST NOT list, read, sign, or view handover
    List<AppAgreementV1Controller.AppAgreementItem> otherList = controller.listMyAgreements(otherSameTenant, "t1b").getBody().data();
    assertEquals(0, otherList.size());
    assertEquals(HttpStatus.NOT_FOUND, controller.getMyAgreement(otherSameTenant, ag.id(), "t2b").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.signMyAgreement(
        otherSameTenant, ag.id(), new AppAgreementV1Controller.AppSignReq(1, "idor-sign"), "t3b").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.getHandover(otherSameTenant, 901L, "t4b").getStatusCode());

    ResponseEntity<ApiEnvelope<AppAgreementV1Controller.AppAgreementItem>> detail = controller.getMyAgreement(t10, ag.id(), "t2");
    assertEquals(HttpStatus.OK, detail.getStatusCode());

    ResponseEntity<ApiEnvelope<AppAgreementV1Controller.AppSignResponse>> signed = controller.signMyAgreement(
        t10, ag.id(), new AppAgreementV1Controller.AppSignReq(1, "app-sign-1"), "t3");
    assertEquals(HttpStatus.OK, signed.getStatusCode());
    assertEquals("SIGNED", lifecycle.findAgreement(10L, ag.id()).orElseThrow().status());

    ResponseEntity<ApiEnvelope<AppAgreementV1Controller.AppHandoverItem>> ho = controller.getHandover(t10, 901L, "t4");
    assertEquals(HttpStatus.OK, ho.getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.getHandover(t20, 901L, "t5").getStatusCode());

    var byAg = controller.listMyAgreementHandovers(t10, ag.id(), "t6");
    assertEquals(HttpStatus.OK, byAg.getStatusCode());
    assertEquals(2, byAg.getBody().data().items().size());
    var ho901 = byAg.getBody().data().items().stream().filter(i -> i.handoverId() == 901L).findFirst().orElseThrow();
    assertEquals(1, ho901.items().size());
    assertEquals(new BigDecimal("45.00"), ho901.totalAmount());
    assertEquals(HttpStatus.NOT_FOUND, controller.listMyAgreementHandovers(otherSameTenant, ag.id(), "t7").getStatusCode());
    assertEquals(HttpStatus.OK, controller.listMyHandoverItems(t10, 901L, "t8").getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, controller.listMyHandoverItems(otherSameTenant, 901L, "t9").getStatusCode());

    // Confirm handover: owner IN_PROGRESS -> COMPLETED, DRAFT -> 409, repeat -> 409, other customer -> 404
    assertEquals(HttpStatus.NOT_FOUND, controller.confirmMyHandover(
        otherSameTenant, 901L, new AppAgreementV1Controller.AppConfirmHandoverReq(null, "idor"), "t10").getStatusCode());
    assertEquals(HttpStatus.CONFLICT, controller.confirmMyHandover(
        t10, 902L, new AppAgreementV1Controller.AppConfirmHandoverReq(null, "draft"), "t11").getStatusCode());
    var confirmed = controller.confirmMyHandover(
        t10, 901L, new AppAgreementV1Controller.AppConfirmHandoverReq(555L, "确认无误"), "t12");
    assertEquals(HttpStatus.OK, confirmed.getStatusCode());
    assertEquals("COMPLETED", confirmed.getBody().data().status());
    assertEquals(555L, confirmed.getBody().data().signedFileId());
    assertEquals(HttpStatus.CONFLICT, controller.confirmMyHandover(
        t10, 901L, new AppAgreementV1Controller.AppConfirmHandoverReq(null, "dup"), "t13").getStatusCode());
  }
}
