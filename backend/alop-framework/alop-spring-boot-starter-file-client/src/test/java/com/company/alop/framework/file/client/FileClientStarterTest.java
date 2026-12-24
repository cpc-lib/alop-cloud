package com.company.alop.framework.file.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

class FileClientStarterTest {

    @Test
    void fileObjectReferenceTrimsFieldsAndBuildsCanonicalPath() {
        FileObjectReference ref = new FileObjectReference(
                101L,
                " contracts ",
                " 2026/lease.pdf ",
                " lease.pdf ",
                " application/pdf ",
                0L,
                null,
                " private "
        );

        assertEquals(101L, ref.tenantId());
        assertEquals("contracts", ref.bucket());
        assertEquals("2026/lease.pdf", ref.objectKey());
        assertEquals("lease.pdf", ref.fileName());
        assertEquals("application/pdf", ref.contentType());
        assertEquals(0L, ref.sizeBytes());
        assertEquals("", ref.sha256Checksum());
        assertEquals("private", ref.visibility());
        assertEquals("tenant-101/contracts/2026/lease.pdf", ref.canonicalPath());
    }

    @Test
    void fileObjectReferenceRejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () ->
                new FileObjectReference(0L, "bucket", "key", "f.pdf", "application/pdf", 10L, "abc", "private"));
        assertThrows(IllegalArgumentException.class, () ->
                new FileObjectReference(-1L, "bucket", "key", "f.pdf", "application/pdf", 10L, "abc", "private"));
        assertThrows(IllegalArgumentException.class, () ->
                new FileObjectReference(1L, " ", "key", "f.pdf", "application/pdf", 10L, "abc", "private"));
        assertThrows(IllegalArgumentException.class, () ->
                new FileObjectReference(1L, "bucket", null, "f.pdf", "application/pdf", 10L, "abc", "private"));
        assertThrows(IllegalArgumentException.class, () ->
                new FileObjectReference(1L, "bucket", "key", "", "application/pdf", 10L, "abc", "private"));
        assertThrows(IllegalArgumentException.class, () ->
                new FileObjectReference(1L, "bucket", "key", "f.pdf", " ", 10L, "abc", "private"));
        assertThrows(IllegalArgumentException.class, () ->
                new FileObjectReference(1L, "bucket", "key", "f.pdf", "application/pdf", -1L, "abc", "private"));
        assertThrows(IllegalArgumentException.class, () ->
                new FileObjectReference(1L, "bucket", "key", "f.pdf", "application/pdf", 10L, "abc", " "));
    }

    @Test
    void presignedDownloadRequestSupportsFactoriesAndBoundaryDurations() {
        PresignedDownloadRequest request = PresignedDownloadRequest.of(
                7L,
                " docs ",
                " invoices/001.pdf ",
                PresignedDownloadRequest.MAX_EXPIRES_IN
        );

        assertEquals(7L, request.tenantId());
        assertEquals("docs", request.bucket());
        assertEquals("invoices/001.pdf", request.objectKey());
        assertEquals(Duration.ofHours(24), request.expiresIn());
        assertEquals("", request.responseContentDisposition());

        PresignedDownloadRequest minimal = new PresignedDownloadRequest(
                7L, "docs", "invoices/001.pdf", Duration.ofMillis(1), " attachment; filename=\"001.pdf\" ");
        assertEquals("attachment; filename=\"001.pdf\"", minimal.responseContentDisposition());
    }

    @Test
    void presignedDownloadRequestRejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () ->
                PresignedDownloadRequest.of(0L, "bucket", "key", Duration.ofMinutes(5)));
        assertThrows(IllegalArgumentException.class, () ->
                PresignedDownloadRequest.of(1L, " ", "key", Duration.ofMinutes(5)));
        assertThrows(IllegalArgumentException.class, () ->
                PresignedDownloadRequest.of(1L, "bucket", "", Duration.ofMinutes(5)));
        assertThrows(IllegalArgumentException.class, () ->
                PresignedDownloadRequest.of(1L, "bucket", "key", null));
        assertThrows(IllegalArgumentException.class, () ->
                PresignedDownloadRequest.of(1L, "bucket", "key", Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () ->
                PresignedDownloadRequest.of(1L, "bucket", "key", Duration.ofSeconds(-1)));
        assertThrows(IllegalArgumentException.class, () ->
                PresignedDownloadRequest.of(1L, "bucket", "key", PresignedDownloadRequest.MAX_EXPIRES_IN.plusSeconds(1)));
    }

    @Test
    void fileClientPortStubIsolatesMetadataByTenant() {
        FileClientPort port = new StubFileClientPort();
        FileObjectReference t1Ref = new FileObjectReference(
                1L, "docs", "shared-key", "a.pdf", "application/pdf", 128L, "sha-1", "private");
        FileObjectReference t2Ref = new FileObjectReference(
                2L, "docs", "shared-key", "b.pdf", "application/pdf", 256L, "sha-2", "private");

        port.registerMetadata(t1Ref);
        port.registerMetadata(t2Ref);

        assertEquals(Optional.of(t1Ref), port.findMetadata(1L, "shared-key"));
        assertEquals(Optional.of(t2Ref), port.findMetadata(2L, "shared-key"));
        assertEquals(Optional.empty(), port.findMetadata(3L, "shared-key"));

        URI downloadUrl = port.createPresignedDownloadUrl(
                PresignedDownloadRequest.of(1L, "docs", "shared-key", Duration.ofMinutes(15)));
        assertTrue(downloadUrl.toString().contains("tenant-1/docs/shared-key"));

        assertTrue(port.deleteObject(1L, "shared-key"));
        assertFalse(port.deleteObject(1L, "shared-key"));
        assertTrue(port.findMetadata(2L, "shared-key").isPresent());
    }

    private static final class StubFileClientPort implements FileClientPort {
        private final Map<String, FileObjectReference> store = new ConcurrentHashMap<>();

        @Override
        public FileObjectReference registerMetadata(FileObjectReference reference) {
            store.put(key(reference.tenantId(), reference.objectKey()), reference);
            return reference;
        }

        @Override
        public URI createPresignedDownloadUrl(PresignedDownloadRequest request) {
            return URI.create("https://storage.local/tenant-" + request.tenantId()
                    + "/" + request.bucket() + "/" + request.objectKey());
        }

        @Override
        public Optional<FileObjectReference> findMetadata(long tenantId, String objectKey) {
            return Optional.ofNullable(store.get(key(tenantId, objectKey)));
        }

        @Override
        public boolean deleteObject(long tenantId, String objectKey) {
            return store.remove(key(tenantId, objectKey)) != null;
        }

        private static String key(long tenantId, String objectKey) {
            return tenantId + ":" + objectKey;
        }
    }
}
