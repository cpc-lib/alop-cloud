package com.company.alop.payment.application.assembler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.payment.api.dto.PaymentMerchantView;
import com.company.alop.payment.api.dto.PaymentOrderView;
import com.company.alop.payment.api.enums.MerchantMode;
import com.company.alop.payment.api.enums.PaymentChannel;
import com.company.alop.payment.api.enums.PaymentMethod;
import com.company.alop.payment.api.enums.PaymentScene;
import com.company.alop.payment.domain.merchantconfig.TenantPaymentMerchant;
import com.company.alop.payment.domain.model.Money;
import com.company.alop.payment.domain.paymentattempt.PaymentAttempt;
import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import com.company.alop.payment.infrastructure.persistence.converter.PaymentPersistenceConverter;
import com.company.alop.payment.infrastructure.persistence.entity.PaymentOrderEntity;
import com.company.alop.payment.infrastructure.persistence.entity.TenantPaymentMerchantEntity;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PaymentViewAssemblerAndConverterTest {

  private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

  @Test
  void assemblerExposesUnknownProcessingStateAndMasksMerchantId() {
    PaymentViewAssembler assembler = new PaymentViewAssembler();
    PaymentOrder order = PaymentOrder.create(1L, 7L, "PAY-ASM-1", 88L,
        PaymentScene.RECEIVABLE_PAYMENT, new Money(new BigDecimal("120.00"), "CNY"), NOW.plusSeconds(1800));
    PaymentAttempt attempt = PaymentAttempt.initiated(
        2L, 7L, "PAY-ASM-1", PaymentChannel.WECHAT, PaymentMethod.WECHAT_MINI_PROGRAM,
        9L, "secret://payment/w", "REQ-ASM", NOW.plusSeconds(900));
    order.startAttempt(attempt);
    attempt.providerUnknown(NOW);

    PaymentOrderView view = assembler.toOrderView(order, List.of(), "ATT-1", Map.of("nonce", "x"));
    assertEquals("UNKNOWN", view.processingState());
    assertEquals(new BigDecimal("120.00"), view.refundableAmount().amount());

    TenantPaymentMerchant merchant = TenantPaymentMerchant.active(
        7L, PaymentChannel.WECHAT, MerchantMode.TENANT_MERCHANT, "1900001234", "wx123",
        "secret://payment/w", NOW.minusSeconds(60), null);
    PaymentMerchantView merchantView = assembler.toMerchantView(merchant);
    assertTrue(merchantView.merchantIdMasked().endsWith("1234"));
    assertTrue(merchantView.merchantIdMasked().startsWith("****"));
  }

  @Test
  void persistenceConverterRoundTripsOrderAndMerchantPreservingTenantId() {
    PaymentOrder order = PaymentOrder.create(55L, 42L, "PAY-CVT-1", 99L,
        PaymentScene.RECEIVABLE_PAYMENT, new Money(new BigDecimal("88.50"), "CNY"), NOW.plusSeconds(600));
    PaymentOrderEntity entity = PaymentPersistenceConverter.toEntity(order, "WECHAT", "IDEMP-1", 0, NOW);
    PaymentOrder restored = PaymentPersistenceConverter.toDomain(entity, PaymentScene.RECEIVABLE_PAYMENT);
    assertEquals(order.tenantId(), restored.tenantId());
    assertEquals(order.paymentNo(), restored.paymentNo());
    assertEquals(order.amount(), restored.amount());

    TenantPaymentMerchant merchant = TenantPaymentMerchant.active(
        42L, PaymentChannel.ALIPAY, MerchantMode.PLATFORM_MERCHANT, "2088005678", "ali5678",
        "secret://payment/ali", NOW.minusSeconds(120), null);
    TenantPaymentMerchantEntity mEntity = PaymentPersistenceConverter.toEntity(merchant, "cert://ali", 10);
    TenantPaymentMerchant mRestored = PaymentPersistenceConverter.toDomain(mEntity);
    assertEquals(42L, mRestored.tenantId());
    assertEquals(PaymentChannel.ALIPAY, mRestored.channel());
  }
}
