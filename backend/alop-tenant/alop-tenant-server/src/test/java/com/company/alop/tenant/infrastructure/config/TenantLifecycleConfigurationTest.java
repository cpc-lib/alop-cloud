package com.company.alop.tenant.infrastructure.config;

import static org.junit.jupiter.api.Assertions.*;

import com.company.alop.framework.common.messaging.InternalEventContextAutoConfiguration;
import com.company.alop.tenant.application.port.TenantAdmissionRepository;
import com.company.alop.tenant.application.port.TenantLifecycleEventPublisher;
import com.company.alop.tenant.application.port.TenantLifecycleRepository;
import com.company.alop.tenant.application.port.TenantTerminationReadinessPort;
import com.company.alop.tenant.application.security.PlatformActor;
import com.company.alop.tenant.application.security.PlatformAuthorizationPort;
import com.company.alop.tenant.application.service.TenantLifecycleService;
import com.company.alop.tenant.domain.tenant.TenantTerminationReadiness;
import com.company.alop.tenant.infrastructure.security.FailClosedTenantTerminationReadinessChecker;
import com.company.alop.tenant.interfaces.internal.TenantAdmissionController;
import com.company.alop.tenant.interfaces.rest.TenantLifecycleV1Controller;
import java.util.Map;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class TenantLifecycleConfigurationTest {
    @Test
    void wiresLifecycleAndAdmissionBeansWithFailClosedReadinessAlongsideCreateConfiguration() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                    "alop.tenant.worker-id", "7",
                    "alop.messaging.internal.service-name", "alop-tenant")));
            context.registerBean(DataSource.class, (Supplier<DataSource>) DriverManagerDataSource::new);
            context.registerBean(PlatformAuthorizationPort.class, () -> (auth, perm) -> new PlatformActor(1L));
            context.register(
                    InternalEventContextAutoConfiguration.class,
                    TenantCreateConfiguration.class,
                    TenantLifecycleConfiguration.class,
                    TenantLifecycleV1Controller.class,
                    TenantAdmissionController.class);
            context.refresh();

            assertNotNull(context.getBean(TenantLifecycleRepository.class));
            assertNotNull(context.getBean(TenantLifecycleEventPublisher.class));
            assertNotNull(context.getBean(TenantLifecycleService.class));
            assertNotNull(context.getBean(TenantAdmissionRepository.class));
            assertNotNull(context.getBean(TenantLifecycleV1Controller.class));
            assertNotNull(context.getBean(TenantAdmissionController.class));
            TenantTerminationReadinessPort readiness = context.getBean(TenantTerminationReadinessPort.class);
            assertInstanceOf(FailClosedTenantTerminationReadinessChecker.class, readiness);
            assertFalse(readiness.check(42L).isReady());
        }
    }

    @Test
    void allowsOverridingDefaultReadinessPortViaConditionalOnMissingBean() {
        TenantTerminationReadinessPort custom = tenantId -> TenantTerminationReadiness.ready();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                    "alop.tenant.worker-id", "7",
                    "alop.messaging.internal.service-name", "alop-tenant")));
            context.registerBean(DataSource.class, (Supplier<DataSource>) DriverManagerDataSource::new);
            context.registerBean(TenantTerminationReadinessPort.class, () -> custom);
            context.register(
                    InternalEventContextAutoConfiguration.class,
                    TenantCreateConfiguration.class,
                    TenantLifecycleConfiguration.class);
            context.refresh();

            assertSame(custom, context.getBean(TenantTerminationReadinessPort.class));
            assertTrue(context.getBean(TenantTerminationReadinessPort.class).check(42L).isReady());
        }
    }
}
