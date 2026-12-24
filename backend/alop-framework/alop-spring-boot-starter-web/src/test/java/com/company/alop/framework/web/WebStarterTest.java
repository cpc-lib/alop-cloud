package com.company.alop.framework.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WebStarterTest {

    @Test
    void apiResponseFactoriesNormalizeFieldsAndReportSuccess() {
        ApiResponse<String> ok = ApiResponse.ok("payload");
        assertTrue(ok.isSuccess());
        assertEquals(ApiResponse.OK_CODE, ok.code());
        assertEquals(ApiResponse.OK_MESSAGE, ok.message());
        assertEquals("payload", ok.data());
        assertEquals("", ok.traceId());

        ApiResponse<Integer> okWithTrace = ApiResponse.ok(42, " trace-1 ");
        assertTrue(okWithTrace.isSuccess());
        assertEquals("trace-1", okWithTrace.traceId());

        ApiResponse<Object> err = ApiResponse.error(" BAD_REQ ", null, null);
        assertFalse(err.isSuccess());
        assertEquals("BAD_REQ", err.code());
        assertEquals("", err.message());
        assertNull(err.data());
        assertEquals("", err.traceId());

        assertThrows(IllegalArgumentException.class, () -> ApiResponse.error(" ", "msg", "t"));
    }

    @Test
    void globalErrorPayloadCopiesDetailsImmutablyAndValidatesRequiredFields() {
        Instant now = Instant.parse("2026-12-23T05:00:00Z");
        Map<String, Object> details = new HashMap<>();
        details.put("field", "amount");

        GlobalErrorPayload payload = new GlobalErrorPayload(" E400 ", " invalid ", " t1 ", " /api/v1 ", now, details);
        details.put("extra", "mutated");

        assertEquals("E400", payload.code());
        assertEquals("invalid", payload.message());
        assertEquals("t1", payload.traceId());
        assertEquals("/api/v1", payload.path());
        assertEquals(Map.of("field", "amount"), payload.details());
        assertThrows(UnsupportedOperationException.class, () -> payload.details().put("x", "y"));

        GlobalErrorPayload simple = GlobalErrorPayload.of("E500", "boom", "t2", "/x", now);
        assertEquals(Map.of(), simple.details());

        assertThrows(IllegalArgumentException.class, () -> GlobalErrorPayload.of(" ", "msg", "t", "/", now));
        assertThrows(NullPointerException.class, () -> GlobalErrorPayload.of("E1", "msg", "t", "/", null));
    }

    @Test
    void pageRequestComputesOffsetAndEnforcesBounds() {
        PageRequest first = PageRequest.firstPage();
        assertEquals(1, first.pageNumber());
        assertEquals(PageRequest.DEFAULT_PAGE_SIZE, first.pageSize());
        assertEquals(0L, first.offset());

        PageRequest third = PageRequest.of(3, PageRequest.MAX_PAGE_SIZE);
        assertEquals(400L, third.offset());

        assertEquals(0L, PageRequest.of(1, 1).offset());

        assertThrows(IllegalArgumentException.class, () -> PageRequest.of(0, 20));
        assertThrows(IllegalArgumentException.class, () -> PageRequest.of(-1, 20));
        assertThrows(IllegalArgumentException.class, () -> PageRequest.of(1, 0));
        assertThrows(IllegalArgumentException.class, () -> PageRequest.of(1, PageRequest.MAX_PAGE_SIZE + 1));
    }

    @Test
    void pageResponseComputesTotalPagesHasNextAndDefensivelyCopiesItems() {
        List<String> source = new ArrayList<>(List.of("a", "b"));
        PageResponse<String> response = PageResponse.of(source, PageRequest.of(1, 20), 41L);
        source.add("c");

        assertEquals(List.of("a", "b"), response.items());
        assertEquals(3, response.totalPages());
        assertTrue(response.hasNext());
        assertThrows(UnsupportedOperationException.class, () -> response.items().add("z"));

        PageResponse<String> lastPage = PageResponse.of(List.of("z"), PageRequest.of(2, 20), 40L);
        assertEquals(2, lastPage.totalPages());
        assertFalse(lastPage.hasNext());

        PageResponse<String> empty = PageResponse.empty(PageRequest.firstPage());
        assertEquals(List.of(), empty.items());
        assertEquals(0, empty.totalPages());
        assertFalse(empty.hasNext());

        assertThrows(NullPointerException.class, () -> PageResponse.of(List.of(), null, 0L));
        assertThrows(NullPointerException.class, () -> PageResponse.empty(null));
        assertThrows(IllegalArgumentException.class, () -> new PageResponse<>(List.of(), 0, 20, 0L));
        assertThrows(IllegalArgumentException.class, () -> new PageResponse<>(List.of(), 1, 201, 0L));
        assertThrows(IllegalArgumentException.class, () -> new PageResponse<>(List.of(), 1, 20, -1L));
    }
}
