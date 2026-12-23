package com.company.alop.notification.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;

class NotificationInternalControllerContractTest {

  @Test
  void internalNotificationUsesAuthenticatedTenantContextInsteadOfClientTenantHeader() throws Exception {
    Method method = NotificationInternalController.class.getDeclaredMethod(
        "sendInternal", com.company.alop.framework.common.tenant.TenantContext.class,
        NotificationInternalController.InternalNotificationReq.class, String.class);

    assertTrue(method.getParameters()[0].isAnnotationPresent(RequestAttribute.class));
    assertFalse(method.getParameters()[0].getAnnotationsByType(RequestHeader.class).length > 0);
  }
}
