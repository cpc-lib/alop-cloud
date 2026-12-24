package com.company.alop.file.domain.model;

import com.company.alop.framework.common.error.ErrorDefinition;

/** Stable domain error codes for the file storage bounded context. */
public final class FileErrors {

  public static final ErrorDefinition INVALID_OBJECT_KEY = new ErrorDefinition(
      "FILE_INVALID_OBJECT_KEY", 400, false, "Object key is invalid or escapes tenant namespace");

  public static final ErrorDefinition INVALID_METADATA = new ErrorDefinition(
      "FILE_INVALID_METADATA", 400, false, "File metadata is missing or invalid");

  public static final ErrorDefinition INVALID_SCAN_TRANSITION = new ErrorDefinition(
      "FILE_INVALID_SCAN_TRANSITION", 409, false, "File virus scan transition is not allowed");

  public static final ErrorDefinition VIRUS_SCAN_REQUIRED = new ErrorDefinition(
      "FILE_VIRUS_SCAN_REQUIRED", 409, false, "File must pass virus scan before download or binding");

  public static final ErrorDefinition FILE_QUARANTINED = new ErrorDefinition(
      "FILE_QUARANTINED", 403, false, "Quarantined file cannot be downloaded or bound");

  public static final ErrorDefinition FILE_NOT_FOUND = new ErrorDefinition(
      "FILE_NOT_FOUND", 404, false, "File object not found for tenant");

  public static final ErrorDefinition FILE_TENANT_MISMATCH = new ErrorDefinition(
      "FILE_TENANT_MISMATCH", 403, false, "Cross-tenant file access is denied");

  public static final ErrorDefinition FILE_SIZE_LIMIT_EXCEEDED = new ErrorDefinition(
      "FILE_SIZE_LIMIT_EXCEEDED", 413, false, "File size exceeds allowed single-file limit");

  private FileErrors() {
  }
}
