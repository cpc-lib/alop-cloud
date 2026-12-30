import React, { useState } from 'react';
import { App as AntApp, Empty, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  Bell,
  PauseCircle,
  PlayCircle,
  Plus,
  ShieldWarning,
} from '@phosphor-icons/react';
import { notificationTenantApi } from '@/api/operations';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { PayloadInspector, type OperationResult } from '@/components/PayloadInspector';
import { TenantGeoConfigPanel } from '@/features/notification/TenantGeoConfigPanel';
import { PermissionGuard } from '@/permissions/PermissionProvider';

interface RuleRow {
  id?: number | string;
  ruleCode?: string;
  businessEventType?: string;
  category?: string;
  channels?: string[];
  channelJson?: string;
  status?: string;
}

function parseRuleChannels(row: RuleRow): string[] {
  if (Array.isArray(row.channels)) return row.channels;
  if (typeof row.channelJson === 'string' && row.channelJson.trim()) {
    try {
      const parsed = JSON.parse(row.channelJson);
      if (Array.isArray(parsed)) return parsed.map(String);
    } catch {
      return [];
    }
  }
  return [];
}

const CHANNEL_OPTIONS = [
  { code: 'IN_APP', label: '站内信' },
  { code: 'EMAIL', label: '邮件' },
  { code: 'SMS', label: '短信' },
];

