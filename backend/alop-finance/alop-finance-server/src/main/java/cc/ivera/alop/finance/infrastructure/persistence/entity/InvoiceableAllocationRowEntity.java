package cc.ivera.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Strongly-typed MyBatis projection for customer invoiceable {@code payment_allocation} rows. */
public class InvoiceableAllocationRowEntity {
  private Long allocationId;
  private Long collectionId;
  private String collectionNo;
  private Long receivableId;
  private String receivableNo;
  private Long agreementId;
  private Long billId;
  private String chargeType;
  private LocalDate dueDate;
  private String currency;
  private BigDecimal allocationAmount;
  private BigDecimal reversedAmount;
  private BigDecimal reservedInvoiceAmount;
  private LocalDateTime allocatedAt;

  public Long getAllocationId() { return allocationId; }
  public void setAllocationId(Long allocationId) { this.allocationId = allocationId; }
  public Long getCollectionId() { return collectionId; }
  public void setCollectionId(Long collectionId) { this.collectionId = collectionId; }
  public String getCollectionNo() { return collectionNo; }
  public void setCollectionNo(String collectionNo) { this.collectionNo = collectionNo; }
  public Long getReceivableId() { return receivableId; }
  public void setReceivableId(Long receivableId) { this.receivableId = receivableId; }
  public String getReceivableNo() { return receivableNo; }
  public void setReceivableNo(String receivableNo) { this.receivableNo = receivableNo; }
  public Long getAgreementId() { return agreementId; }
  public void setAgreementId(Long agreementId) { this.agreementId = agreementId; }
  public Long getBillId() { return billId; }
  public void setBillId(Long billId) { this.billId = billId; }
  public String getChargeType() { return chargeType; }
  public void setChargeType(String chargeType) { this.chargeType = chargeType; }
  public LocalDate getDueDate() { return dueDate; }
  public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public BigDecimal getAllocationAmount() { return allocationAmount; }
  public void setAllocationAmount(BigDecimal allocationAmount) { this.allocationAmount = allocationAmount; }
  public BigDecimal getReversedAmount() { return reversedAmount; }
  public void setReversedAmount(BigDecimal reversedAmount) { this.reversedAmount = reversedAmount; }
  public BigDecimal getReservedInvoiceAmount() { return reservedInvoiceAmount; }
  public void setReservedInvoiceAmount(BigDecimal reservedInvoiceAmount) { this.reservedInvoiceAmount = reservedInvoiceAmount; }
  public LocalDateTime getAllocatedAt() { return allocatedAt; }
  public void setAllocatedAt(LocalDateTime allocatedAt) { this.allocatedAt = allocatedAt; }
}
