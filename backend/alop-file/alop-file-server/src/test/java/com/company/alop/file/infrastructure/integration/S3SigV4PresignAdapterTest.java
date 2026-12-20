package com.company.alop.file.infrastructure.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class S3SigV4PresignAdapterTest {

  @Test
  void generatesDeterministicSigV4UrlsAndRejectsPlaceholdersOrTraversal() {
    Clock clock = Clock.fixed(Instant.parse("2026-12-19T12:00:00Z"), ZoneOffset.UTC);
    var uncfg = new S3SigV4PresignAdapter("http://minio:9000", "us-east-1", "CHANGE_ME", "secret", clock);
    assertEquals(501, assertThrows(BusinessException.class,
        () -> uncfg.presignPut("alop", "t-1/file.pdf", "application/pdf", 300)).error().httpStatus());

    var adapter = new S3SigV4PresignAdapter("http://minio:9000", "us-east-1", "AKIAEXAMPLE", "SECRETEXAMPLE", clock);
    var put = adapter.presignPut("alop", "t-10/uploads/doc 1.pdf", "application/pdf", 300);
    assertEquals("PUT", put.method());
    assertTrue(put.url().startsWith("http://minio:9000/alop/t-10/uploads/doc%201.pdf?"));
    assertTrue(put.url().contains("X-Amz-Algorithm=AWS4-HMAC-SHA256"));
    assertTrue(put.url().contains("X-Amz-Date=20261219T120000Z"));
    assertTrue(put.url().contains("X-Amz-Expires=300"));
    assertTrue(put.url().contains("X-Amz-Signature="));
    assertThrows(IllegalArgumentException.class, () -> adapter.presignGet("alop", "../secret", 300));

    var scannerPending = new HttpVirusScanAdapter("CHANGE_ME", Duration.ofSeconds(2),
        (uri, json, t) -> new HttpVirusScanAdapter.RawResponse(200, "{\"status\":\"CLEAN\"}"));
    assertEquals("PENDING", scannerPending.scanObject("alop", "k", "sha").status());
    var scannerClean = new HttpVirusScanAdapter("http://clamav-proxy:8080/scan", Duration.ofSeconds(2),
        (uri, json, t) -> new HttpVirusScanAdapter.RawResponse(200, "{\"status\":\"CLEAN\",\"detail\":\"ok\"}"));
    assertEquals("CLEAN", scannerClean.scanObject("alop", "k", "sha").status());
  }
}
