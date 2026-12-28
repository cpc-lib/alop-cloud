import React, { useState } from 'react';
import { App as AntApp, Empty, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  MagnifyingGlass,
  Plus,
  Wrench,
} from '@phosphor-icons/react';
import { operationsApi } from '@/api/operations';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { PayloadInspector, type OperationResult } from '@/components/PayloadInspector';
import type { TabKey } from '@/config/navigation';
import { WorkOrderBillingDispatchPanel } from '@/features/operations/WorkOrderBillingDispatchPanel';
import { PermissionGuard } from '@/permissions/PermissionProvider';

interface SearchHit {
  id?: string | number;
  docId?: string | number;
  docType?: string;
  title?: string;
  summary?: string;
  score?: number;
}

const WO_TYPES = [
  { code: 'REPAIR', label: '设施报修' },
  { code: 'MAINTENANCE', label: '例行维保' },
  { code: 'INSPECTION', label: '巡检核验' },
  { code: 'CLEANING', label: '保洁服务' },
  { code: 'HANDOVER', label: '收房交割' },
];

const PRIORITIES = [
  { code: 'LOW', label: '低', color: 'default' },
  { code: 'MEDIUM', label: '中', color: 'blue' },
  { code: 'HIGH', label: '高', color: 'orange' },
  { code: 'URGENT', label: '紧急', color: 'red' },
];

interface OperationsConsoleProps {
  onNavigateTab?: (tab: TabKey) => void;
}

export const OperationsConsole: React.FC<OperationsConsoleProps> = ({ onNavigateTab }) => {
  const { message } = AntApp.useApp();
  const [query, setQuery] = useState('');
  const [docType, setDocType] = useState('');
  const [hits, setHits] = useState<SearchHit[]>([]);

  const [workOrderNo, setWorkOrderNo] = useState('WO-2026-001');
  const [woType, setWoType] = useState('REPAIR');
  const [priority, setPriority] = useState('HIGH');
  const [description, setDescription] = useState('Routine HVAC check');

  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<OperationResult | null>(null);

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

  const handleSearch = async () => {
    const data = await run('执行租户全文检索', () =>
      operationsApi.search(query, docType || undefined)
    );
    const arr = Array.isArray(data)
      ? data
      : Array.isArray((data as { items?: unknown[] })?.items)
        ? (data as { items: unknown[] }).items
        : Array.isArray((data as { hits?: unknown[] })?.hits)
          ? (data as { hits: unknown[] }).hits
          : [];
    setHits(arr as SearchHit[]);
  };

  const hitCols: ColumnsType<SearchHit> = [
    {
      title: '文档类型',
      dataIndex: 'docType',
      key: 'docType',
      width: 110,
      render: (v) => <Tag color="cyan">{v || 'DOC'}</Tag>,
    },
    {
      title: '标题 / 摘要',
      key: 'title',
      render: (_, r) => (
        <div>
          <div style={{ fontWeight: 600 }}>{r.title || `#${r.docId ?? r.id ?? '-'}`}</div>
          {r.summary && <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>{r.summary}</div>}
        </div>
      ),
    },
  ];

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<Wrench size={20} weight="duotone" />}
        title="物业运维工单与全文检索"
        code="Operations & Search"
        description="派发维修/巡检/交割 SLA 工单，并通过租户隔离的 ES Read Model 快速检索房源、合同与客户档案。"
      />

      <div className="alop-split-grid">
        {/* Tenant Search */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">租户全文检索 (ES Read Model)</h2>
              <p className="alop-panel-subtitle">检索结果严格按当前租户命名空间隔离</p>
            </div>
          </div>

          <div className="alop-form-stack" style={{ marginBottom: 14 }}>
            <div className="alop-chip-group" role="group" aria-label="文档类型过滤">
              {[
                { code: '', label: '全部类型' },
                { code: 'ASSET', label: '房源资产' },
                { code: 'AGREEMENT', label: '租赁合同' },
                { code: 'CUSTOMER', label: '客户档案' },
              ].map((opt) => (
                <button
                  key={opt.code || 'ALL'}
                  type="button"
                  className={`alop-chip${docType === opt.code ? ' is-active' : ''}`}
                  onClick={() => setDocType(opt.code)}
                >
                  {opt.label}
                </button>
              ))}
            </div>

            <div style={{ display: 'flex', gap: 8 }}>
              <input
                style={{ flex: 1 }}
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="输入房源编号、客户名或合同关键字..."
                aria-label="全文检索关键字"
                onKeyDown={(e) => {
                  if (e.key === 'Enter') handleSearch();
                }}
              />
              <PermissionGuard code="asset:view">
                <button
                  type="button"
                  className="alop-action-primary"
                  disabled={busy}
                  onClick={handleSearch}
                >
                  <MagnifyingGlass size={15} aria-hidden="true" />
                  <span>检索</span>
                </button>
              </PermissionGuard>
            </div>
          </div>

          <Table<SearchHit>
            size="small"
            rowKey={(r, i) => String(r.docId ?? r.id ?? i)}
            columns={hitCols}
            dataSource={hits}
            pagination={{ pageSize: 5, hideOnSinglePage: true }}
            locale={{
              emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="输入关键字并点击检索" />,
            }}
          />
        </div>

        {/* Work Order Creation */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">发起物业运维工单</h2>
              <p className="alop-panel-subtitle">自动挂接租户 SLA 响应时限与档期冲突检查</p>
            </div>
          </div>

          <div className="alop-form-stack">
            <div className="alop-inline-field">
              <label htmlFor="wo-no">工单编号</label>
              <input
                id="wo-no"
                value={workOrderNo}
                onChange={(e) => setWorkOrderNo(e.target.value)}
                placeholder="WO-2026-001"
              />
            </div>

            <div className="alop-inline-field">
              <label>工单类型</label>
              <div className="alop-chip-group" role="group" aria-label="工单类型">
                {WO_TYPES.map((t) => (
                  <button
                    key={t.code}
                    type="button"
                    className={`alop-chip${woType === t.code ? ' is-active' : ''}`}
                    onClick={() => setWoType(t.code)}
                  >
                    {t.label}
                  </button>
                ))}
              </div>
            </div>

            <div className="alop-inline-field">
              <label>紧急程度</label>
              <div className="alop-chip-group" role="group" aria-label="工单优先级">
                {PRIORITIES.map((p) => (
                  <button
                    key={p.code}
                    type="button"
                    className={`alop-chip${priority === p.code ? ' is-active' : ''}`}
                    onClick={() => setPriority(p.code)}
                  >
                    {p.label} ({p.code})
                  </button>
                ))}
              </div>
            </div>

            <div className="alop-inline-field">
              <label htmlFor="wo-desc">故障或任务描述</label>
              <textarea
                id="wo-desc"
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                placeholder="详细描述设备故障、巡检项或交房核验内容"
              />
            </div>

            <PermissionGuard code="asset:edit">
              <button
                type="button"
                className="alop-action-primary"
                disabled={busy}
                onClick={() =>
                  run(`创建工单 ${workOrderNo}`, () =>
                    operationsApi.createWorkOrder({
                      workOrderNo,
                      type: woType,
                      priority,
                      description,
                    })
                  )
                }
              >
                <Plus size={15} weight="bold" aria-hidden="true" />
                <span>派发运维工单</span>
              </button>
            </PermissionGuard>
          </div>
        </div>
      </div>

      <WorkOrderBillingDispatchPanel onNavigateTab={onNavigateTab} />

      <PayloadInspector result={result} />
    </section>
  );
};
