package com.company.alop.file.api.client;

import com.company.alop.file.api.dto.FileBindingDto;
import com.company.alop.file.api.dto.FileObjectDto;
import com.company.alop.file.api.dto.PresignedUrlDto;
import java.util.List;

/** Cross-service contract for tenant-scoped file metadata lookup, binding listing, and presign requests. */
public interface FileServiceClient {

  FileObjectDto getFile(long tenantId, long fileId);

  List<FileBindingDto> listBindings(long tenantId, String businessType, long businessId);

  PresignedUrlDto presignDownload(long tenantId, long fileId, int expiresSeconds);
}
