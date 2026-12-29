package cc.ivera.alop.framework.common.messaging;

import java.util.Objects;
import java.util.Set;

/**
 * Trusted service identity for background event processing, not tenant membership.
 * A provider is created only by trusted framework configuration and then injected
 * into the internal consumer path; HTTP headers and JWT claims are not sources.
 */
public final class InternalEventContext {
    private static final Set<String> ALLOWED_SERVICE_IDENTITIES = Set.of(
            "alop-tenant", "alop-iam", "alop-payment", "alop-finance",
            "alop-agreement", "alop-billing", "alop-notification", "alop-search", "alop-asset", "alop-ap",
            "alop-owner-settlement", "alop-operations", "alop-crm", "alop-invoice");
    private final String serviceName;

    private InternalEventContext(Provider provider) {
        this.serviceName = provider.serviceName;
    }

    public String serviceName() {
        return serviceName;
    }

    public void requireService(String expectedService) {
        Objects.requireNonNull(expectedService, "expectedService");
        if (!ALLOWED_SERVICE_IDENTITIES.contains(expectedService)
                || !serviceName.equals(expectedService)) {
            throw new IllegalArgumentException("Unexpected service identity");
        }
    }

    /** Package-private factory reserved for trusted framework configuration. */
    static Provider provider(String serviceName) {
        return new Provider(serviceName);
    }

    public static final class Provider {
        private final String serviceName;

        private Provider(String serviceName) {
            Objects.requireNonNull(serviceName, "serviceName");
            if (serviceName.isBlank()) {
                throw new IllegalArgumentException("Service identity must not be blank");
            }
            if (!ALLOWED_SERVICE_IDENTITIES.contains(serviceName)) {
                throw new IllegalArgumentException("Unsupported service identity: " + serviceName);
            }
            this.serviceName = serviceName;
        }

        public InternalEventContext context() {
            return new InternalEventContext(this);
        }
    }
}
