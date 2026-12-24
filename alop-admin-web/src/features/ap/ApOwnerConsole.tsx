import React, { useState } from 'react';
import { Empty, Table, Tabs, Tag, message } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  Calculator,
  CheckCircle,
  Handshake,
  Plus,
} from '@phosphor-icons/react';
import { apOwnerApi } from '@/api/finance';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { PayloadInspector, type OperationResult } from '@/components/PayloadInspector';
import { PermissionGuard } from '@/permissions/PermissionProvider';

interface GenericRow {
  id?: number | string;
  supplierNo?: string;
  supplierName?: string;
  supplierType?: string;
  payableNo?: string;
  amount?: number;
  ownerNo?: string;
  ownerName?: string;
  ownerType?: string;
  status?: string;
}

function asArray(data: unknown): GenericRow[] {
  if (Array.isArray(data)) return data as GenericRow[];
  if (data && typeof data === 'object' && Array.isArray((data as { items?: unknown[] }).items)) {
    return (data as { items: GenericRow[] }).items;
  }
  return [];
}

export const ApOwnerConsole: React.FC = () => {
  const [supplierName, setSupplierName] = useState('BuildCare Engineering Ltd');
  const [supplierType, setSupplierType] = useState('MAINTENANCE');
  const [ownerName, setOwnerName] = useState('Park Property Holdings');
  const [ownerId, setOwnerId] = useState('1');
  const [batchId, setBatchId] = useState('1');

  const [suppliers, setSuppliers] = useState<GenericRow[]>([]);
  const [payables, setPayables] = useState<GenericRow[]>([]);
  const [owners, setOwners] = useState<GenericRow[]>([]);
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

  const supplierCols: ColumnsType<GenericRow> = [
    { title: '供应商编码', dataIndex: 'supplierNo', key: 'supplierNo', render: (v) => <span className="alop-mono">{v || '-'}</span> },
    { title: '供应商名称', dataIndex: 'supplierName', key: 'supplierName', render: (v) => <strong>{v || '-'}</strong> },
    { title: '类型', dataIndex: 'supplierType', key: 'supplierType', render: (v) => <Tag>{v || '-'}</Tag> },
    { title: '状态', dataIndex: 'status', key: 'status', render: (v) => <Tag color="green">{v || 'ACTIVE'}</Tag> },
  ];

  const ownerCols: ColumnsType<GenericRow> = [
    { title: '业主 ID', dataIndex: 'id', key: 'id', width: 90, render: (v) => <span className="alop-mono">#{v ?? '-'}</span> },
    { title: '业主编码', dataIndex: 'ownerNo', key: 'ownerNo', render: (v) => <span className="alop-mono">{v || '-'}</span> },
    { title: '业主名称', dataIndex: 'ownerName', key: 'ownerName', render: (v) => <strong>{v || '-'}</strong> },
    { title: '主体类型', dataIndex: 'ownerType', key: 'ownerType', render: (v) => <Tag color="blue">{v || 'CORPORATE'}</Tag> },
  ];

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<Handshake size={20} weight="duotone" />}
        title="应付供应商与业主结算"
        code="AP & Owner Settlement"
        description="管理物业维修供应商档案、应付单据与托管业主周期收益结算批次审批。"
      />

      <div className="alop-metrics-bar">
        <div className="alop-metric-cell">
          <span className="alop-metric-label">已加载供应商</span>
          <span className="alop-metric-value">{suppliers.length}</span>
          <span className="alop-metric-note">维保/保洁/工程合作方</span>
        </div>
        <div className="alop-metric-cell">
          <span className="alop-metric-label">应付账款单据</span>
          <span className="alop-metric-value">{payables.length}</span>
          <span className="alop-metric-note">AP Payable 应付追踪</span>
        </div>
        <div className="alop-metric-cell">
          <span className="alop-metric-label">产权业主档案</span>
          <span className="alop-metric-value">{owners.length}</span>
          <span className="alop-metric-note">托管及分成结算对象</span>
        </div>
        <div className="alop-metric-cell">
          <span className="alop-metric-label">当前结算批次</span>
          <span className="alop-metric-value alop-mono">#{batchId}</span>
          <span className="alop-metric-note">对应业主 #{ownerId}</span>
        </div>
      </div>

      <div className="alop-panel">
        <Tabs
          defaultActiveKey="ap"
          items={[
            {
              key: 'ap',
              label: '供应商与应付 (AP)',
              children: (
                <div className="alop-form-stack" style={{ gap: 16 }}>
                  <div className="alop-form-row-2">
                    <div className="alop-inline-field">
                      <label htmlFor="ap-sup-name">供应商名称</label>
                      <input
                        id="ap-sup-name"
                        value={supplierName}
                        onChange={(e) => setSupplierName(e.target.value)}
                      />
                    </div>
                    <div className="alop-inline-field">
                      <label htmlFor="ap-sup-type">服务类别</label>
                      <select
                        id="ap-sup-type"
                        value={supplierType}
                        onChange={(e) => setSupplierType(e.target.value)}
                      >
                        <option value="MAINTENANCE">工程维保 (MAINTENANCE)</option>
                        <option value="CLEANING">保洁服务 (CLEANING)</option>
                        <option value="SECURITY">安保服务 (SECURITY)</option>
                      </select>
                    </div>
                  </div>

                  <div className="alop-btn-row">
                    <PermissionGuard code="ap:supplier:manage">
                      <button
                        type="button"
                        className="alop-action-primary"
                        disabled={busy}
                        onClick={() =>
                          run('新建供应商档案', () =>
                            apOwnerApi.createSupplier({
                              supplierNo: `SUP-${Date.now()}`,
                              supplierName,
                              supplierType,
                              taxNo: '91310000MA1K9999X',
                              bankName: 'Bank of China',
                              bankAccountToken: 'tok_sup_demo',
                            })
                          )
                        }
                      >
                        <Plus size={15} weight="bold" aria-hidden="true" />
                        <span>新建供应商</span>
                      </button>
                    </PermissionGuard>
                    <PermissionGuard code="ap:supplier:view">
                      <button
                        type="button"
                        disabled={busy}
                        onClick={async () => {
                          const data = await run('加载供应商列表', () => apOwnerApi.listSuppliers());
                          if (data) setSuppliers(asArray(data));
                        }}
                      >
                        <ArrowClockwise size={14} aria-hidden="true" />
                        <span>查询供应商</span>
                      </button>
                    </PermissionGuard>
                    <PermissionGuard code="ap:payable:view">
                      <button
                        type="button"
                        disabled={busy}
                        onClick={async () => {
                          const data = await run('加载应付单据', () => apOwnerApi.listPayables());
                          if (data) setPayables(asArray(data));
                        }}
                      >
                        <span>查询应付单据</span>
                      </button>
                    </PermissionGuard>
                  </div>

                  <Table<GenericRow>
                    size="middle"
                    rowKey={(r, i) => String(r.id ?? r.supplierNo ?? i)}
                    columns={supplierCols}
                    dataSource={suppliers}
                    pagination={{ pageSize: 5, hideOnSinglePage: true }}
                    locale={{
                      emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="点击「查询供应商」加载台账" />,
                    }}
                  />
                </div>
              ),
            },
            {
              key: 'owner',
              label: '业主档案与周期结算',
              children: (
                <div className="alop-form-stack" style={{ gap: 16 }}>
                  <div className="alop-form-row-3">
                    <div className="alop-inline-field">
                      <label htmlFor="own-name">业主名称</label>
                      <input
                        id="own-name"
                        value={ownerName}
                        onChange={(e) => setOwnerName(e.target.value)}
                      />
                    </div>
                    <div className="alop-inline-field">
                      <label htmlFor="own-id">结算业主 ID</label>
                      <input
                        id="own-id"
                        value={ownerId}
                        onChange={(e) => setOwnerId(e.target.value)}
                      />
                    </div>
                    <div className="alop-inline-field">
                      <label htmlFor="own-batch">结算批次 ID</label>
                      <input
                        id="own-batch"
                        value={batchId}
                        onChange={(e) => setBatchId(e.target.value)}
                      />
                    </div>
                  </div>

                  <div className="alop-btn-row">
                    <PermissionGuard code="owner:manage">
                      <button
                        type="button"
                        className="alop-action-primary"
                        disabled={busy}
                        onClick={() =>
                          run('新建业主档案', async () => {
                            const r = (await apOwnerApi.createOwner({
                              ownerNo: `OWN-${Date.now()}`,
                              ownerType: 'CORPORATE',
                              ownerName,
                              taxNo: '91310000MA1OWN88X',
                            })) as { id?: number | string };
                            if (r?.id !== undefined) setOwnerId(String(r.id));
                            return r;
                          })
                        }
                      >
                        <Plus size={15} weight="bold" aria-hidden="true" />
                        <span>新建业主</span>
                      </button>
                    </PermissionGuard>
                    <PermissionGuard code="owner:view">
                      <button
                        type="button"
                        disabled={busy}
                        onClick={async () => {
                          const data = await run('加载业主列表', () => apOwnerApi.listOwners());
                          if (data) setOwners(asArray(data));
                        }}
                      >
                        <ArrowClockwise size={14} aria-hidden="true" />
                        <span>查询业主</span>
                      </button>
                    </PermissionGuard>
                    <PermissionGuard code="owner:settlement:calculate">
                      <button
                        type="button"
                        className="alop-action-info"
                        disabled={busy}
                        onClick={() =>
                          run('试算业主结算单', async () => {
                            const r = (await apOwnerApi.createSettlement({
                              batchNo: `SET-${Date.now()}`,
                              ownerId: Number(ownerId),
                              periodStart: '2026-12-01',
                              periodEnd: '2026-12-31',
                              grossAmount: 10000,
                              deductionAmount: 1200,
                              currency: 'CNY',
                            })) as { id?: number | string };
                            if (r?.id !== undefined) setBatchId(String(r.id));
                            return r;
                          })
                        }
                      >
                        <Calculator size={15} aria-hidden="true" />
                        <span>生成结算批次</span>
                      </button>
                    </PermissionGuard>
                    <PermissionGuard code="owner:settlement:approve">
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() =>
                          run(`审批结算批次 #${batchId}`, () =>
                            apOwnerApi.approveSettlement(Number(batchId), 0)
                          )
                        }
                      >
                        <CheckCircle size={15} aria-hidden="true" />
                        <span>审批批次</span>
                      </button>
                    </PermissionGuard>
                  </div>

                  <Table<GenericRow>
                    size="middle"
                    rowKey={(r, i) => String(r.id ?? r.ownerNo ?? i)}
                    columns={ownerCols}
                    dataSource={owners}
                    pagination={{ pageSize: 5, hideOnSinglePage: true }}
                    locale={{
                      emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="点击「查询业主」加载台账" />,
                    }}
                  />
                </div>
              ),
            },
          ]}
        />
      </div>

      <PayloadInspector result={result} />
    </section>
  );
};
