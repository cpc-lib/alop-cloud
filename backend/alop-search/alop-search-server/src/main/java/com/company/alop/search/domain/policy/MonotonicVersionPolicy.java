package com.company.alop.search.domain.policy;

import com.company.alop.search.domain.model.SearchErrorCode;
import com.company.alop.search.domain.model.VersionedSearchDocument;

/**
 * Pure domain policy enforcing monotonic {@code sourceVersion} updates so stale/out-of-order
 * projection events never overwrite newer search documents.
 */
public final class MonotonicVersionPolicy {

  private MonotonicVersionPolicy() {}

  public static boolean shouldApply(long currentVersion, long incomingVersion, boolean requireNewerOrEqual) {
    if (!requireNewerOrEqual) {
      return true;
    }
    return incomingVersion >= currentVersion;
  }

  public static boolean isStrictlyNewer(long currentVersion, long incomingVersion) {
    return incomingVersion > currentVersion;
  }

  public static void assertMonotonic(long currentVersion, long incomingVersion) {
    if (incomingVersion < currentVersion) {
      throw new IllegalStateException(
          SearchErrorCode.STALE_DOCUMENT_VERSION + ": incoming sourceVersion " + incomingVersion
              + " is older than current sourceVersion " + currentVersion);
    }
  }

  public static boolean canOverwrite(VersionedSearchDocument existing, VersionedSearchDocument incoming) {
    if (incoming == null) {
      throw new IllegalArgumentException(SearchErrorCode.INVALID_SEARCH_DOCUMENT + ": incoming must not be null");
    }
    return incoming.canApplyOver(existing);
  }
}
