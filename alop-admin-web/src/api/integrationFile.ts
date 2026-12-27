import { apiRequest } from '@/api/client';

export interface IntegrationTaskRecord {
  id: number;
  tenantId: number;
  taskType: string;
  businessType?: string | null;
  businessId?: number | null;
  eventId?: string | null;
  traceId?: string | null;
  status: string;
  retryCount: number;
  lastErrorCode?: string | null;
  lastErrorMessage?: string | null;
  ownerUserId?: number | null;
  manualRequired: boolean;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface AuditLogRecord {
  id: number;
  tenantId: number;
  actorId?: number | null;
  actionCode: string;
  businessType: string;
  businessId: number;
  reason?: string | null;
  traceId?: string | null;
  createdAt?: string | null;
}

export interface FileObjectRecord {
  id: number;
  tenantId: number;
  objectKey: string;
  bucket: string;
  originalName: string;
  contentType: string;
  sizeBytes: number;
  sha256?: string | null;
  virusScanStatus: string;
  status: string;
  version: number;
}

export interface FileBindingRecord {
  id: number;
  tenantId: number;
  fileId: number;
  businessType: string;
  businessId: number;
  tag: string;
  boundBy: number;
  createdAt?: string | null;
}

export interface PresignedUrlResponse {
  fileId: number;
  objectKey: string;
  url: string;
  expiresAt: string;
  configured: boolean;
}

export const integrationApi = {
  listTasks: (status?: string) => {
    const qs = status?.trim() ? `?status=${encodeURIComponent(status.trim())}` : '';
    return apiRequest<IntegrationTaskRecord[]>(`/api/admin/v1/integration/tasks${qs}`, { method: 'GET' });
  },
  retryTask: (taskId: number, reason: string) =>
    apiRequest<IntegrationTaskRecord>(`/api/admin/v1/integration/tasks/${taskId}/retry`, {
      method: 'POST',
      body: JSON.stringify({ reason }),
    }),
  markManualRequired: (taskId: number, errorCode: string, errorMessage: string) =>
    apiRequest<IntegrationTaskRecord>(`/api/admin/v1/integration/tasks/${taskId}/manual-required`, {
      method: 'POST',
      body: JSON.stringify({ errorCode, errorMessage }),
    }),
  resolveTask: (taskId: number, reason: string) =>
    apiRequest<IntegrationTaskRecord>(`/api/admin/v1/integration/tasks/${taskId}/resolve`, {
      method: 'POST',
      body: JSON.stringify({ reason }),
    }),
  cancelTask: (taskId: number, reason: string) =>
    apiRequest<IntegrationTaskRecord>(`/api/admin/v1/integration/tasks/${taskId}/cancel`, {
      method: 'POST',
      body: JSON.stringify({ reason }),
    }),
  createExport: (payload: { taskNo: string; exportType: string; requestJson: string }) =>
    apiRequest('/api/admin/v1/integration/exports', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  createImport: (payload: { taskNo: string; importType: string; sourceFileId: number }) =>
    apiRequest('/api/admin/v1/integration/imports', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  listAudits: (businessType: string, businessId: number) =>
    apiRequest<AuditLogRecord[]>(
      `/api/admin/v1/integration/audits?businessType=${encodeURIComponent(businessType)}&businessId=${businessId}`,
      { method: 'GET' },
    ),
};

export const fileCenterApi = {
  initiate: (payload: {
    bucket: string;
    originalName: string;
    contentType: string;
    sizeBytes: number;
    sha256?: string;
  }) =>
    apiRequest<FileObjectRecord>('/api/admin/v1/files/initiate', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  presignUpload: (fileId: number, contentType?: string) =>
    apiRequest<PresignedUrlResponse>(`/api/admin/v1/files/${fileId}/presign-upload`, {
      method: 'POST',
      body: JSON.stringify(contentType ? { contentType } : {}),
    }),
  complete: (fileId: number, version: number, scanResult = 'CLEAN') =>
    apiRequest<FileObjectRecord>(`/api/admin/v1/files/${fileId}/complete`, {
      method: 'POST',
      body: JSON.stringify({ scanResult, version }),
    }),
  bind: (fileId: number, payload: { businessType: string; businessId: number; tag: string }) =>
    apiRequest<FileBindingRecord>(`/api/admin/v1/files/${fileId}/bind`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  listBindings: (businessType: string, businessId: number) =>
    apiRequest<FileBindingRecord[]>(
      `/api/admin/v1/files/bindings?businessType=${encodeURIComponent(businessType)}&businessId=${businessId}`,
      { method: 'GET' },
    ),
  presignDownload: (fileId: number) =>
    apiRequest<PresignedUrlResponse>(`/api/admin/v1/files/${fileId}/presign-download`, {
      method: 'GET',
    }),
  scan: (fileId: number) =>
    apiRequest<FileObjectRecord>(`/api/admin/v1/files/${fileId}/scan`, { method: 'POST' }),
};
