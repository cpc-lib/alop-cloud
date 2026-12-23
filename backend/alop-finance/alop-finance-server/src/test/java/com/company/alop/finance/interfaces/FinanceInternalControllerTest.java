package com.company.alop.finance.interfaces;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.finance.application.command.FinanceCommandHandler;
import com.company.alop.finance.application.command.FinanceEventPublisher;
import com.company.alop.finance.application.query.FinanceQueryHandler;
import com.company.alop.finance.domain.receivable.Receivable;
import com.company.alop.finance.domain.service.FinanceDomainService;
import com.company.alop.finance.interfaces.internal.FinanceInternalController;
import com.company.alop.finance.support.InMemoryFinanceRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class FinanceInternalControllerTest {

  private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  private static FinanceInternalController controller(InMemoryFinanceRepository repo) {
    AtomicLong ids = new AtomicLong(1000L);
    FinanceCommandHandler commands = new FinanceCommandHandler(
        new FinanceDomainService(), repo, repo, repo, repo, repo, repo,
        FinanceEventPublisher.noop(), ids::incrementAndGet, CLOCK);
    FinanceQueryHandler queries = new FinanceQueryHandler(repo, repo, repo);
    return new FinanceInternalController(queries, commands);
  }

  @Test
  void servesReceivableAndRefundReservationInternalEndpoints() {
    InMemoryFinanceRepository repo = new InMemoryFinanceRepository();
    FinanceInternalController controller = controller(repo);
    repo.save(Receivable.create(1L, 10L, "AR-001", 300L, 200L, 100L,
        "RENT", LocalDate.of(2026, 12, 10), new BigDecimal("1000.00"), NOW));

    ResponseEntity<Map<String, Object>> found = controller.getReceivable(10L, 1L, "trace-1");
    assertEquals(HttpStatus.OK, found.getStatusCode());
    assertEquals("0", found.getBody().get("code"));
    assertEquals("trace-1", found.getBody().get("traceId"));

    ResponseEntity<Map<String, Object>> missing = controller.getReceivable(10L, 999L, "trace-2");
    assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
    assertEquals("FINANCE_NOT_FOUND", missing.getBody().get("code"));

    ResponseEntity<Map<String, Object>> reserved = controller.reserveRefund(10L,
        new FinanceInternalController.ReserveRefundReq(
            "RR-001", "req-001", 500L, 501L, 300L, "CNY",
            new BigDecimal("200.00"), new BigDecimal("200.00"),
            List.of(new FinanceInternalController.ReserveRefundReq.TargetReq(
                "ALLOCATION", 77L, new BigDecimal("200.00")))),
        "trace-3");
    assertEquals(HttpStatus.OK, reserved.getStatusCode());
    assertEquals("0", reserved.getBody().get("code"));

    ResponseEntity<Map<String, Object>> confirmed = controller.confirmRefund(10L, "RR-001",
        new FinanceInternalController.ConfirmRefundReq(new BigDecimal("200.00")), "trace-4");
    assertEquals(HttpStatus.OK, confirmed.getStatusCode());
    assertTrue(confirmed.getBody().toString().contains("CONFIRMED"));

    ResponseEntity<Map<String, Object>> finance360 = controller.getFinance360(10L, 300L, "trace-5");
    assertEquals(HttpStatus.OK, finance360.getStatusCode());
    assertTrue(finance360.getBody().toString().contains("totalOutstanding"));
  }
}
