package com.company.alop.file.application.assembler;

import com.company.alop.file.api.dto.FileBindingDto;
import com.company.alop.file.api.dto.FileObjectDto;
import com.company.alop.file.api.dto.PresignedUrlDto;
import com.company.alop.file.api.enums.FileStatus;
import com.company.alop.file.api.enums.VirusScanStatus;
import com.company.alop.file.application.service.FileStorageService;
import com.company.alop.file.application.service.ObjectStoragePresignPort;
import com.company.alop.file.domain.binding.FileBinding;
import com.company.alop.file.domain.fileobject.FileObject;
import java.util.List;
import java.util.Objects;

/** Converts between domain aggregates, service records, and API DTO contracts. */
public final class FileDtoAssembler {

  private FileDtoAssembler() {
  }

  public static FileObjectDto toDto(FileObject file) {
    Objects.requireNonNull(file, "file must not be null");
    return new FileObjectDto(
        file.id(),
        file.tenantId(),
        file.objectKey().value(),
        file.metadata().bucket(),
        file.metadata().originalName(),
        file.metadata().contentType(),
        file.metadata().sizeBytes(),
        file.metadata().sha256(),
        file.virusScanStatus(),
        file.status(),
        file.version());
  }

  public static FileObjectDto toDto(FileStorageService.FileObjectRecord record) {
    Objects.requireNonNull(record, "record must not be null");
    return new FileObjectDto(
        record.id(),
        record.tenantId(),
        record.objectKey(),
        record.bucket(),
        record.originalName(),
        record.contentType(),
        record.sizeBytes(),
        record.sha256(),
        VirusScanStatus.fromWire(record.virusScanStatus()),
        FileStatus.fromWire(record.status()),
        record.version());
  }

  public static FileBindingDto toDto(FileBinding binding) {
    Objects.requireNonNull(binding, "binding must not be null");
    return new FileBindingDto(
        binding.id(),
        binding.tenantId(),
        binding.fileId(),
        binding.businessType(),
        binding.businessId(),
        binding.tag(),
        binding.boundBy());
  }

  public static FileBindingDto toDto(FileStorageService.FileBindingRecord record) {
    Objects.requireNonNull(record, "record must not be null");
    return new FileBindingDto(
        record.id(),
        record.tenantId(),
        record.fileId(),
        record.businessType(),
        record.businessId(),
        record.tag(),
        record.boundBy());
  }

  public static List<FileBindingDto> toBindingDtoList(List<FileStorageService.FileBindingRecord> records) {
    return records == null ? List.of() : records.stream().map(FileDtoAssembler::toDto).toList();
  }

  public static PresignedUrlDto toDto(ObjectStoragePresignPort.PresignedUrl presigned) {
    Objects.requireNonNull(presigned, "presigned must not be null");
    return new PresignedUrlDto(presigned.method(), presigned.url(), presigned.expiresAt());
  }
}
