package com.company.alop.search.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TenantSearchIndexServiceTest {

  @Test
  void isolatesSearchResultsStrictlyByTenantId() {
    TenantSearchIndexService svc = new TenantSearchIndexService();
    svc.upsert(new TenantSearchIndexService.SearchDocument(10L, "RESOURCE", 1L, "Tower A Room 101", "office shanghai"));
    svc.upsert(new TenantSearchIndexService.SearchDocument(20L, "RESOURCE", 2L, "Tower A Room 101", "office shanghai"));

    assertEquals(1, svc.search(10L, "RESOURCE", "tower").size());
    assertEquals(1L, svc.search(10L, "RESOURCE", "tower").get(0).docId());
  }
}
