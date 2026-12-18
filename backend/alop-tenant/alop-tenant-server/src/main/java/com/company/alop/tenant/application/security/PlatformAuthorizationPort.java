package com.company.alop.tenant.application.security;

/** Fail-closed port for verifying platform operator permissions via IAM. */
public interface PlatformAuthorizationPort {
    PlatformActor authorize(String authorization, String permissionCode);
}
