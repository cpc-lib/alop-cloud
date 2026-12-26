package cc.ivera.alop.tenant.interfaces.rest;

import static org.junit.jupiter.api.Assertions.*;

import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.tenant.application.security.PlatformActor;
import cc.ivera.alop.tenant.application.service.CreateTenantService;
import cc.ivera.alop.tenant.infrastructure.messaging.JdbcTenantProvisioningRequestedPublisher;
import cc.ivera.alop.tenant.infrastructure.persistence.repository.JdbcTenantCreateIdempotencyRepository;
import cc.ivera.alop.tenant.infrastructure.persistence.repository.JdbcTenantPackageRepository;
import cc.ivera.alop.tenant.provisioning.TenantProvisioningFixture;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class TenantCreateV1ControllerTest {
  private TenantProvisioningFixture f;
  private CreateTenantService createTenantService;

  @BeforeEach
  void setup() throws Exception {
    f = new TenantProvisioningFixture();
    f.sql("DELETE FROM tenant");
    AtomicLong tenantIds = new AtomicLong(1100L);
    AtomicLong idempotencyIds = new AtomicLong(2100L);
    AtomicLong eventIds = new AtomicLong(3100L);
    createTenantService = new CreateTenantService(
        f.mysqlCompatibleDataSource(),
        f.tenantRepository,
        new JdbcTenantPackageRepository(f.mysqlCompatibleDataSource()),
        new JdbcTenantCreateIdempotencyRepository(f.mysqlCompatibleDataSource()),
        tenantIds::incrementAndGet,
        idempotencyIds::incrementAndGet,
        new JdbcTenantProvisioningRequestedPublisher(f.outboxStore, eventIds::incrementAndGet, f.provider));
  }

  @AfterEach
  void close() throws Exception {
    f.close();
  }

  @Test
  void createTenantV1ReturnsOkWithProvisioningResult() {
    TenantCreateV1Controller controller = new TenantCreateV1Controller(
        (auth, perm) -> new PlatformActor(99L),
        createTenantService);

    ResponseEntity<ApiEnvelope<CreateTenantAcceptedResponse>> resp = controller.create(
        "idem-v1-001",
        "Bearer platform-token",
        "trace-v1-01",
        new TenantCreateV1Controller.CreateTenantV1Req(
            null, "TEN_V1_01", "V1 Park Ltd", "ENTERPRISE", "standard", 1001L, "Asia/Shanghai", "CNY"));

    assertEquals(HttpStatus.OK, resp.getStatusCode());
    assertEquals("0", resp.getBody().code());
    CreateTenantAcceptedResponse data = resp.getBody().data();
    assertNotNull(data);
    assertTrue(data.tenantId() > 0);
    assertEquals("CREATING", data.status());
  }

  @Test
  void missingIdempotencyKeyReturnsBadRequest() {
    TenantCreateV1Controller controller = new TenantCreateV1Controller(
        (auth, perm) -> new PlatformActor(99L),
        createTenantService);

    ResponseEntity<ApiEnvelope<CreateTenantAcceptedResponse>> resp = controller.create(
        null,
        "Bearer platform-token",
        "trace-v1-02",
        new TenantCreateV1Controller.CreateTenantV1Req(
            null, "TEN_V1_02", "Bad", "OPERATOR", "STANDARD", 1001L, "Asia/Shanghai", "CNY"));

    assertEquals(HttpStatus.BAD_REQUEST, resp.getStatusCode());
    assertEquals("TENANT_INVALID_REQUEST", resp.getBody().code());
  }
}
