package com.company.alop.notification.domain.template;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TemplateRendererTest {

  @Test
  void rendersBothPlaceholderStylesAndComputesContentHash() {
    NotificationTemplate template = new NotificationTemplate(
        1L, 10L, "BILL_DUE", NotificationChannel.EMAIL, NotificationCategory.TRANSACTIONAL,
        2, "Bill ${billNo} due soon", "Hello {{name}}, amount due: ${amount}", null, null, "ACTIVE");

    TemplateRenderer.RenderedTemplate rendered = TemplateRenderer.render(
        template, Map.of("billNo", "B-1001", "name", "Alice", "amount", "500.00"));

    assertEquals("Bill B-1001 due soon", rendered.subject());
    assertEquals("Hello Alice, amount due: 500.00", rendered.body());
    assertEquals(64, rendered.contentHash().length());
  }

  @Test
  void rejectsMissingOrNullRequiredTemplateVariable() {
    NotificationTemplate template = new NotificationTemplate(
        1L, 10L, "INVOICE_EMAIL", NotificationChannel.EMAIL, NotificationCategory.TRANSACTIONAL,
        1, "Invoice {{invoiceNo}}", "Download: ${link}", null, null, "ACTIVE");

    IllegalArgumentException missing = assertThrows(
        IllegalArgumentException.class,
        () -> TemplateRenderer.render(template, Map.of("invoiceNo", "INV-9")));
    assertTrue(missing.getMessage().contains("link"));

    Set<String> vars = TemplateRenderer.extractVariables("${a} and {{b}} and ${a}");
    assertEquals(Set.of("a", "b"), vars);
  }
}
