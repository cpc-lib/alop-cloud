package cc.ivera.alop.payment.domain.model;

public final class PaymentDomainException extends IllegalStateException {
  private final String code;

  public PaymentDomainException(String code, String message) {
    super(message);
    this.code = code;
  }

  public String code() { return code; }
}
