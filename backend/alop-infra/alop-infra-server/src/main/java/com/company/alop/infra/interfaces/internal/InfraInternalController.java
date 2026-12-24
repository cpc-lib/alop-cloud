package com.company.alop.infra.interfaces.internal;

import com.company.alop.infra.api.dto.IntegrationTaskDto;
import com.company.alop.infra.application.assembler.InfraDtoAssembler;
import com.company.alop.infra.application.service.SystemInfraService;
import com.company.alop.infra.domain.repository.IntegrationTaskRepository;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal service-to-service read-only endpoints for infrastructure health and integration task lookup.
 */
@RestController
@RequestMapping("/internal/v1/infra")
public class InfraInternalController {

    private final SystemInfraService systemInfraService;
    private final IntegrationTaskRepository taskRepository;

    public InfraInternalController(
            SystemInfraService systemInfraService,
            IntegrationTaskRepository taskRepository) {
        this.systemInfraService = Objects.requireNonNull(systemInfraService, "systemInfraService must not be null");
        this.taskRepository = Objects.requireNonNull(taskRepository, "taskRepository must not be null");
    }

    @GetMapping("/health")
    public ResponseEntity<SystemInfraService.HealthProbeResult> health() {
        return ResponseEntity.ok(systemInfraService.checkHealth());
    }

    @GetMapping("/integration-tasks/{taskId}")
    public ResponseEntity<?> getIntegrationTask(
            @RequestParam("tenantId") long tenantId,
            @PathVariable("taskId") long taskId) {
        Optional<IntegrationTaskDto> dto = taskRepository.findById(tenantId, taskId)
                .map(InfraDtoAssembler::toDto);
        return dto.<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(404)
                        .body(Map.of("code", "INTEGRATION_TASK_NOT_FOUND", "message", "Integration task not found")));
    }
}
