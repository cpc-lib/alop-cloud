package com.company.alop.file.infrastructure.client;

import com.company.alop.file.api.client.FileServiceClient;
import com.company.alop.file.api.dto.FileBindingDto;
import com.company.alop.file.api.dto.FileObjectDto;
import com.company.alop.file.api.dto.PresignedUrlDto;
import com.company.alop.file.api.enums.FileStatus;
import com.company.alop.file.api.enums.VirusScanStatus;
import com.company.alop.file.application.assembler.FileDtoAssembler;
import com.company.alop.file.application.service.FileStorageService;
import com.company.alop.file.application.service.ObjectStoragePresignPort;
import com.company.alop.file.domain.model.FileErrors;
import com.company.alop.file.domain.policy.PresignedUrlPolicy;
import com.company.alop.framework.common.error.BusinessException;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

/** Local in-process implementation of {@link FileServiceClient} enforcing tenant scope and virus-scan gates. */
public final class LocalFileServiceClient implements FileServiceClient {

  private final FileStorageService storageService;
  private final ObjectStoragePresignPort presignPort;

  public LocalFileServiceClient(FileStorageService storageService, ObjectStoragePresignPort presignPort) {
    this.storageService = Objects.requireNonNull(storageService, "storageService must not be null");
    this.presignPort = presignPort == null ? ObjectStoragePresignPort.unconfigured() : presignPort;
  }

  @Override
  public FileObjectDto getFile(long tenantId, long fileId) {
    try {
      return FileDtoAssembler.toDto(storageService.findFileForTenant(tenantId, fileId));
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to load file metadata", ex);
    }
  }

  @Override
  public List<FileBindingDto> listBindings(long tenantId, String businessType, long businessId) {
    try {
      return FileDtoAssembler.toBindingDtoList(storageService.listBindings(tenantId, businessType, businessId));
    } catch (SQLException ex) {
      throw new IllegalStateException("Failed to list file bindings", ex);
    }
  }

  @Override
  public PresignedUrlDto presignDownload(long tenantId, long fileId, int expiresSeconds) {
    FileObjectDto file = getFile(tenantId, fileId);
    if (file.status() == FileStatus.QUARANTINED || file.virusScanStatus() == VirusScanStatus.INFECTED) {
      throw new BusinessException(FileErrors.FILE_QUARANTINED);
    }
    if (file.status() != FileStatus.AVAILABLE || file.virusScanStatus() != VirusScanStatus.CLEAN) {
      throw new BusinessException(FileErrors.VIRUS_SCAN_REQUIRED);
    }
    int ttl = PresignedUrlPolicy.clampTtlSeconds(expiresSeconds);
    return FileDtoAssembler.toDto(presignPort.presignGet(file.bucket(), file.objectKey(), ttl));
  }
}
