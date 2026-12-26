import { apiRequest } from '@/api/client';

export interface WorkflowTaskView {
  id: number;
  tenantId: number;
  instanceRecordId: number;
  taskKey: string;
  taskName: string;
  assigneeRole: string;
  assigneeId: number | null;
  status: string;
  decision: string | null;
  comment: string | null;
  version: number;
}

export interface HrLeaveRequestView {
  id: number;
  tenantId: number;
  requestNo: string;
  applicantUserId: number;
  leaveType: string;
  startTime: string;
  endTime: string;
  days: number;
  reason: string;
  status: string;
  workflowInstanceId: string | null;
  approverId: number | null;
  rejectReason: string | null;
  version: number;
  createdAt: string;
}

export interface CreateLeaveRequest {
  leaveType: string;
  startTime: string;
  endTime: string;
  days: number;
  reason: string;
}

export function listPendingWorkflowTasks(): Promise<WorkflowTaskView[]> {
  return apiRequest<WorkflowTaskView[]>('/api/admin/v1/workflow/tasks/pending');
}

export function completeWorkflowTask(
  taskId: number,
  decision: 'APPROVED' | 'REJECTED',
  comment: string,
  version: number,
): Promise<unknown> {
  return apiRequest(`/api/admin/v1/workflow/tasks/${taskId}/complete`, {
    method: 'POST',
    body: JSON.stringify({ decision, comment, version }),
  });
}

export function listMyLeaves(limit = 30): Promise<{ items: HrLeaveRequestView[] }> {
  return apiRequest<{ items: HrLeaveRequestView[] }>(`/api/admin/v1/hr/leaves/me?limit=${limit}`);
}

export function listAllLeaves(status?: string, limit = 50): Promise<{ items: HrLeaveRequestView[] }> {
  const qs = status ? `status=${encodeURIComponent(status)}&limit=${limit}` : `limit=${limit}`;
  return apiRequest<{ items: HrLeaveRequestView[] }>(`/api/admin/v1/hr/leaves?${qs}`);
}

export function createLeaveDraft(payload: CreateLeaveRequest): Promise<HrLeaveRequestView> {
  return apiRequest<HrLeaveRequestView>('/api/admin/v1/hr/leaves', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function submitLeave(requestId: number, version: number): Promise<HrLeaveRequestView> {
  return apiRequest<HrLeaveRequestView>(`/api/admin/v1/hr/leaves/${requestId}/submit`, {
    method: 'POST',
    body: JSON.stringify({ version }),
  });
}

export function approveLeave(requestId: number, version: number): Promise<HrLeaveRequestView> {
  return apiRequest<HrLeaveRequestView>(`/api/admin/v1/hr/leaves/${requestId}/approve`, {
    method: 'POST',
    body: JSON.stringify({ version }),
  });
}

export function rejectLeave(requestId: number, version: number, reason: string): Promise<HrLeaveRequestView> {
  return apiRequest<HrLeaveRequestView>(`/api/admin/v1/hr/leaves/${requestId}/reject`, {
    method: 'POST',
    body: JSON.stringify({ version, reason }),
  });
}

export function cancelLeave(requestId: number, version: number): Promise<HrLeaveRequestView> {
  return apiRequest<HrLeaveRequestView>(`/api/admin/v1/hr/leaves/${requestId}/cancel`, {
    method: 'POST',
    body: JSON.stringify({ version }),
  });
}
