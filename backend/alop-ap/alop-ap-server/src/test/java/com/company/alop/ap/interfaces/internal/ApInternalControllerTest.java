package com.company.alop.ap.interfaces.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.company.alop.ap.api.client.ApInternalClient;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class ApInternalControllerTest {

  private static ApInternalClient stubClient() {
    return new ApInternalClient() {
      @Override
      public SourcePayableResult createSourcePayable(CreateSourcePayableRequest request) {
        return new SourcePayableResult(42L, request.payableNo(), true);
      }

      @Override
      public Optional<PayableSummaryDto> findPayableById(long tenantId, long payableId) {
        if (tenantId == 10L && payableId == 42L) {
          return Optional.of(new PayableSummaryDto(
              42L, 10L, 20L, "OWNER_SETTLEMENT", 500L, "CNY", new BigDecimal("100.00"), "OPEN"));
        }
        return Optional.empty();
      }

      @Override
      public Optional<BigDecimal> findOutstandingAmount(long tenantId, long payableId) {
        return (tenantId == 10L && payableId == 42L)
            ? Optional.of(new BigDecimal("100.00"))
            : Optional.empty();
      }
    };
  }

  @Test
  void failsClosedWhenInternalAuthTokenMissingOrInvalid() {
    ApInternalController unconfigured = new ApInternalController(stubClient(), "");
    assertEquals(
        HttpStatus.SERVICE_UNAVAILABLE,
        unconfigured.getOutstanding("any", 10L, 42L).getStatusCode());

    ApInternalController configured = new ApInternalController(stubClient(), "secret-token");
    assertEquals(
        HttpStatus.FORBIDDEN,
        configured.getOutstanding("wrong-token", 10L, 42L).getStatusCode());
  }

  @Test
  void servesAuthorizedInternalRequestsWithTenantIsolation() {
    ApInternalController controller = new ApInternalController(stubClient(), "secret-token");
    ApInternalClient.CreateSourcePayableRequest req = new ApInternalClient.CreateSourcePayableRequest(
        10L, "AP-42", 20L, "OWNER_SETTLEMENT", 500L, "CNY",
        new BigDecimal("100.00"), LocalDate.of(2026, 12, 31));
    ResponseEntity<?> created = controller.createSourcePayable("secret-token", req);
    assertEquals(HttpStatus.CREATED, created.getStatusCode());

    assertEquals(
        HttpStatus.OK,
        controller.getPayable("secret-token", 10L, 42L).getStatusCode());
    assertEquals(
        HttpStatus.NOT_FOUND,
        controller.getPayable("secret-token", 99L, 42L).getStatusCode());
    assertEquals(
        HttpStatus.OK,
        controller.getOutstanding("secret-token", 10L, 42L).getStatusCode());
    assertEquals(
        HttpStatus.BAD_REQUEST,
        controller.getOutstanding("secret-token", 0L, 42L).getStatusCode());
  }
}
