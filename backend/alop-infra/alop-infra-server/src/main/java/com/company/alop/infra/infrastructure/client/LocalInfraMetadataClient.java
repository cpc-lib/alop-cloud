package com.company.alop.infra.infrastructure.client;

import com.company.alop.infra.api.client.InfraMetadataClient;
import com.company.alop.infra.api.dto.ConfigEntryDto;
import com.company.alop.infra.api.dto.HealthProbeDto;
import com.company.alop.infra.api.dto.IntegrationTaskDto;
import com.company.alop.infra.api.dto.SecretRefDto;
import com.company.alop.infra.api.enums.HealthStatus;
import com.company.alop.infra.application.assembler.InfraDtoAssembler;
import com.company.alop.infra.application.service.SystemInfraService;
import com.company.alop.infra.domain.repository.ConfigRecordRepository;
import com.company.alop.infra.domain.repository.IntegrationTaskRepository;
import com.company.alop.infra.domain.repository.SecretRefRepository;
import java.util.Objects;
import java.util.Optional;

/**
 * In-process {@link InfraMetadataClient} delegating directly to domain repositories
 * and {@link SystemInfraService}.
 */
public class LocalInfraMetadataClient implements InfraMetadataClient {

    private final ConfigRecordRepository configRepository;
    private final SecretRefRepository secretRefRepository;
    private final IntegrationTaskRepository taskRepository;
    private final SystemInfraService systemInfraService;

    public LocalInfraMetadataClient(
            ConfigRecordRepository configRepository,
            SecretRefRepository secretRefRepository,
            IntegrationTaskRepository taskRepository,
            SystemInfraService systemInfraService) {
        this.configRepository = Objects.requireNonNull(configRepository, "configRepository must not be null");
        this.secretRefRepository = Objects.requireNonNull(secretRefRepository, "secretRefRepository must not be null");
        this.taskRepository = Objects.requireNonNull(taskRepository, "taskRepository must not be null");
        this.systemInfraService = Objects.requireNonNull(systemInfraService, "systemInfraService must not be null");
    }

    @Override
    public Optional<ConfigEntryDto> findConfig(long tenantId, String configKey) {
        return configRepository.findByKey(tenantId, configKey).map(InfraDtoAssembler::toDto);
    }

    @Override
    public Optional<SecretRefDto> findSecretRef(long tenantId, String secretKey) {
        return secretRefRepository.findByKey(tenantId, secretKey).map(InfraDtoAssembler::toDto);
    }

    @Override
    public Optional<IntegrationTaskDto> findIntegrationTask(long tenantId, long taskId) {
        return taskRepository.findById(tenantId, taskId).map(InfraDtoAssembler::toDto);
    }

    @Override
    public HealthProbeDto getHealth() {
        SystemInfraService.HealthProbeResult probe = systemInfraService.checkHealth();
        return new HealthProbeDto(
                probe.dbReachable() ? HealthStatus.UP : HealthStatus.DOWN,
                probe.dbReachable(),
                probe.dbLatencyMs(),
                probe.uptimeSeconds(),
                probe.checkedAt());
    }
}
