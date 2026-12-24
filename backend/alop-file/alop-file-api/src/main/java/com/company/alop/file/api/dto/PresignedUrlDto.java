package com.company.alop.file.api.dto;

import java.time.Instant;

/** Presigned object storage URL contract returned to callers. */
public record PresignedUrlDto(String method, String url, Instant expiresAt) {}
