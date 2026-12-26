package cc.ivera.alop.integration.infrastructure.integration;

import cc.ivera.alop.integration.api.enums.IntegrationHealthStatus;
import cc.ivera.alop.integration.api.enums.ProviderStatus;
import cc.ivera.alop.integration.domain.health.ProviderHealthSnapshot;
import cc.ivera.alop.integration.domain.provider.ExternalProvider;
import java.time.Clock;
import java.util.Objects;

/** Derives a {@link ProviderHealthSnapshot} from registered provider lifecycle metadata. */
public class ProviderHealthProbeAdapter {

    private final Clock clock;

    public ProviderHealthProbeAdapter(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public ProviderHealthSnapshot probe(ExternalProvider provider) {
        Objects.requireNonNull(provider, "provider");
        IntegrationHealthStatus status = switch (provider.status()) {
            case ACTIVE -> IntegrationHealthStatus.UP;
            case DEGRADED -> IntegrationHealthStatus.DEGRADED;
            case SUSPENDED, RETIRED -> IntegrationHealthStatus.DOWN;
            case DRAFT -> IntegrationHealthStatus.UNKNOWN;
        };
        return new ProviderHealthSnapshot(
                provider.tenantId(),
                provider.providerCode(),
                status,
                0L,
                "state=" + provider.status().name(),
                clock.instant());
    }
}