export const NotificationTenantConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const [ruleCode, setRuleCode] = useState('BILL_DUE_REMINDER');
  const [eventType, setEventType] = useState('BILL_ISSUED');
  const [channels, setChannels] = useState<string[]>(['IN_APP', 'EMAIL']);
  const [rules, setRules] = useState<RuleRow[]>([]);

  const [tenantCode, setTenantCode] = useState('gamma');
  const [tenantName, setTenantName] = useState('Gamma Park Group');
  const [tenantId, setTenantId] = useState('101');
  const [reason, setReason] = useState('Admin lifecycle action');

  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<OperationResult | null>(null);

  const toggleChannel = (code: string) => {
    setChannels((prev) =>
      prev.includes(code) ? (prev.length > 1 ? prev.filter((c) => c !== code) : prev) : [...prev, code]
    );
  };

  const run = async (title: string, fn: () => Promise<unknown>) => {
    setBusy(true);
    try {
      const data = await fn();
      message.success(`${title}完成`);
      setResult({
        title: `${title} · 成功`,
        ok: true,
        data,
        timestamp: new Date().toLocaleTimeString('zh-CN', { hour12: false }),
      });
      return data;
    } catch (err) {
      const errMsg = err instanceof Error ? err.message : '操作失败';
      message.error(errMsg);
      setResult({
        title: `${title} · 失败`,
        ok: false,
        error: errMsg,
        timestamp: new Date().toLocaleTimeString('zh-CN', { hour12: false }),
      });
      return null;
    } finally {
      setBusy(false);
    }
  };

  const ruleCols: ColumnsType<RuleRow> = [
    { title: '规则编码', dataIndex: 'ruleCode', key: 'ruleCode', render: (v) => <span className="alop-mono" style={{ fontWeight: 600 }}>{v || '-'}</span> },
    { title: '触发事件', dataIndex: 'businessEventType', key: 'businessEventType', render: (v) => <Tag color="blue">{v || '-'}</Tag> },
    {
      title: '触达通道',
      key: 'channels',
      render: (_, row) => {
        const list = parseRuleChannels(row);
        return list.length > 0 ? list.map((c) => <Tag key={c}>{c}</Tag>) : '-';
      },
    },
    { title: '状态', dataIndex: 'status', key: 'status', render: (v) => <Tag color="green">{v || 'ACTIVE'}</Tag> },
  ];

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<Bell size={20} weight="duotone" />}
        title="通知策略与多租户生命周期"
        code="Notifications & Tenants"
        description="统一编排账单催缴/签约通知路由，并管理平台多租户开通、暂停与恢复操作。"
      />

      <div className="alop-two-col">
        {/* Notification Rule Management */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">业务事件通知规则</h2>
              <p className="alop-panel-subtitle">配置出账、逾期催收、续租提醒等多通道触达策略</p>
            </div>
            <PermissionGuard code="notification:rule:view">
              <button
                type="button"
                disabled={busy}
                onClick={async () => {
                  const data = await run('加载通知规则列表', () => notificationTenantApi.listRules());
                  const arr = Array.isArray(data)
                    ? data
                    : Array.isArray((data as { items?: unknown[] })?.items)
                      ? (data as { items: unknown[] }).items
                      : [];
                  setRules(arr as RuleRow[]);
                }}
              >
                <ArrowClockwise size={14} aria-hidden="true" />
                <span>刷新规则</span>
              </button>
            </PermissionGuard>
          </div>

          <div className="alop-form-stack" style={{ marginBottom: 14 }}>
            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="nt-rule-code">规则编码</label>
                <input
                  id="nt-rule-code"
                  value={ruleCode}
                  onChange={(e) => setRuleCode(e.target.value)}
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="nt-event-type">业务事件</label>
                <select
                  id="nt-event-type"
                  value={eventType}
                  onChange={(e) => setEventType(e.target.value)}
                >
                  <option value="BILL_ISSUED">账单出账 (BILL_ISSUED)</option>
                  <option value="BILL_OVERDUE">逾期催缴 (BILL_OVERDUE)</option>
                  <option value="AGREEMENT_SIGNED">合同签署 (AGREEMENT_SIGNED)</option>
                  <option value="RENEWAL_REMINDER">续租到期提醒 (RENEWAL_REMINDER)</option>
                </select>
              </div>
            </div>

            <div className="alop-inline-field">
              <label>触达渠道（多选）</label>
              <div className="alop-chip-group" role="group" aria-label="通知通道">
                {CHANNEL_OPTIONS.map((ch) => (
                  <button
                    key={ch.code}
                    type="button"
                    className={`alop-chip${channels.includes(ch.code) ? ' is-active' : ''}`}
                    onClick={() => toggleChannel(ch.code)}
                  >
                    {ch.label} ({ch.code})
                  </button>
                ))}
              </div>
            </div>

            <div className="alop-btn-row">
              <PermissionGuard code="notification:rule:manage">
                <button
                  type="button"
                  className="alop-action-primary"
                  disabled={busy}
                  onClick={() =>
                    run('新建通知分发规则', () =>
                      notificationTenantApi.createRule({
                        ruleCode,
                        businessEventType: eventType,
                        category: 'TRANSACTIONAL',
                        recipientStrategy: 'CUSTOMER_PRIMARY',
                        channels,
                        fallbackPolicy: 'NONE',
                        priority: 100,
                        quietHourPolicy: 'DEFAULT',
                      })
                    )
                  }
                >
                  <Plus size={15} weight="bold" aria-hidden="true" />
                  <span>创建通知规则</span>
                </button>
              </PermissionGuard>
            </div>
          </div>

          <Table<RuleRow>
            size="small"
            rowKey={(r, i) => String(r.id ?? r.ruleCode ?? i)}
            columns={ruleCols}
            dataSource={rules}
            pagination={{ pageSize: 4, hideOnSinglePage: true }}
            locale={{
              emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="点击「刷新规则」加载已配置规则" />,
            }}
          />
        </div>

        {/* Platform Tenant Lifecycle */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">平台租户生命周期治理</h2>
              <p className="alop-panel-subtitle">开通企业租户实例、执行租户暂停或恢复路由</p>
            </div>
            <Tag color="orange">Platform Admin</Tag>
          </div>

          <div className="alop-form-stack">
            <div className="alop-callout alop-callout-warn">
              <ShieldWarning size={16} aria-hidden="true" />
              <span>租户开通自动附带幂等键防重；暂停租户将立即阻断其路由写入并记录审计原因。</span>
            </div>

            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="ten-code">新租户编码</label>
                <input
                  id="ten-code"
                  value={tenantCode}
                  onChange={(e) => setTenantCode(e.target.value)}
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="ten-name">新租户名称</label>
                <input
                  id="ten-name"
                  value={tenantName}
                  onChange={(e) => setTenantName(e.target.value)}
                />
              </div>
            </div>

            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="ten-id">目标租户 ID</label>
                <input
                  id="ten-id"
                  value={tenantId}
                  onChange={(e) => setTenantId(e.target.value)}
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="ten-reason">变更审计原因</label>
                <input
                  id="ten-reason"
                  value={reason}
                  onChange={(e) => setReason(e.target.value)}
                />
              </div>
            </div>

            <div className="alop-btn-row">
              <PermissionGuard code="platform:tenant:create">
                <button
                  type="button"
                  className="alop-action-primary"
                  disabled={busy}
                  onClick={() =>
                    run(`开通租户 ${tenantCode}`, () =>
                      notificationTenantApi.createTenant(
                        {
                          tenantCode,
                          tenantName,
                          tenantType: 'ENTERPRISE',
                          packageCode: 'standard',
                          adminUserId: 1001,
                          timezone: 'Asia/Shanghai',
                          currency: 'CNY',
                        },
                        `idem-ten-${Date.now()}`
                      )
                    )
                  }
                >
                  <Plus size={15} weight="bold" aria-hidden="true" />
                  <span>开通新租户</span>
                </button>
              </PermissionGuard>

              <PermissionGuard code="platform:tenant:suspend">
                <button
                  type="button"
                  className="alop-action-danger"
                  disabled={busy}
                  onClick={() =>
                    run(`暂停租户 #${tenantId}`, () =>
                      notificationTenantApi.suspendTenant(Number(tenantId), reason)
                    )
                  }
                >
                  <PauseCircle size={15} aria-hidden="true" />
                  <span>暂停租户</span>
                </button>
                <button
                  type="button"
                  disabled={busy}
                  onClick={() =>
                    run(`恢复租户 #${tenantId}`, () =>
                      notificationTenantApi.resumeTenant(Number(tenantId), reason)
                    )
                  }
                >
                  <PlayCircle size={15} aria-hidden="true" />
                  <span>恢复租户</span>
                </button>
              </PermissionGuard>
            </div>
          </div>
        </div>
      </div>

      <TenantGeoConfigPanel />

      <PayloadInspector result={result} />
    </section>
  );
};
