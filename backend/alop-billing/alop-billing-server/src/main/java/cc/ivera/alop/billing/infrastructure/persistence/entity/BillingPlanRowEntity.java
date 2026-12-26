package cc.ivera.alop.billing.infrastructure.persistence.entity;

/** Strongly-typed MyBatis projection for {@code billing_plan} rows. */
public class BillingPlanRowEntity {
  private Long id;
  private String status;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
}
