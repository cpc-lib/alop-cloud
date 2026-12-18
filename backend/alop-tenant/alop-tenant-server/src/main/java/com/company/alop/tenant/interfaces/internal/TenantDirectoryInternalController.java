package com.company.alop.tenant.interfaces.internal;

import com.company.alop.tenant.api.dto.TenantAdmissionError;
import com.company.alop.tenant.api.dto.TenantDirectoryBatchQueryRequest;
import com.company.alop.tenant.api.dto.TenantDirectoryBatchQueryResponse;
import com.company.alop.tenant.api.dto.TenantDirectoryItem;
import com.company.alop.tenant.application.error.TenantCreateErrors;
import com.company.alop.tenant.application.error.TenantLifecycleErrors;
import com.company.alop.tenant.application.port.TenantDirectoryRepository;
import java.sql.SQLException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/tenant/v1/directory")
public class TenantDirectoryInternalController {

  private static final int MAX_BATCH_SIZE = 100;

  private final TenantDirectoryRepository repository;

  public TenantDirectoryInternalController(TenantDirectoryRepository repository) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
  }

  @PostMapping("/batch-query")
  public ResponseEntity<?> batchQuery(@RequestBody(required = false) TenantDirectoryBatchQueryRequest request) {
    if (request == null || request.tenantIds() == null || request.tenantIds().isEmpty()) {
      return ResponseEntity.status(HttpStatus.BAD_REQUEST)
          .body(new TenantAdmissionError(TenantCreateErrors.TENANT_INVALID_REQUEST.code()));
    }
    LinkedHashSet<Long> uniqueIds = new LinkedHashSet<>();
    for (Long id : request.tenantIds()) {
      if (id == null || id <= 0L) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(new TenantAdmissionError(TenantCreateErrors.TENANT_INVALID_REQUEST.code()));
      }
      uniqueIds.add(id);
      if (uniqueIds.size() > MAX_BATCH_SIZE) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(new TenantAdmissionError(TenantCreateErrors.TENANT_INVALID_REQUEST.code()));
      }
    }
    try {
      List<TenantDirectoryItem> items = repository.findByIds(List.copyOf(uniqueIds));
      return ResponseEntity.ok(new TenantDirectoryBatchQueryResponse(items));
    } catch (SQLException | RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(new TenantAdmissionError(TenantLifecycleErrors.TENANT_UNAVAILABLE.code()));
    }
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<TenantAdmissionError> handleUnreadableBody() {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(new TenantAdmissionError(TenantCreateErrors.TENANT_INVALID_REQUEST.code()));
  }
}
