import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { App as AntApp, Button, Drawer, Empty, Input, InputNumber, Modal, Space, Table, Tabs, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  CheckCircle,
  Code,
  Graph,
  LockKey,
  PencilSimple,
  PlugsConnected,
  ShieldCheck,
  SlidersHorizontal,
  WarningCircle,
} from '@phosphor-icons/react';
import {
  governanceApi,
  type DubboProviderItem,
  type GovernanceAuditItem,
  type GovernanceSnapshot,
  type SentinelRuleEntry,
  type SentinelRuleGroupItem,
  type ServiceRegistryItem,
} from '@/api/governance';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { PermissionGuard } from '@/permissions/PermissionProvider';

const CATEGORY_META: Record<string, { label: string; color: string }> = {
  GW_FLOW: { label: '网关路由限流', color: 'geekblue' },
  FLOW: { label: '服务 QPS 流控', color: 'cyan' },
  DEGRADE: { label: '熔断降级', color: 'orange' },
};

const formatUtcClock = (iso?: string | null): string => {
  if (!iso) return '—';
  const dt = new Date(iso);
  if (Number.isNaN(dt.getTime())) return iso;
  return dt.toLocaleTimeString('zh-CN', { hour12: false });
};

interface EditRuleTarget {
  dataId: string;
  label: string;
  category: string;
  entry: SentinelRuleEntry;
}

