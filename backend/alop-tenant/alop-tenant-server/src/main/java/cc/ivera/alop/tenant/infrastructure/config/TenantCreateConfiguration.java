package cc.ivera.alop.tenant.infrastructure.config;

import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.tenant.application.port.TenantProvisioningRequestedPublisher;
import cc.ivera.alop.tenant.application.service.CreateTenantService;
import cc.ivera.alop.tenant.domain.repository.TenantCreateIdempotencyRepository;
import cc.ivera.alop.tenant.domain.repository.TenantPackageRepository;
import cc.ivera.alop.tenant.domain.repository.TenantRepository;
import cc.ivera.alop.tenant.infrastructure.persistence.repository.JdbcTenantCreateIdempotencyRepository;
import cc.ivera.alop.tenant.infrastructure.persistence.repository.JdbcTenantPackageRepository;
import cc.ivera.alop.tenant.infrastructure.persistence.repository.JdbcTenantRepository;
import cc.ivera.alop.tenant.infrastructure.messaging.JdbcTenantProvisioningRequestedPublisher;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class TenantCreateConfiguration {
    private final SnowflakeIdGenerator idGenerator;

    public TenantCreateConfiguration(
            @Value("${alop.tenant.worker-id}") long workerId) {
        this.idGenerator = new SnowflakeIdGenerator(workerId);
    }

    @Bean
    SnowflakeIdGenerator snowflakeIdGenerator() {
        return idGenerator;
    }

    @Bean
    LongSupplier tenantIdGenerator(SnowflakeIdGenerator generator) {
        return generator::nextId;
    }

    @Bean
    LongSupplier idempotencyIdGenerator(SnowflakeIdGenerator generator) {
        return generator::nextId;
    }

    @Bean
    LongSupplier tenantEventIdGenerator(SnowflakeIdGenerator generator) {
        return generator::nextId;
    }

    @Bean
    JdbcOutboxStore outboxStore() {
        return new JdbcOutboxStore();
    }

    @Bean
    JdbcTenantProvisioningRequestedPublisher tenantProvisioningRequestedPublisher(
            JdbcOutboxStore outboxStore,
            @Qualifier("tenantEventIdGenerator") LongSupplier eventIdGenerator,
            InternalEventContext.Provider contextProvider) {
        return new JdbcTenantProvisioningRequestedPublisher(outboxStore, eventIdGenerator,
                contextProvider);
    }

    @Bean
    JdbcTenantRepository tenantRepository(DataSource dataSource) {
        return new JdbcTenantRepository(dataSource);
    }

    @Bean
    JdbcTenantPackageRepository tenantPackageRepository(DataSource dataSource) {
        return new JdbcTenantPackageRepository(dataSource);
    }

    @Bean
    JdbcTenantCreateIdempotencyRepository tenantCreateIdempotencyRepository(DataSource dataSource) {
        return new JdbcTenantCreateIdempotencyRepository(dataSource);
    }

    @Bean
    CreateTenantService createTenantService(DataSource dataSource,
            TenantRepository tenantRepository, TenantPackageRepository tenantPackageRepository,
            TenantCreateIdempotencyRepository idempotencyRepository,
            @Qualifier("tenantIdGenerator") LongSupplier tenantIdGenerator,
            @Qualifier("idempotencyIdGenerator") LongSupplier idempotencyIdGenerator,
            TenantProvisioningRequestedPublisher provisioningPublisher) {
        return new CreateTenantService(dataSource, tenantRepository, tenantPackageRepository,
                idempotencyRepository, tenantIdGenerator, idempotencyIdGenerator, provisioningPublisher);
    }

}
