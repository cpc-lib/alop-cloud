package cc.ivera.alop.finance.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code security_deposit_transaction} idempotency lookup. */
public class SecurityDepositTxRowEntity {
  private Long id;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
}
