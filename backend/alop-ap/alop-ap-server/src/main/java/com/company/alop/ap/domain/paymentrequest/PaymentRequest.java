package com.company.alop.ap.domain.paymentrequest;

import com.company.alop.ap.api.enums.PaymentRequestStatus;
import com.company.alop.ap.domain.model.ApDomainException;
import com.company.alop.ap.domain.model.Money;
import com.company.alop.ap.domain.model.PayableAvailability;
import com.company.alop.ap.domain.specification.PaymentRequestSpecification;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** PaymentRequest aggregate enforcing exact item totals and revalidation gates. */
public final class PaymentRequest {
  private static final PaymentRequestSpecification SPECIFICATION =
      new PaymentRequestSpecification();

  private final long id;
  private final long tenantId;
  private final String requestNo;
  private final long supplierId;
  private final Money requestedAmount;
  private final List<PaymentRequestItem> items;
  private PaymentRequestStatus status;
  private int version;

  private PaymentRequest(
      long id,
      long tenantId,
      String requestNo,
      long supplierId,
      Money requestedAmount,
      List<PaymentRequestItem> items) {
    if (id <= 0 || tenantId <= 0 || supplierId <= 0
        || requestNo == null || requestNo.isBlank()
        || requestedAmount == null || items == null || items.isEmpty()) {
      throw new IllegalArgumentException("payment request fields are required");
    }
    Money total = new Money(java.math.BigDecimal.ZERO, requestedAmount.currency());
    Set<Long> payableIds = new HashSet<>();
    for (PaymentRequestItem item : items) {
      if (!payableIds.add(item.payableId())) {
        throw new ApDomainException("AP_REQUEST_DUPLICATE_ITEM", "payable may occur once per request");
      }
      if (!requestedAmount.currency().equals(item.amount().currency())) {
        throw new ApDomainException("AP_CURRENCY_MISMATCH", "request item currency must match request");
      }
      total = total.add(item.amount());
    }
    if (total.compareTo(requestedAmount) != 0) {
      throw new ApDomainException("AP_REQUEST_TOTAL_MISMATCH", "request item total must equal requested amount");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.requestNo = requestNo.trim();
    this.supplierId = supplierId;
    this.requestedAmount = requestedAmount;
    this.items = List.copyOf(items);
    this.status = PaymentRequestStatus.DRAFT;
  }

  public static PaymentRequest draft(
      long id,
      long tenantId,
      String requestNo,
      long supplierId,
      Money requestedAmount,
      List<PaymentRequestItem> items) {
    return new PaymentRequest(id, tenantId, requestNo, supplierId, requestedAmount, items);
  }

  public static PaymentRequest restore(
      long id,
      long tenantId,
      String requestNo,
      long supplierId,
      Money requestedAmount,
      List<PaymentRequestItem> items,
      PaymentRequestStatus status,
      int version) {
    PaymentRequest request = new PaymentRequest(
        id, tenantId, requestNo, supplierId, requestedAmount, items);
    Objects.requireNonNull(status, "status must not be null");
    if (version < 0) {
      throw new IllegalArgumentException("version must not be negative");
    }
    request.status = status;
    request.version = version;
    return request;
  }

  public void submit(
      Collection<PayableAvailability> availablePayables,
      Set<Long> payableIdsWithActiveRequest) {
    SPECIFICATION.ensureSubmittable(this, availablePayables, payableIdsWithActiveRequest);
    status = PaymentRequestStateMachine.transition(status, PaymentRequestStateMachine.Trigger.SUBMIT);
    version++;
  }

  public void approve(String workflowInstanceId) {
    if (workflowInstanceId == null || workflowInstanceId.isBlank()) {
      throw new IllegalArgumentException("workflowInstanceId is required");
    }
    status = PaymentRequestStateMachine.transition(status, PaymentRequestStateMachine.Trigger.APPROVE);
    version++;
  }

  public void beginProcessing(Collection<PayableAvailability> availablePayables) {
    Objects.requireNonNull(availablePayables, "availablePayables must not be null");
    SPECIFICATION.ensureSubmittable(this, availablePayables, Set.of());
    status = PaymentRequestStateMachine.transition(
        status, PaymentRequestStateMachine.Trigger.BEGIN_PROCESSING);
    version++;
  }

  public void markSuccess() {
    status = PaymentRequestStateMachine.transition(status, PaymentRequestStateMachine.Trigger.SUCCESS);
    version++;
  }

  public void markFailed() {
    status = PaymentRequestStateMachine.transition(status, PaymentRequestStateMachine.Trigger.FAILED);
    version++;
  }

  public void markUnknown() {
    status = PaymentRequestStateMachine.transition(status, PaymentRequestStateMachine.Trigger.UNKNOWN);
    version++;
  }

  public void resolveSuccess() {
    status = PaymentRequestStateMachine.transition(
        status, PaymentRequestStateMachine.Trigger.RESOLVE_SUCCESS);
    version++;
  }

  public void resolveFailed() {
    status = PaymentRequestStateMachine.transition(
        status, PaymentRequestStateMachine.Trigger.RESOLVE_FAILED);
    version++;
  }

  public void reject() {
    status = PaymentRequestStateMachine.transition(status, PaymentRequestStateMachine.Trigger.REJECT);
    version++;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String requestNo() { return requestNo; }
  public long supplierId() { return supplierId; }
  public Money requestedAmount() { return requestedAmount; }
  public String currency() { return requestedAmount.currency(); }
  public List<PaymentRequestItem> items() { return items; }
  public PaymentRequestStatus status() { return status; }
  public int version() { return version; }
}
