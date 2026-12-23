package com.company.alop.notification.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.tenant.TenantContext;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestHeader;

class NotificationRetryContractTest {

  @Test
  void retryRequiresIdempotencyKeyHeader() throws Exception {
    Method method = NotificationV1Controller.class.getDeclaredMethod(
        "retryDelivery", TenantContext.class, long.class, String.class, String.class);

    RequestHeader header = method.getParameters()[2].getAnnotation(RequestHeader.class);
    assertTrue(header != null);
    assertEquals("Idempotency-Key", header.value());
    assertTrue(header.required());
  }
}
