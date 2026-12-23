package com.company.alop.crm.domain.quotation;

import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

/** Line item of a quotation version. */
public class QuotationItem {

  public long id;
  public long tenantId;
  public long quotationVersionId;
  public long resourceUnitId;
  public long offeringId;
  public Instant startTime;
  public Instant endTime;
  public BigDecimal quantity;
  public BigDecimal unitPrice;
  public BigDecimal guidancePrice;
  public BigDecimal floorPrice;
  public BigDecimal discountAmount;
  public BigDecimal finalAmount;

  public static QuotationItem create(
      long id, long tenantId, long quotationVersionId, long resourceUnitId, long offeringId,
      Instant startTime, Instant endTime, BigDecimal quantity, BigDecimal unitPrice,
      BigDecimal guidancePrice, BigDecimal floorPrice, BigDecimal discountAmount) {
    if (id <= 0 || tenantId <= 0 || resourceUnitId <= 0 || offeringId <= 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    if (quantity == null || quantity.signum() <= 0 || unitPrice == null || unitPrice.signum() < 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    BigDecimal discount = discountAmount == null ? BigDecimal.ZERO : discountAmount;
    if (discount.signum() < 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    QuotationItem item = new QuotationItem();
    item.id = id;
    item.tenantId = tenantId;
    item.quotationVersionId = quotationVersionId;
    item.resourceUnitId = resourceUnitId;
    item.offeringId = offeringId;
    item.startTime = startTime;
    item.endTime = endTime;
    item.quantity = quantity;
    item.unitPrice = unitPrice;
    item.guidancePrice = guidancePrice;
    item.floorPrice = floorPrice;
    item.discountAmount = discount;
    item.finalAmount = quantity.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP)
        .subtract(discount);
    if (item.finalAmount.signum() < 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    return item;
  }

  public static QuotationItem rehydrate(
      long id, long tenantId, long quotationVersionId, long resourceUnitId, long offeringId,
      Instant startTime, Instant endTime, BigDecimal quantity, BigDecimal unitPrice,
      BigDecimal guidancePrice, BigDecimal floorPrice, BigDecimal discountAmount,
      BigDecimal finalAmount) {
    QuotationItem item = new QuotationItem();
    item.id = id;
    item.tenantId = tenantId;
    item.quotationVersionId = quotationVersionId;
    item.resourceUnitId = resourceUnitId;
    item.offeringId = offeringId;
    item.startTime = startTime;
    item.endTime = endTime;
    item.quantity = quantity;
    item.unitPrice = unitPrice;
    item.guidancePrice = guidancePrice;
    item.floorPrice = floorPrice;
    item.discountAmount = discountAmount;
    item.finalAmount = finalAmount;
    return item;
  }
}
