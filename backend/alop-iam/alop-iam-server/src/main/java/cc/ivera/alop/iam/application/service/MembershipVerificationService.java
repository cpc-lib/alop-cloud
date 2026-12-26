package cc.ivera.alop.iam.application.service;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import java.sql.SQLException;
import java.util.Objects;

/** Application service bridging Gateway verification requests to IAM JWT + live membership verification. */
public final class MembershipVerificationService implements MembershipVerificationPort {
    private final JwtMembershipAuthenticator authenticator;

    public MembershipVerificationService(JwtMembershipAuthenticator authenticator) {
        this.authenticator = Objects.requireNonNull(authenticator, "authenticator");
    }

    @Override
    public TenantContext verify(String accessToken, long selectedTenantId) throws SQLException {
        return authenticator.authenticate(accessToken, selectedTenantId);
    }
}