export const GovernanceConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const [loading, setLoading] = useState(false);
  const [snapshot, setSnapshot] = useState<GovernanceSnapshot | null>(null);
  const [auditLogs, setAuditLogs] = useState<GovernanceAuditItem[]>([]);
  const [activeTab, setActiveTab] = useState<string>('topology');
  const [serviceKeyword, setServiceKeyword] = useState('');
  const [onlyMtls, setOnlyMtls] = useState(false);
  const [jsonDrawerRule, setJsonDrawerRule] = useState<SentinelRuleGroupItem | null>(null);

  // Guarded Sentinel rule threshold tuning modal state
  const [editTarget, setEditTarget] = useState<EditRuleTarget | null>(null);
  const [editThreshold, setEditThreshold] = useState<number>(100);
  const [editIntervalSec, setEditIntervalSec] = useState<number>(1);
  const [editBurst, setEditBurst] = useState<number>(20);
  const [editTimeWindowSec, setEditTimeWindowSec] = useState<number>(10);
  const [editMinReq, setEditMinReq] = useState<number>(10);
  const [savingRule, setSavingRule] = useState(false);

  const loadSnapshot = useCallback(
    async (silent = false) => {
      setLoading(true);
      try {
        const [data, logs] = await Promise.all([
          governanceApi.getSnapshot(),
          governanceApi.listAuditLogs(50).catch(() => []),
        ]);
        setSnapshot(data);
        setAuditLogs(Array.isArray(logs) ? logs : []);
        if (!silent) {
          message.success(
            data.nacosReachable
              ? `已刷新治理快照：${data.registeredServiceCount} 个服务在线`
              : 'Nacos 注册中心当前不可达，已降级为空视图',
          );
        }
      } catch (err) {
        if (!silent) {
          message.error(err instanceof Error ? err.message : '加载微服务治理快照失败');
        }
      } finally {
        setLoading(false);
      }
    },
    [message],
  );

  useEffect(() => {
    void loadSnapshot(true);
  }, [loadSnapshot]);

  const openEditModal = (grp: SentinelRuleGroupItem, entry: SentinelRuleEntry) => {
    setEditTarget({
      dataId: grp.dataId,
      label: grp.label,
      category: grp.ruleCategory,
      entry,
    });
    setEditThreshold(entry.threshold);
    setEditIntervalSec(entry.intervalSec || 1);
    setEditBurst(entry.burst || 0);
    setEditTimeWindowSec(entry.timeWindowSec || 10);
    setEditMinReq(entry.minRequestAmount || 10);
  };

  const handleSaveRule = async () => {
    if (!editTarget) return;
    setSavingRule(true);
    try {
      const payload =
        editTarget.category === 'GW_FLOW'
          ? {
              resource: editTarget.entry.resource,
              threshold: editThreshold,
              intervalSec: editIntervalSec,
              burst: editBurst,
            }
          : editTarget.category === 'DEGRADE'
            ? {
                resource: editTarget.entry.resource,
                threshold: editThreshold,
                timeWindowSec: editTimeWindowSec,
                minRequestAmount: editMinReq,
              }
            : {
                resource: editTarget.entry.resource,
                threshold: editThreshold,
              };
      await governanceApi.updateSentinelRule(editTarget.dataId, payload);
      message.success(`已将 ${editTarget.entry.resource} 规则热推至 Nacos 并写入安全审计`);
      setEditTarget(null);
      await loadSnapshot(true);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '更新 Sentinel 规则失败');
    } finally {
      setSavingRule(false);
    }
  };

  const filteredServices = useMemo(() => {
    const list = snapshot?.services ?? [];
    const kw = serviceKeyword.trim().toLowerCase();
    return list.filter((s) => {
      if (onlyMtls && !s.mtlsSecure) return false;
      if (!kw) return true;
      return (
        s.serviceName.toLowerCase().includes(kw) ||
        s.instances.some((i) => `${i.ip}:${i.port}`.toLowerCase().includes(kw))
      );
    });
  }, [snapshot, serviceKeyword, onlyMtls]);

  const serviceColumns: ColumnsType<ServiceRegistryItem> = [
    {
      title: '服务名称',
      dataIndex: 'serviceName',
      width: 210,
      render: (name: string, row) => (
        <Space size={6} style={{ whiteSpace: 'nowrap' }}>
          <span style={{ fontFamily: 'var(--alop-font-mono)', fontWeight: 600 }}>{name}</span>
          {row.mtlsSecure && (
            <Tag color="teal" style={{ marginInlineEnd: 0 }}>
              mTLS
            </Tag>
          )}
        </Space>
      ),
    },
    {
      title: '健康状态',
      key: 'health',
      width: 136,
      render: (_, row) =>
        row.healthyCount > 0 ? (
          <Tag icon={<CheckCircle size={12} />} color="success" style={{ whiteSpace: 'nowrap' }}>
            在线 ({row.healthyCount}/{row.instanceCount})
          </Tag>
        ) : (
          <Tag icon={<WarningCircle size={12} />} color="error" style={{ whiteSpace: 'nowrap' }}>
            无健康实例
          </Tag>
        ),
    },
    {
      title: '实例端点',
      key: 'endpoints',
      render: (_, row) => (
        <Space size={[6, 4]} wrap>
          {row.instances.map((inst) => (
            <code
              key={`${inst.ip}:${inst.port}`}
              style={{
                padding: '2px 7px',
                borderRadius: 5,
                fontSize: 12,
                background: 'var(--alop-surface-subtle)',
                border: '1px solid var(--alop-border)',
                color: inst.healthy ? 'var(--alop-ink)' : 'var(--alop-danger)',
              }}
            >
              {inst.mtlsSecure ? 'https://' : 'http://'}
              {inst.ip}:{inst.port}
            </code>
          ))}
        </Space>
      ),
    },
    {
      title: '通信模式',
      key: 'transport',
      width: 184,
      render: (_, row) =>
        row.mtlsSecure ? (
          <span
            style={{
              color: 'var(--alop-accent-ink)',
              fontSize: 12,
              fontWeight: 500,
              whiteSpace: 'nowrap',
            }}
          >
            HTTPS 双向证书校验
          </span>
        ) : (
          <span
            style={{
              color: 'var(--alop-ink-secondary)',
              fontSize: 12,
              whiteSpace: 'nowrap',
            }}
          >
            HTTP + 强 Token 内部区
          </span>
        ),
    },
  ];

  const dubboColumns: ColumnsType<DubboProviderItem> = [
    {
      title: 'RPC 契约接口',
      dataIndex: 'simpleName',
      width: 260,
      render: (simple: string, row) => (
        <div>
          <div style={{ fontFamily: 'var(--alop-font-mono)', fontWeight: 600, fontSize: 13 }}>
            {simple}
          </div>
          <div
            style={{
              fontFamily: 'var(--alop-font-mono)',
              fontSize: 11,
              color: 'var(--alop-ink-muted)',
              marginTop: 2,
            }}
          >
            {row.interfaceName}
          </div>
        </div>
      ),
    },
    {
      title: '提供方与 Triple 端口',
      key: 'provider',
      width: 248,
      render: (_, row) => (
        <Space size={6} style={{ whiteSpace: 'nowrap' }}>
          <span
            style={{
              fontFamily: 'var(--alop-font-mono)',
              fontSize: 12,
              whiteSpace: 'nowrap',
            }}
          >
            {row.providerService}:{row.triplePort}
          </span>
          <Tag color="blue" style={{ marginInlineEnd: 0, whiteSpace: 'nowrap' }}>
            tri
          </Tag>
        </Space>
      ),
    },
    {
      title: '注册状态',
      key: 'active',
      width: 126,
      render: (_, row) =>
        row.active ? (
          <Tag color="success" style={{ whiteSpace: 'nowrap' }}>
            已注册 ({row.healthyInstances})
          </Tag>
        ) : (
          <Tag color="default" style={{ whiteSpace: 'nowrap' }}>
            未上线
          </Tag>
        ),
    },
    {
      title: '契约版本 / 分组',
      key: 'ver',
      width: 210,
      render: (_, row) => (
        <span style={{ fontFamily: 'var(--alop-font-mono)', fontSize: 12, whiteSpace: 'nowrap' }}>
          {row.version} / {row.group}
        </span>
      ),
    },
    {
      title: '承载业务与安全不变量',
      dataIndex: 'roleSummary',
      render: (text: string) => <span style={{ fontSize: 12.5 }}>{text}</span>,
    },
  ];

  const buildSentinelEntryColumns = (
    grp: SentinelRuleGroupItem,
  ): ColumnsType<SentinelRuleEntry> => [
    {
      title: '受控资源',
      dataIndex: 'resource',
      width: 220,
      render: (res: string) => (
        <span style={{ fontFamily: 'var(--alop-font-mono)', fontWeight: 600, fontSize: 12.5 }}>
          {res}
        </span>
      ),
    },
    {
      title: '规则类型',
      dataIndex: 'ruleType',
      width: 130,
      render: (t: string) => {
        const meta = CATEGORY_META[t] ?? { label: t, color: 'default' };
        return <Tag color={meta.color}>{meta.label}</Tag>;
      },
    },
    {
      title: '限流 / 熔断策略',
      dataIndex: 'detail',
      render: (d: string) => <span style={{ fontSize: 12.5 }}>{d}</span>,
    },
    {
      title: '热调操作',
      key: 'ops',
      width: 110,
      render: (_, entry) => (
        <PermissionGuard code="tenant:role:manage">
          <Button
            size="small"
            icon={<PencilSimple size={13} />}
            onClick={() => openEditModal(grp, entry)}
          >
            调整阈值
          </Button>
        </PermissionGuard>
      ),
    },
  ];

  const auditColumns: ColumnsType<GovernanceAuditItem> = [
    {
      title: '发生时间',
      dataIndex: 'occurredAt',
      width: 170,
      render: (t: string) => (
        <span style={{ fontFamily: 'var(--alop-font-mono)', fontSize: 12, whiteSpace: 'nowrap' }}>
          {t ? t.replace('T', ' ').slice(0, 19) : '—'}
        </span>
      ),
    },
    {
      title: '目标规则集 / 资源',
      dataIndex: 'resourceId',
      width: 270,
      render: (res: string) => (
        <span style={{ fontFamily: 'var(--alop-font-mono)', fontWeight: 600, fontSize: 12 }}>
          {res}
        </span>
      ),
    },
    {
      title: '变更前阈值',
      dataIndex: 'beforeDigest',
      width: 210,
      render: (v: string) => <code style={{ fontSize: 11.5 }}>{v || '—'}</code>,
    },
    {
      title: '变更后阈值',
      dataIndex: 'afterDigest',
      width: 210,
      render: (v: string) => (
        <code style={{ fontSize: 11.5, color: 'var(--alop-accent-ink)' }}>{v || '—'}</code>
      ),
    },
    {
      title: '安全属性',
      key: 'sec',
      width: 120,
      render: (_, row) => (
        <Tag color={row.immutable ? 'teal' : 'default'} style={{ whiteSpace: 'nowrap' }}>
          {row.immutable ? '不可变 SECURITY' : '普通记录'}
        </Tag>
      ),
    },
    {
      title: '操作人 / TraceId',
      key: 'actor',
      render: (_, row) => (
        <span style={{ fontFamily: 'var(--alop-font-mono)', fontSize: 11.5, color: 'var(--alop-ink-muted)' }}>
          #{row.actorId} · {row.traceId ? row.traceId.slice(0, 16) : '—'}
        </span>
      ),
    },
  ];

  const nacosReady = Boolean(snapshot?.nacosReachable);

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<Graph size={20} weight="duotone" />}
        title="微服务治理与流控观测"
        code="Nacos + Sentinel + Dubbo 3 Triple"
        description="实时观测 Nacos 服务拓扑、Dubbo 3 Triple 跨服务 RPC 契约与 Sentinel 动态流控熔断规则，支持管理员受控热调阈值并留痕不可变安全审计。"
        actions={
          <Space size={8}>
            <span style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>
              快照时间 {formatUtcClock(snapshot?.checkedAt)}
            </span>
            <Button
              type="primary"
              icon={<ArrowClockwise size={14} />}
              loading={loading}
              onClick={() => void loadSnapshot(false)}
            >
              刷新拓扑
            </Button>
          </Space>
        }
      />

      {/* Architectural Three-Layer Governance Strip */}
      <section
        aria-label="三层治理链路实时状态"
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fit, minmax(260px, 1fr))',
          gap: 12,
          padding: 16,
          background: 'var(--alop-surface)',
          border: '1px solid var(--alop-border)',
          borderRadius: 'var(--alop-radius-card)',
        }}
      >
        <div
          style={{
            paddingRight: 12,
            borderRight: '1px solid var(--alop-border)',
            display: 'flex',
            flexDirection: 'column',
            gap: 6,
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
            <span style={{ fontWeight: 600, fontSize: 13.5, color: 'var(--alop-ink)' }}>
              <ShieldCheck size={15} style={{ verticalAlign: -2, marginRight: 6, color: 'var(--alop-accent)' }} />
              Nacos 服务注册中心
            </span>
            <Tag color={nacosReady ? 'success' : 'error'} style={{ marginInlineEnd: 0 }}>
              {nacosReady ? '连接正常' : '不可达'}
            </Tag>
          </div>
          <div style={{ fontSize: 22, fontWeight: 700, color: 'var(--alop-ink)', fontFamily: 'var(--alop-font-mono)' }}>
            {snapshot?.registeredServiceCount ?? 0}
            <span style={{ fontSize: 12.5, fontWeight: 400, color: 'var(--alop-ink-muted)', marginLeft: 6 }}>
              服务在线 / {snapshot?.healthyInstanceCount ?? 0} 健康实例
            </span>
          </div>
          <div style={{ fontSize: 12, color: 'var(--alop-ink-secondary)' }}>
            命名空间 <code>{snapshot?.nacosNamespace || 'alop'}</code> · 分组{' '}
            <code>{snapshot?.discoveryGroup || 'ALOP_GROUP'}</code> · mTLS 服务{' '}
            <strong>{snapshot?.mtlsSecuredServiceCount ?? 0}</strong> 个
          </div>
        </div>

        <div
          style={{
            paddingRight: 12,
            borderRight: '1px solid var(--alop-border)',
            display: 'flex',
            flexDirection: 'column',
            gap: 6,
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
            <span style={{ fontWeight: 600, fontSize: 13.5, color: 'var(--alop-ink)' }}>
              <PlugsConnected size={15} style={{ verticalAlign: -2, marginRight: 6, color: 'var(--alop-info)' }} />
              Dubbo 3 Triple 内部 RPC
            </span>
            <Tag color="blue" style={{ marginInlineEnd: 0 }}>
              retries=0
            </Tag>
          </div>
          <div style={{ fontSize: 22, fontWeight: 700, color: 'var(--alop-ink)', fontFamily: 'var(--alop-font-mono)' }}>
            {snapshot?.dubboProviderCount ?? 0} / {snapshot?.dubboProviders.length ?? 18}
            <span style={{ fontSize: 12.5, fontWeight: 400, color: 'var(--alop-ink-muted)', marginLeft: 6 }}>
              核心契约 Provider 在线
            </span>
          </div>
          <div style={{ fontSize: 12, color: 'var(--alop-ink-secondary)' }}>
            HTTP/2 Triple 协议 · 强 Token 验签并剥离 · 资金 UNKNOWN 零盲目重试
          </div>
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
            <span style={{ fontWeight: 600, fontSize: 13.5, color: 'var(--alop-ink)' }}>
              <SlidersHorizontal size={15} style={{ verticalAlign: -2, marginRight: 6, color: 'var(--alop-warn)' }} />
              Sentinel 三层流控与熔断
            </span>
            <Tag color="gold" style={{ marginInlineEnd: 0 }}>
              累计拦截 {snapshot?.gatewaySentinelBlockedTotal ?? 0} 次
            </Tag>
          </div>
          <div style={{ fontSize: 22, fontWeight: 700, color: 'var(--alop-ink)', fontFamily: 'var(--alop-font-mono)' }}>
            {snapshot?.sentinelRuleTotalCount ?? 0}
            <span style={{ fontSize: 12.5, fontWeight: 400, color: 'var(--alop-ink-muted)', marginLeft: 6 }}>
              条生效规则 / {snapshot?.sentinelRuleFileCount ?? 0} 份配置
            </span>
          </div>
          <div style={{ fontSize: 12, color: 'var(--alop-ink-secondary)' }}>
            分组 <code>{snapshot?.sentinelGroup || 'ALOP_SENTINEL_GROUP'}</code> · 零密文白名单热推（429 RATE_LIMITED）
          </div>
        </div>
      </section>

      {/* Main Inspection Tabs */}
      <div className="alop-panel" style={{ padding: '12px 16px 16px' }}>
        <Tabs
          activeKey={activeTab}
          onChange={setActiveTab}
          items={[
            {
              key: 'topology',
              label: `Nacos 服务拓扑 (${snapshot?.registeredServiceCount ?? 0})`,
              children: (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                  <div style={{ display: 'flex', justifyContent: 'space-between', flexWrap: 'wrap', gap: 8 }}>
                    <Space size={8}>
                      <Input.Search
                        allowClear
                        placeholder="按服务名或 IP:端口筛选（如 alop-finance）"
                        style={{ width: 300 }}
                        value={serviceKeyword}
                        onChange={(e) => setServiceKeyword(e.target.value)}
                      />
                      <Button
                        type={onlyMtls ? 'primary' : 'default'}
                        icon={<LockKey size={14} />}
                        onClick={() => setOnlyMtls((v) => !v)}
                      >
                        仅看 mTLS 核心域
                      </Button>
                    </Space>
                    <span style={{ fontSize: 12, color: 'var(--alop-ink-muted)', alignSelf: 'center' }}>
                      Nacos 地址：<code>{snapshot?.nacosServerAddr || 'nacos:8848'}</code>
                    </span>
                  </div>

                  <Table<ServiceRegistryItem>
                    rowKey="serviceName"
                    size="small"
                    loading={loading}
                    columns={serviceColumns}
                    dataSource={filteredServices}
                    scroll={{ x: 'max-content' }}
                    pagination={{ pageSize: 12, showSizeChanger: false }}
                    locale={{
                      emptyText: (
                        <Empty description="暂无已注册服务（请确认 Nacos 已启动且处于 alop 命名空间）" />
                      ),
                    }}
                  />
                </div>
              ),
            },
            {
              key: 'dubbo',
              label: `Dubbo 3 Triple RPC (${snapshot?.dubboProviderCount ?? 0}/${snapshot?.dubboProviders.length ?? 18})`,
              children: (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                  <div
                    style={{
                      padding: '8px 12px',
                      borderRadius: 8,
                      background: 'var(--alop-surface-subtle)',
                      border: '1px solid var(--alop-border)',
                      fontSize: 12.5,
                      color: 'var(--alop-ink-secondary)',
                    }}
                  >
                    所有消费端统一配置 <code>retries=0</code>、<code>register-mode=all</code> 与双模式开关{' '}
                    <code>alop.rpc.enabled</code>；鉴权过滤器强制校验强 Token 与正整数 <code>x-tenant-id</code> 并在验签后立即剥离密钥头。
                  </div>
                  <Table<DubboProviderItem>
                    rowKey={(row) => `${row.interfaceName}:${row.group}:${row.providerService}`}
                    size="small"
                    loading={loading}
                    columns={dubboColumns}
                    dataSource={snapshot?.dubboProviders ?? []}
                    scroll={{ x: 'max-content' }}
                    pagination={false}
                  />
                </div>
              ),
            },
            {
              key: 'sentinel',
              label: `Sentinel 动态规则 (${snapshot?.sentinelRuleTotalCount ?? 0})`,
              children: (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
                  <div
                    style={{
                      padding: '8px 12px',
                      borderRadius: 8,
                      background: 'var(--alop-surface-subtle)',
                      border: '1px solid var(--alop-border)',
                      fontSize: 12.5,
                      color: 'var(--alop-ink-secondary)',
                    }}
                  >
                    Nacos 仅承载 5 份白名单非密文 Sentinel JSON 规则；修改阈值仅向持有 <code>tenant:role:manage</code> 的管理员开放，提交后立即热生效并写入不可变 <code>SECURITY</code> 审计日志。
                  </div>
                  {(snapshot?.sentinelRuleGroups ?? []).map((grp) => {
                    const cat = CATEGORY_META[grp.ruleCategory] ?? {
                      label: grp.ruleCategory,
                      color: 'default',
                    };
                    return (
                      <div
                        key={grp.dataId}
                        style={{
                          border: '1px solid var(--alop-border)',
                          borderRadius: 10,
                          overflow: 'hidden',
                        }}
                      >
                        <div
                          style={{
                            padding: '10px 14px',
                            background: 'var(--alop-surface-subtle)',
                            borderBottom: '1px solid var(--alop-border)',
                            display: 'flex',
                            alignItems: 'center',
                            justifyContent: 'space-between',
                            flexWrap: 'wrap',
                            gap: 8,
                          }}
                        >
                          <Space size={8}>
                            <span style={{ fontWeight: 600, fontSize: 13 }}>{grp.label}</span>
                            <code style={{ fontSize: 12 }}>{grp.dataId}</code>
                            <Tag color={cat.color}>{cat.label}</Tag>
                            {grp.redactedForSecurity ? (
                              <Tag color="error">已触发安全拦截</Tag>
                            ) : grp.loaded ? (
                              <Tag color="success">{grp.ruleCount} 条规则</Tag>
                            ) : (
                              <Tag color="default">未发布</Tag>
                            )}
                          </Space>
                          <Button
                            size="small"
                            icon={<Code size={13} />}
                            onClick={() => setJsonDrawerRule(grp)}
                          >
                            查看 JSON
                          </Button>
                        </div>
                        <Table<SentinelRuleEntry>
                          rowKey={(r) => `${grp.dataId}-${r.resource}-${r.ruleType}`}
                          size="small"
                          columns={buildSentinelEntryColumns(grp)}
                          dataSource={grp.entries}
                          scroll={{ x: 'max-content' }}
                          pagination={false}
                          locale={{ emptyText: '该规则集暂无已发布条目' }}
                        />
                      </div>
                    );
                  })}
                </div>
              ),
            },
            {
              key: 'audits',
              label: `变更审计 (${auditLogs.length})`,
              children: (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                  <div
                    style={{
                      padding: '8px 12px',
                      borderRadius: 8,
                      background: 'var(--alop-surface-subtle)',
                      border: '1px solid var(--alop-border)',
                      fontSize: 12.5,
                      color: 'var(--alop-ink-secondary)',
                    }}
                  >
                    所有通过工作台下发至 Nacos 的 Sentinel 规则阈值调整均自动落库至 <code>alop_infra.audit_log</code>（<code>AuditCategory.SECURITY</code>，只追加、不可篡改删除）。
                  </div>
                  <Table<GovernanceAuditItem>
                    rowKey="id"
                    size="small"
                    loading={loading}
                    columns={auditColumns}
                    dataSource={auditLogs}
                    scroll={{ x: 'max-content' }}
                    pagination={{ pageSize: 10, showSizeChanger: false }}
                    locale={{
                      emptyText: <Empty description="暂无 Sentinel 规则变更审计记录" />,
                    }}
                  />
                </div>
              ),
            },
          ]}
        />
      </div>

      <Drawer
        title={jsonDrawerRule ? `Sentinel 规则原文 — ${jsonDrawerRule.dataId}` : '规则原文'}
        open={Boolean(jsonDrawerRule)}
        onClose={() => setJsonDrawerRule(null)}
        width={560}
      >
        {jsonDrawerRule && (
          <pre
            style={{
              margin: 0,
              padding: 14,
              borderRadius: 8,
              background: 'var(--alop-code-bg)',
              color: 'var(--alop-code-ink)',
              fontFamily: 'var(--alop-font-mono)',
              fontSize: 12,
              overflowX: 'auto',
              lineHeight: 1.55,
            }}
          >
            {jsonDrawerRule.rawJson}
          </pre>
        )}
      </Drawer>

      <Modal
        title={editTarget ? `调整 Sentinel 阈值 — ${editTarget.entry.resource}` : '调整 Sentinel 阈值'}
        open={Boolean(editTarget)}
        onCancel={() => setEditTarget(null)}
        onOk={() => void handleSaveRule()}
        okText="下发至 Nacos 并热生效"
        cancelText="取消"
        confirmLoading={savingRule}
        destroyOnClose
      >
        {editTarget && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 14, paddingTop: 8 }}>
            <div style={{ fontSize: 12.5, color: 'var(--alop-ink-secondary)' }}>
              规则集 <code>{editTarget.dataId}</code> · 目标资源{' '}
              <code>{editTarget.entry.resource}</code>
            </div>

            <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
              <label style={{ fontSize: 12.5, fontWeight: 500 }}>
                {editTarget.category === 'DEGRADE' ? '熔断阈值（慢调用 ms / 异常比例）' : '限流 QPS 阈值'}
              </label>
              <InputNumber
                min={editTarget.category === 'DEGRADE' ? 0.05 : 1}
                max={100000}
                step={editTarget.category === 'DEGRADE' ? 0.1 : 10}
                style={{ width: '100%' }}
                value={editThreshold}
                onChange={(v) => setEditThreshold(Number(v ?? 1))}
              />
            </div>

            {editTarget.category === 'GW_FLOW' && (
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 12 }}>
                <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                  <label style={{ fontSize: 12.5, fontWeight: 500 }}>统计窗口（秒）</label>
                  <InputNumber
                    min={1}
                    max={3600}
                    style={{ width: '100%' }}
                    value={editIntervalSec}
                    onChange={(v) => setEditIntervalSec(Number(v ?? 1))}
                  />
                </div>
                <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                  <label style={{ fontSize: 12.5, fontWeight: 500 }}>突发缓冲（Burst）</label>
                  <InputNumber
                    min={0}
                    max={100000}
                    style={{ width: '100%' }}
                    value={editBurst}
                    onChange={(v) => setEditBurst(Number(v ?? 0))}
                  />
                </div>
              </div>
            )}

            {editTarget.category === 'DEGRADE' && (
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 12 }}>
                <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                  <label style={{ fontSize: 12.5, fontWeight: 500 }}>熔断恢复窗口（秒）</label>
                  <InputNumber
                    min={1}
                    max={3600}
                    style={{ width: '100%' }}
                    value={editTimeWindowSec}
                    onChange={(v) => setEditTimeWindowSec(Number(v ?? 10))}
                  />
                </div>
                <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                  <label style={{ fontSize: 12.5, fontWeight: 500 }}>最小统计样本数</label>
                  <InputNumber
                    min={1}
                    max={100000}
                    style={{ width: '100%' }}
                    value={editMinReq}
                    onChange={(v) => setEditMinReq(Number(v ?? 10))}
                  />
                </div>
              </div>
            )}
          </div>
        )}
      </Modal>
    </div>
  );
};
