package cc.ivera.alop.crm.infrastructure.persistence.entity;

public class QuotationEntity {
  public long id;
  public long tenantId;
  public String quotationNo;
  public long customerId;
  public long opportunityId;
  public int currentVersionNo;
  public String status;
  public int version;
  public int expectedVersion;
}
