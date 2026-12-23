package com.company.alop.billing.domain;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class BillingDomainRedTest {

  @Test
  void specRequiredBillingDomainContractsExist() {
    assertAll(
        () -> assertDoesNotThrow(() -> Class.forName("com.company.alop.billing.domain.bill.Bill")),
        () -> assertDoesNotThrow(() -> Class.forName("com.company.alop.billing.domain.billitem.BillItem")),
        () -> assertDoesNotThrow(() -> Class.forName("com.company.alop.billing.domain.billingplan.BillingPlan")),
        () -> assertDoesNotThrow(() -> Class.forName("com.company.alop.billing.domain.tariff.UtilityTariffPlan")),
        () -> assertDoesNotThrow(() -> Class.forName("com.company.alop.billing.domain.propertyfee.PropertyFeeCalculator")),
        () -> assertDoesNotThrow(() -> Class.forName("com.company.alop.billing.domain.utility.UtilityUsagePeriod")),
        () -> assertDoesNotThrow(() -> Class.forName("com.company.alop.billing.domain.parkingfee.ParkingRentCalculator")),
        () -> assertDoesNotThrow(() -> Class.forName("com.company.alop.billing.api.enums.ChargeType")),
        () -> assertDoesNotThrow(() -> Class.forName("com.company.alop.billing.api.event.BillingEventType")),
        () -> assertDoesNotThrow(() -> Class.forName("com.company.alop.billing.api.dto.BillView")));
  }

  @Test
  void billedUsageCorrectionCreatesANewDraftVersion() throws Exception {
    Class<?> type = Class.forName("com.company.alop.billing.domain.utility.UtilityUsagePeriod");
    Object original = type.getConstructor(long.class, long.class, long.class, Long.class, long.class, long.class,
            String.class, Instant.class, Instant.class, long.class, long.class, BigDecimal.class, BigDecimal.class,
            BigDecimal.class, BigDecimal.class, long.class, int.class, String.class)
        .newInstance(1L, 10L, 20L, null, 30L, 40L, "WATER",
            Instant.parse("2027-01-01T00:00:00Z"), Instant.parse("2027-02-01T00:00:00Z"),
            50L, 51L, new BigDecimal("120"), new BigDecimal("132.5"), BigDecimal.ONE, null,
            60L, 2, "{}");
    type.getMethod("calculate").invoke(original);
    type.getMethod("verify").invoke(original);
    type.getMethod("bill").invoke(original);

    assertDoesNotThrow(() -> {
      try {
        Object corrected = type.getMethod("correctedCopy", long.class, long.class, BigDecimal.class, String.class)
            .invoke(original, 2L, 52L, new BigDecimal("133"), "meter correction");
        assertEquals("CORRECTED", type.getMethod("status").invoke(original).toString());
        assertEquals("DRAFT", type.getMethod("status").invoke(corrected).toString());
        assertEquals(1L, type.getMethod("correctionOfUsagePeriodId").invoke(corrected));
      } catch (ReflectiveOperationException ex) {
        throw new AssertionError(ex);
      }
    });
  }
}
