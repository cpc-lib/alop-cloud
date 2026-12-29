import { apiRequest } from '@/api/client';

export interface ServiceInstanceItem {
  ip: string;
  port: number;
  healthy: boolean;
  enabled: boolean;
  weight: number;
  clusterName: string;
  mtlsSecure: boolean;
}

export interface ServiceRegistryItem {
  serviceName: string;
  groupName: string;
  instanceCount: number;
  healthyCount: number;
  mtlsSecure: boolean;
  instances: ServiceInstanceItem[];
}

export interface DubboProviderItem {
  interfaceName: string;
  simpleName: string;
  providerService: string;
  version: string;
  group: string;
  triplePort: number;
  healthyInstances: number;
  active: boolean;
  roleSummary: string;
}

export interface SentinelRuleEntry {
  resource: string;
  ruleType: string;
  threshold: number;
  intervalSec: number;
  burst: number;
  timeWindowSec: number;
  minRequestAmount: number;
  detail: string;
}

export interface SentinelRuleGroupItem {
  dataId: string;
  groupName: string;
  ruleCategory: string;
  label: string;
  loaded: boolean;
  redactedForSecurity: boolean;
  ruleCount: number;
  entries: SentinelRuleEntry[];
  rawJson: string;
}

export interface UpdateSentinelRuleRequest {
  resource: string;
  threshold: number;
  intervalSec?: number;
  burst?: number;
  timeWindowSec?: number;
  minRequestAmount?: number;
}

export interface GovernanceAuditItem {
  id: number;
  actorId: number;
  action: string;
  resourceId: string;
  beforeDigest: string;
  afterDigest: string;
  traceId: string;
  immutable: boolean;
  occurredAt: string;
}

export interface GovernanceSnapshot {
  checkedAt: string;
  nacosServerAddr: string;
  nacosNamespace: string;
  discoveryGroup: string;
  sentinelGroup: string;
  nacosReachable: boolean;
  nacosStatus: string;
  registeredServiceCount: number;
  healthyInstanceCount: number;
  mtlsSecuredServiceCount: number;
  dubboProviderCount: number;
  sentinelRuleFileCount: number;
  sentinelRuleTotalCount: number;
  gatewaySentinelBlockedTotal: number;
  services: ServiceRegistryItem[];
  dubboProviders: DubboProviderItem[];
  sentinelRuleGroups: SentinelRuleGroupItem[];
}

export const governanceApi = {
  getSnapshot: () =>
    apiRequest<GovernanceSnapshot>('/api/admin/v1/infra/governance/snapshot', {
      method: 'GET',
    }),
  listSentinelRules: (dataId?: string) => {
    const qs = dataId?.trim() ? `?dataId=${encodeURIComponent(dataId.trim())}` : '';
    return apiRequest<SentinelRuleGroupItem[]>(
      `/api/admin/v1/infra/governance/sentinel-rules${qs}`,
      { method: 'GET' },
    );
  },
  updateSentinelRule: (dataId: string, body: UpdateSentinelRuleRequest) =>
    apiRequest<SentinelRuleGroupItem>(
      `/api/admin/v1/infra/governance/sentinel-rules/${encodeURIComponent(dataId)}`,
      {
        method: 'PUT',
        body: JSON.stringify(body),
      },
    ),
  listAuditLogs: (limit = 50) =>
    apiRequest<GovernanceAuditItem[]>(
      `/api/admin/v1/infra/governance/audit-logs?limit=${encodeURIComponent(String(limit))}`,
      { method: 'GET' },
    ),
};
