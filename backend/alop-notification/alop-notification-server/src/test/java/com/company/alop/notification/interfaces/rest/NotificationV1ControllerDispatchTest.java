package com.company.alop.notification.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.notification.application.service.EmailDeliveryPort;
import com.company.alop.notification.application.service.NotificationDispatchService;
import com.company.alop.notification.application.service.NotificationManagementService;
import com.company.alop.notification.application.service.SmsDeliveryPort;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpStatus;

class NotificationV1ControllerDispatchTest {

  @Test
  void dispatchesSmsAndEmailAndFailsClosedWhenUnconfigured() {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:notifdisp;MODE=MySQL;DB_CLOSE_DELAY=-1");
    AtomicLong ids = new AtomicLong(1L);
    var dispatch = new NotificationDispatchService(ds, ids::incrementAndGet, Clock.systemUTC());
    var mgmt = new NotificationManagementService(ds, ids::incrementAndGet, Clock.systemUTC());
    TenantContext actor = new TenantContext(10L, 100L, 200L);

    NotificationV1Controller uncfg = new NotificationV1Controller(dispatch, mgmt);
    assertEquals(HttpStatus.NOT_IMPLEMENTED, uncfg.dispatchSms(
        actor, new NotificationV1Controller.DispatchSmsReq("M1", "13800138000", "T1", Map.of()), "t1").getStatusCode());
    assertEquals(HttpStatus.NOT_IMPLEMENTED, uncfg.dispatchEmail(
        actor, new NotificationV1Controller.DispatchEmailReq("M2", "a@b.com", "hi", "<p>hi</p>"), "t2").getStatusCode());

    StaticListableBeanFactory bf = new StaticListableBeanFactory();
    bf.addBean("sms", (SmsDeliveryPort) r -> new SmsDeliveryPort.DeliveryOutcome("ACCEPTED", "sms-1", "ok"));
    bf.addBean("email", (EmailDeliveryPort) r -> new SmsDeliveryPort.DeliveryOutcome("ACCEPTED", "em-1", "ok"));
    NotificationV1Controller wired = new NotificationV1Controller(
        dispatch, mgmt, bf.getBeanProvider(SmsDeliveryPort.class), bf.getBeanProvider(EmailDeliveryPort.class));

    var smsRes = wired.dispatchSms(
        actor, new NotificationV1Controller.DispatchSmsReq("M1", "13800138000", "T1", Map.of()), "t3");
    assertEquals(HttpStatus.OK, smsRes.getStatusCode());
    assertEquals("sms-1", ((SmsDeliveryPort.DeliveryOutcome) smsRes.getBody().get("data")).providerMessageId());

    var emailRes = wired.dispatchEmail(
        actor, new NotificationV1Controller.DispatchEmailReq("M2", "a@b.com", "hi", "<p>hi</p>"), "t4");
    assertEquals(HttpStatus.OK, emailRes.getStatusCode());
    assertEquals("em-1", ((SmsDeliveryPort.DeliveryOutcome) emailRes.getBody().get("data")).providerMessageId());
  }
}
