package com.company.alop.billing.infrastructure.persistence.converter;

import com.company.alop.billing.api.enums.BillStatus;
import com.company.alop.billing.domain.bill.Bill;
import com.company.alop.billing.domain.billitem.BillItem;
import com.company.alop.billing.infrastructure.persistence.entity.BillEntity;
import com.company.alop.billing.infrastructure.persistence.entity.BillItemEntity;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Bidirectional converter between {@link Bill}/{@link BillItem} domain objects and persistence entities.
 */
public final class BillPersistenceConverter {

  private BillPersistenceConverter() {}

  public static BillEntity toEntity(Bill bill) {
    return new BillEntity(
        bill.id(),
        bill.tenantId(),
        bill.billNo(),
        bill.agreementId(),
        bill.customerId(),
        LocalDateTime.ofInstant(bill.periodStart(), ZoneOffset.UTC),
        LocalDateTime.ofInstant(bill.periodEnd(), ZoneOffset.UTC),
        bill.originalAmount(),
        bill.payableAmount(),
        bill.dueDate(),
        bill.status().name(),
        bill.version());
  }

  public static BillItemEntity toItemEntity(long billId, BillItem item) {
    return new BillItemEntity(
        item.id(),
        item.tenantId(),
        billId,
        item.chargeType().name(),
        item.description(),
        item.quantity(),
        item.unitPrice(),
        item.originalAmount(),
        item.discountAmount(),
        item.finalAmount(),
        item.sourceRuleId(),
        item.calculationTrace());
  }

  public static BillItem toDomainItem(BillItemEntity entity) {
    return new BillItem(
        entity.id(),
        entity.tenantId(),
        entity.chargeType(),
        entity.description(),
        entity.quantity(),
        entity.unitPrice(),
        entity.discountAmount(),
        entity.sourceRuleId(),
        entity.calculationTrace());
  }

  public static Bill toDomain(BillEntity entity, List<BillItemEntity> itemEntities) {
    Bill bill = new Bill(
        entity.id(),
        entity.tenantId(),
        entity.billNo(),
        entity.agreementId(),
        entity.customerId(),
        entity.periodStart().toInstant(ZoneOffset.UTC),
        entity.periodEnd().toInstant(ZoneOffset.UTC),
        entity.dueDate());
    if (itemEntities != null) {
      for (BillItemEntity itemEntity : itemEntities) {
        bill.addItem(toDomainItem(itemEntity));
      }
    }
    if (entity.status() != null) {
      BillStatus target = BillStatus.valueOf(entity.status().trim().toUpperCase(Locale.ROOT));
      if (target == BillStatus.ISSUED || target == BillStatus.CLOSED) {
        bill.issue();
        if (target == BillStatus.CLOSED) {
          bill.close();
        }
      } else if (target == BillStatus.CANCELLED) {
        bill.cancel();
      }
    }
    return bill;
  }

  public static BillEntity fromRow(Map<String, Object> row) {
    return new BillEntity(
        toLong(col(row, "id")),
        toLong(col(row, "tenant_id")),
        toStr(col(row, "bill_no")),
        toLong(col(row, "agreement_id")),
        toLong(col(row, "customer_id")),
        toLocalDateTime(col(row, "period_start")),
        toLocalDateTime(col(row, "period_end")),
        toDecimal(col(row, "original_amount")),
        toDecimal(col(row, "payable_amount")),
        toLocalDate(col(row, "due_date")),
        toStr(col(row, "status")),
        toInt(col(row, "version")));
  }

  private static Object col(Map<String, Object> row, String key) {
    if (row.containsKey(key)) return row.get(key);
    String upper = key.toUpperCase(Locale.ROOT);
    if (row.containsKey(upper)) return row.get(upper);
    return row.get(key.toLowerCase(Locale.ROOT));
  }

  private static long toLong(Object val) {
    return val instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(val));
  }

  private static int toInt(Object val) {
    return val instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(val));
  }

  private static String toStr(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static BigDecimal toDecimal(Object val) {
    if (val == null) return BigDecimal.ZERO;
    return val instanceof BigDecimal bd ? bd : new BigDecimal(String.valueOf(val));
  }

  private static LocalDate toLocalDate(Object val) {
    if (val == null) return null;
    if (val instanceof LocalDate ld) return ld;
    if (val instanceof Date d) return d.toLocalDate();
    if (val instanceof java.util.Date d) return d.toInstant().atZone(ZoneOffset.UTC).toLocalDate();
    return LocalDate.parse(String.valueOf(val));
  }

  private static LocalDateTime toLocalDateTime(Object val) {
    if (val == null) return LocalDateTime.of(1970, 1, 1, 0, 0);
    if (val instanceof LocalDateTime ldt) return ldt;
    if (val instanceof Timestamp ts) return ts.toLocalDateTime();
    return LocalDateTime.parse(String.valueOf(val));
  }
}
