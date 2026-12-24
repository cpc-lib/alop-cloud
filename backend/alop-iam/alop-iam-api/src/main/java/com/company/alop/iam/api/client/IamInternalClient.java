package com.company.alop.iam.api.client;

import com.company.alop.iam.api.dto.MembershipVerificationResponse;
import com.company.alop.iam.api.dto.PlatformAuthorizationRequest;
import com.company.alop.iam.api.dto.PlatformAuthorizationResponse;

/**
 * Contract for internal mTLS calls to {@code alop-iam}.
 *
 * <p>Callers verifying tenant memberships or platform permissions must use these internal endpoints
 * rather than querying IAM tables directly.
 */
public interface IamInternalClient {

  /** Invokes {@code POST /internal/iam/v1/membership/verify} using a verified Bearer token. */
  MembershipVerificationResponse verifyMembership(String bearerToken);

  /** Invokes {@code POST /internal/iam/v1/platform/authorize} using a verified Bearer token. */
  PlatformAuthorizationResponse authorizePlatform(
      String bearerToken, PlatformAuthorizationRequest request);
}
