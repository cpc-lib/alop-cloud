package com.company.alop.notification.infrastructure.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.company.alop.notification.application.service.EmailDeliveryPort;
import com.company.alop.notification.application.service.SmsDeliveryPort;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NotificationDeliveryAdaptersTest {

  @Test
  void smsAndEmailAdaptersFailClosedAndAcceptValidResponses() {
    var uncfgSms = new HttpSmsDeliveryAdapter("https://sms.example.com/send", "CHANGE_ME", Duration.ofSeconds(2),
        (uri, tok, json, t) -> new HttpSmsDeliveryAdapter.RawResponse(200, "{\"messageId\":\"m1\"}"));
    assertEquals("UNCONFIGURED", uncfgSms.send(new SmsDeliveryPort.SmsSendRequest("MSG-1", "13800138000", "TPL_1", Map.of())).status());

    var sms = new HttpSmsDeliveryAdapter("https://sms.example.com/send", "sms-token", Duration.ofSeconds(2),
        (uri, tok, json, t) -> new HttpSmsDeliveryAdapter.RawResponse(200, "{\"messageId\":\"sms-99\"}"));
    var smsOut = sms.send(new SmsDeliveryPort.SmsSendRequest("MSG-1", "13800138000", "TPL_1", Map.of("code", "1234")));
    assertEquals("ACCEPTED", smsOut.status());
    assertEquals("sms-99", smsOut.providerMessageId());

    var uncfgEmail = new HttpEmailDeliveryAdapter("http://mail.example.com/send", "mail-tok", "no-reply@alop.test", Duration.ofSeconds(2),
        (uri, tok, json, t) -> new HttpEmailDeliveryAdapter.RawResponse(200, "{\"messageId\":\"e1\"}"));
    assertEquals("UNCONFIGURED", uncfgEmail.send(new EmailDeliveryPort.EmailSendRequest("MSG-2", "u@test.com", "hi", "<p>hi</p>")).status());

    var email = new HttpEmailDeliveryAdapter("https://mail.example.com/send", "mail-tok", "no-reply@alop.test", Duration.ofSeconds(2),
        (uri, tok, json, t) -> new HttpEmailDeliveryAdapter.RawResponse(202, "{\"messageId\":\"em-7\"}"));
    var emailOut = email.send(new EmailDeliveryPort.EmailSendRequest("MSG-2", "u@test.com", "hi", "<p>hi</p>"));
    assertEquals("ACCEPTED", emailOut.status());
    assertEquals("em-7", emailOut.providerMessageId());
  }
}
