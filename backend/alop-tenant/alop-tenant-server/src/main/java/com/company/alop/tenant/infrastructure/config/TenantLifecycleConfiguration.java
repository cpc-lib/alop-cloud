package com.company.alop.tenant.infrastructure.config;

import com.company.alop.framework.audit.JdbcAuditLogWriter;
import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.outbox.JdbcOutboxStore;
import com.company.alop.tenant.application.port.TenantAdmissionRepository;
import com.company.alop.tenant.application.port.TenantDirectoryRepository;
import com.company.alop.tenant.application.port.TenantLifecycleEventPublisher;
import com.company.alop.tenant.application.port.TenantLifecycleRepository;
import com.company.alop.tenant.application.port.TenantTerminationReadinessPort;
import com.company.alop.tenant.application.service.TenantLifecycleService;
import com.company.alop.tenant.infrastructure.messaging.JdbcTenantLifecycleEventPublisher;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcSupportSessionRepository;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantAdmissionRepository;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantDirectoryRepository;
import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantLifecycleRepository;
import com.company.alop.tenant.infrastructure.security.CompositeTenantTerminationReadinessChecker;
import com.company.alop.tenant.infrastructure.security.FailClosedTenantTerminationReadinessChecker;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Spring wiring for zero-FOR-UPDATE optimistic-CAS Tenant lifecycle operations. */
@Configuration(proxyBeanMethods = false)
public class TenantLifecycleConfiguration {
    @Bean
    TenantLifecycleRepository tenantLifecycleRepository(DataSource dataSource) {
        return new JdbcTenantLifecycleRepository(dataSource);
    }

    @Bean
    TenantLifecycleEventPublisher tenantLifecycleEventPublisher(
            JdbcOutboxStore outboxStore,
            @Qualifier("tenantEventIdGenerator") LongSupplier eventIdGenerator,
            InternalEventContext.Provider contextProvider) {
        return new JdbcTenantLifecycleEventPublisher(outboxStore, eventIdGenerator, contextProvider);
    }

    @Bean
    @ConditionalOnMissingBean(TenantTerminationReadinessPort.class)
    TenantTerminationReadinessPort tenantTerminationReadinessPort(
            @Value("${alop.tenant.termination.readiness-urls:}") String readinessUrlsCsv,
            @Value("${alop.internal.auth-token:}") String internalAuthToken) {
        List<String> urls = readinessUrlsCsv == null || readinessUrlsCsv.isBlank()
                ? List.of()
                : Arrays.stream(readinessUrlsCsv.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .toList();
        if (urls.isEmpty()) {
            return new FailClosedTenantTerminationReadinessChecker();
        }
        return new CompositeTenantTerminationReadinessChecker(
                urls, internalAuthToken, Duration.ofSeconds(1), Duration.ofSeconds(2));
    }

    @Bean
    JdbcAuditLogWriter tenantAuditLogWriter(@Qualifier("tenantEventIdGenerator") LongSupplier idGenerator) {
        return new JdbcAuditLogWriter(idGenerator);
    }

    @Bean
    TenantLifecycleService tenantLifecycleService(DataSource dataSource,
            TenantLifecycleRepository repository,
            TenantLifecycleEventPublisher eventPublisher,
            TenantTerminationReadinessPort readinessPort,
            JdbcAuditLogWriter tenantAuditLogWriter) {
        return new TenantLifecycleService(dataSource, repository, eventPublisher, readinessPort, tenantAuditLogWriter);
    }

    @Bean
    TenantAdmissionRepository tenantAdmissionRepository(DataSource dataSource) {
        return new JdbcTenantAdmissionRepository(dataSource);
    }

    @Bean
    TenantDirectoryRepository tenantDirectoryRepository(DataSource dataSource) {
        return new JdbcTenantDirectoryRepository(dataSource);
    }

    @Bean
    JdbcSupportSessionRepository supportSessionRepository(
            DataSource dataSource,
            @Qualifier("tenantEventIdGenerator") LongSupplier idGenerator) {
        return new JdbcSupportSessionRepository(dataSource, idGenerator);
    }
}
