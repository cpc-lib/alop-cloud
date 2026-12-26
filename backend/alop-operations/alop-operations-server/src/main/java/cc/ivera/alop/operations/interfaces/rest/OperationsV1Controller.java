package cc.ivera.alop.operations.interfaces.rest;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import cc.ivera.alop.framework.datascope.DataScope;
import cc.ivera.alop.framework.datascope.RequirePermission;
import cc.ivera.alop.operations.application.service.OperationsWorkOrderService;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@DataScope(resourceType = "WORK_ORDER")
@RequestMapping("/api/admin/v1/work-orders")
public class OperationsV1Controller {

  public static final String TENANT_CONTEXT_ATTR = "alop.tenantContext";

  private final OperationsWorkOrderService service;

  public OperationsV1Controller(OperationsWorkOrderService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record CreateWorkOrderReq(
      String workOrderNo, String type, Long resourceUnitId, String priority, Instant slaDueAt, String description) {}

  public record WorkOrderIdResponse(long workOrderId) {}
  public record WorkOrderCompletedResponse(long workOrderId, String status) {}

  @RequirePermission("asset:edit")
  @PostMapping
  public ResponseEntity<ApiEnvelope<WorkOrderIdResponse>> create(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @RequestBody CreateWorkOrderReq req,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> new WorkOrderIdResponse(
        service.createWorkOrder(actor.tenantId(), req.workOrderNo(), req.type(),
            req.resourceUnitId(), req.priority(), req.slaDueAt(), req.description())));
  }

  @RequirePermission("asset:edit")
  @PostMapping("/{workOrderId}/complete")
  public ResponseEntity<ApiEnvelope<WorkOrderCompletedResponse>> complete(
      @RequestAttribute(TENANT_CONTEXT_ATTR) TenantContext actor,
      @PathVariable("workOrderId") long workOrderId,
      @RequestParam("assigneeId") long assigneeId,
      @RequestHeader(value = "X-Trace-Id", required = false) String traceId) {
    return execute(traceId, () -> {
      service.assignAndComplete(actor.tenantId(), workOrderId, assigneeId);
      return new WorkOrderCompletedResponse(workOrderId, "COMPLETED");
    });
  }

  @FunctionalInterface
  private interface SqlAction<T> { T run() throws SQLException; }

  private static <T> ResponseEntity<ApiEnvelope<T>> execute(String traceId, SqlAction<T> action) {
    String tid = (traceId != null && !traceId.isBlank()) ? traceId.trim() : UUID.randomUUID().toString();
    try {
      T data = action.run();
      return ResponseEntity.ok(ApiEnvelope.ok(data, tid));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus()))
          .body(ApiEnvelope.error(ex.error().code(), ex.getMessage(), tid));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiEnvelope.error("OPERATIONS_UNAVAILABLE", "Operations dependency unavailable", tid));
    }
  }
}
