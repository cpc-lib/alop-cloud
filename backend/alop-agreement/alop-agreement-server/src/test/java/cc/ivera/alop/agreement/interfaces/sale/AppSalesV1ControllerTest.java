package cc.ivera.alop.agreement.interfaces.sale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.agreement.application.sale.SalePresaleService;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class AppSalesV1ControllerTest {

  private static final Instant NOW = Instant.parse("2026-12-19T12:00:00Z");

  @Test
  @SuppressWarnings("unchecked")
  void listsCustomerSaleProgressStrictlyScopedToActor() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:app_sales_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    Path root = Path.of("").toAbsolutePath();
    while (!Files.isDirectory(root.resolve("spec/alop-v7.0"))) {
      root = root.getParent();
    }
    String extSql = Files.readString(root.resolve(
        "backend/alop-agreement/alop-agreement-server/src/main/resources/db/extensions/V100__sales_presale_extension.sql"));
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE agreement (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_type VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE agreement_item (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, agreement_id BIGINT NOT NULL, resource_unit_id BIGINT NOT NULL, end_time TIMESTAMP NOT NULL)");
      for (String stmt : extSql.split(";")) {
        String s = stmt.trim();
        if (!s.isEmpty()) {
          st.execute(s);
        }
      }
    }

    AtomicLong ids = new AtomicLong(5000L);
    SalePresaleService service = new SalePresaleService(ds, ids::incrementAndGet, Clock.fixed(NOW, ZoneOffset.UTC));
    long permitId = service.createPermit(10L, 50L, "YS-APP-001", "SH-HOUSING",
        new BigDecimal("1000.00"), 10, NOW.minusSeconds(3600), null);
    long escrowId = service.createEscrowAccount(10L, 50L, permitId, "ICBC", "ICBC Escrow",
        "ENC::cipher", "****5678", "ESCROW_KEY", new BigDecimal("10000000.00"), 1L);
    var sub = service.createAndReserveSubscription(
        10L, permitId, 50L, 300L, "VACANT_DELIVERY",
        new BigDecimal("1500000.00"), new BigDecimal("50000.00"), "CONVERTIBLE",
        NOW.plusSeconds(3600), 1L, 2L, 1L,
        List.of(new SalePresaleService.SubscriptionItemCmd(
            101L, new BigDecimal("75.00"), new BigDecimal("20000.00"), new BigDecimal("1500000.00"))));
    service.confirmSubscriptionDepositPaid(10L, sub.id(), new BigDecimal("50000.00"), 0);
    var contract = service.createAndSignContractFromSubscription(
        10L, sub.id(), escrowId, "FULL_CASH", new BigDecimal("1.00"),
        new BigDecimal("600000.00"), LocalDate.of(2027, 6, 30), 1L);

    AppSalesV1Controller controller = new AppSalesV1Controller(service);

    ResponseEntity<ApiEnvelope<List<SalePresaleService.AppSaleProgressView>>> ownerRes =
        controller.listMyProgress(new TenantContext(10L, 100L, 300L), "tr-1");
    assertEquals(HttpStatus.OK, ownerRes.getStatusCode());
    assertEquals("0", ownerRes.getBody().code());
    assertEquals("tr-1", ownerRes.getBody().traceId());
    List<SalePresaleService.AppSaleProgressView> ownerItems = ownerRes.getBody().data();
    assertEquals(1, ownerItems.size());
    assertEquals(contract.contractNo(), ownerItems.get(0).contractNo());
    assertEquals("NOT_SUBMITTED", ownerItems.get(0).filingStatus());
    assertEquals("PENDING", ownerItems.get(0).areaSettlementStatus());
    assertEquals("ACTIVE", ownerItems.get(0).escrowStatus());

    ResponseEntity<ApiEnvelope<List<SalePresaleService.AppSaleProgressView>>> otherSameTenant =
        controller.listMyProgress(new TenantContext(10L, 101L, 999L), "tr-2");
    assertEquals(HttpStatus.OK, otherSameTenant.getStatusCode());
    assertTrue(otherSameTenant.getBody().data().isEmpty());

    ResponseEntity<ApiEnvelope<List<SalePresaleService.AppSaleProgressView>>> otherTenant =
        controller.listMyProgress(new TenantContext(20L, 200L, 300L), "tr-3");
    assertEquals(HttpStatus.OK, otherTenant.getStatusCode());
    assertTrue(otherTenant.getBody().data().isEmpty());
  }
}
