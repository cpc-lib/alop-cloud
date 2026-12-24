package com.company.alop.file.interfaces.internal;

import com.company.alop.file.api.dto.FileBindingDto;
import com.company.alop.file.api.dto.FileObjectDto;
import com.company.alop.file.application.assembler.FileDtoAssembler;
import com.company.alop.file.application.service.FileStorageService;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Internal service-to-service metadata and binding lookup endpoints under {@code /internal/v1/files}. */
@RestController
@RequestMapping("/internal/v1/files")
public class FileInternalController {

  private final FileStorageService storageService;

  public FileInternalController(FileStorageService storageService) {
    this.storageService = Objects.requireNonNull(storageService, "storageService must not be null");
  }

  @GetMapping("/{fileId}")
  public ResponseEntity<FileObjectDto> getFile(
      @RequestParam("tenantId") long tenantId,
      @PathVariable("fileId") long fileId) {
    if (tenantId <= 0 || fileId <= 0) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    try {
      return ResponseEntity.ok(FileDtoAssembler.toDto(storageService.findFileForTenant(tenantId, fileId)));
    } catch (BusinessException ex) {
      return ResponseEntity.status(HttpStatus.valueOf(ex.error().httpStatus())).build();
    } catch (SQLException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }
  }

  @GetMapping("/bindings")
  public ResponseEntity<List<FileBindingDto>> listBindings(
      @RequestParam("tenantId") long tenantId,
      @RequestParam("businessType") String businessType,
      @RequestParam("businessId") long businessId) {
    if (tenantId <= 0 || businessId <= 0 || businessType == null || businessType.isBlank()) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    try {
      return ResponseEntity.ok(
          FileDtoAssembler.toBindingDtoList(storageService.listBindings(tenantId, businessType, businessId)));
    } catch (SQLException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }
  }
}
