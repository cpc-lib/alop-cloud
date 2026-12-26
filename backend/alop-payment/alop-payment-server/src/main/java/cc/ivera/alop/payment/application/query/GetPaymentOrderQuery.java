package cc.ivera.alop.payment.application.query;

public record GetPaymentOrderQuery(long tenantId, String paymentNo) {
  public GetPaymentOrderQuery {
    if (tenantId <= 0 || paymentNo == null || paymentNo.isBlank()) {
      throw new IllegalArgumentException("tenantId and paymentNo are required");
    }
  }
}
