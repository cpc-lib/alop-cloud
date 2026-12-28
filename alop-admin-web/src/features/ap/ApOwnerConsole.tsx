import React, { useEffect, useState } from 'react';
import { Alert, App as AntApp, Empty, Table, Tabs, Tag } from 'antd';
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
import { useLeasingFlowStore } from '@/stores/leasingFlowStore';

interface GenericRow {
  id?: number | string;
  supplierId?: number | string;
  supplierNo?: string;
  supplierName?: string;
  supplierType?: string;
  payableNo?: string;
  sourceType?: string;
  sourceId?: number | string;
  payableAmount?: number;
  amount?: number;
  dueDate?: string;
  ownerNo?: string;
  ownerName?: string;
  ownerType?: string;
  status?: string;
}

const AP_SOURCE_LABEL: Record<string, string> = {
  WORK_ORDER_DISPATCH: '维修派单结算',
  SERVICE_CONTRACT: '服务外包合同',
  SALES_COMMISSION: '渠道佣金结算',
};

const AP_STATUS_META: Record<string, { label: string; color: string }> = {
  OPEN: { label: '待审核结算', color: 'processing' },
  APPROVED: { label: '已审核待付', color: 'cyan' },
  PAID: { label: '已结清打款', color: 'green' },
  CLOSED: { label: '已关闭', color: 'default' },
};

function asArray(data: unknown): GenericRow[] {
  if (Array.isArray(data)) return data as GenericRow[];
  if (data && typeof data === 'object' && Array.isArray((data as { items?: unknown[] }).items)) {
    return (data as { items: GenericRow[] }).items;
  }
  return [];
}

export const ApOwnerConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const { focusApPayableId, focusBillLabel } = useLeasingFlowStore();
  const [supplierName, setSupplierName] = useState('BuildCare Engineering Ltd');
  const [supplierType, setSupplierType] = useState('MAINTENANCE');
  const [ownerName, setOwnerName] = useState('Park Property Holdings');
  const [ownerId, setOwnerId] = useState('1');
  const [batchId, setBatchId] = useState('1');

  // AP -> alop-payment withdraw_order bridge
  const [wdRequestId, setWdRequestId] = useState('77');
  const [wdApplicantId, setWdApplicantId] = useState('9001');
  const [wdSourceType, setWdSourceType] = useState<'TECHNICIAN_COMMISSION' | 'OWNER_SETTLEMENT'>('TECHNICIAN_COMMISSION');
  const [wdChannel, setWdChannel] = useState<'WECHAT_TRANSFER' | 'ALIPAY_TRANSFER' | 'BANK_FALLBACK'>('WECHAT_TRANSFER');
  const [wdAmount, setWdAmount] = useState('320');
  const [wdPayeeName, setWdPayeeName] = useState('李师傅');
  const [wdPayeeAccount, setWdPayeeAccount] = useState('');
  const [wdCredentialRef, setWdCredentialRef] = useState('secret://tenant/100/wechat');

  const [suppliers, setSuppliers] = useState<GenericRow[]>([]);
  const [payables, setPayables] = useState<GenericRow[]>([]);
  const [owners, setOwners] = useState<GenericRow[]>([]);
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<OperationResult | null>(null);

  useEffect(() => {
    let cancelled = false;
    Promise.allSettled([apOwnerApi.listPayables(), apOwnerApi.listSuppliers()]).then(([pRes, sRes]) => {
      if (cancelled) return;
      if (pRes.status === 'fulfilled' && pRes.value) setPayables(asArray(pRes.value));
      if (sRes.status === 'fulfilled' && sRes.value) setSuppliers(asArray(sRes.value));
    });
    return () => {
      cancelled = true;
    };
  }, [focusApPayableId]);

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

  const payableCols: ColumnsType<GenericRow> = [
    {
      title: '应付单号',
      key: 'payableNo',
      width: 195,
      render: (_, r) => {
        const matched = focusApPayableId && String(r.id) === String(focusApPayableId);
        return (
          <div style={{ whiteSpace: 'nowrap' }}>
            <div className="alop-mono" style={{ fontWeight: 600 }}>
              {r.payableNo || `#${r.id}`}
              {matched && <Tag color="purple" style={{ marginLeft: 6 }}>工单回写</Tag>}
            </div>
            <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>ID #{r.id ?? '-'}</div>
          </div>
        );
      },
    },
    {
      title: '来源类型',
      key: 'sourceType',
      width: 150,
      render: (_, r) => (
        <span style={{ whiteSpace: 'nowrap' }}>
          {AP_SOURCE_LABEL[r.sourceType || ''] || r.sourceType || '-'}
          {r.sourceId ? ` #${r.sourceId}` : ''}
        </span>
      ),
    },
    {
      title: '应付金额',
      key: 'payableAmount',
      width: 115,
      align: 'right',
      render: (_, r) => (
        <span className="alop-mono" style={{ fontWeight: 700, whiteSpace: 'nowrap' }}>
          ¥{Number(r.payableAmount ?? r.amount ?? 0).toFixed(2)}
        </span>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 105,
      render: (v?: string) => {
        const meta = AP_STATUS_META[v || 'OPEN'] || { label: v || '待处理', color: 'default' };
        return <Tag color={meta.color} style={{ marginInlineEnd: 0, whiteSpace: 'nowrap' }}>{meta.label}</Tag>;
      },
    },
    {
      title: '到期日',
      dataIndex: 'dueDate',
      key: 'dueDate',
      width: 110,
      render: (v?: string) => <span className="alop-mono" style={{ fontSize: 12, whiteSpace: 'nowrap' }}>{v || '-'}</span>,
    },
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

      {focusApPayableId && (
        <Alert
          type="info"
          showIcon
          message={`已从${focusBillLabel || '维修工单'}回写联动定位至 AP 应付单 #${focusApPayableId}，下方应付单据台账已高亮标记。`}
        />
      )}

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

                  <div>
                    <div style={{ fontSize: 13, fontWeight: 600, marginBottom: 8 }}>应付单据台账（AP Payable · 含维修工单回写）</div>
                    <Table<GenericRow>
                      size="middle"
                      rowKey={(r, i) => String(r.id ?? r.payableNo ?? i)}
                      columns={payableCols}
                      dataSource={payables}
                      scroll={{ x: 'max-content' }}
                      pagination={{ pageSize: 6, hideOnSinglePage: true }}
                      locale={{
                        emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无应付单据" />,
                      }}
                    />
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

      <div className="alop-panel">
        <div className="alop-panel-head">
          <div>
            <h2 className="alop-page-h2">应付转真实提现单（alop-ap → alop-payment.withdraw_order）</h2>
            <p className="alop-panel-subtitle">
              严禁跨库直写；按 TENANT_DIRECT credential_ref 隔离将外部师傅工费或业主结算推送至出款审批队列，并接入 T+1 五层对账中心。
            </p>
          </div>
          <Tag color="purple">Real Payout Bridge</Tag>
        </div>
        <div className="alop-form-stack">
          <div className="alop-form-row-3">
            <div className="alop-inline-field">
              <label htmlFor="ap-wd-req-id">付款申请单 ID</label>
              <input id="ap-wd-req-id" value={wdRequestId} onChange={(e) => setWdRequestId(e.target.value)} />
            </div>
            <div className="alop-inline-field">
              <label htmlFor="ap-wd-app-id">收款用户 ID</label>
              <input id="ap-wd-app-id" value={wdApplicantId} onChange={(e) => setWdApplicantId(e.target.value)} />
            </div>
            <div className="alop-inline-field">
              <label htmlFor="ap-wd-amt">出款金额 (CNY)</label>
              <input id="ap-wd-amt" value={wdAmount} onChange={(e) => setWdAmount(e.target.value)} />
            </div>
          </div>
          <div className="alop-form-row-3">
            <div className="alop-inline-field">
              <label htmlFor="ap-wd-src">资金来源</label>
              <select
                id="ap-wd-src"
                value={wdSourceType}
                onChange={(e) => setWdSourceType(e.target.value as 'TECHNICIAN_COMMISSION' | 'OWNER_SETTLEMENT')}
              >
                <option value="TECHNICIAN_COMMISSION">外部师傅佣金</option>
                <option value="OWNER_SETTLEMENT">业主收益结算</option>
              </select>
            </div>
            <div className="alop-inline-field">
              <label htmlFor="ap-wd-ch">真实出款通道</label>
              <select
                id="ap-wd-ch"
                value={wdChannel}
                onChange={(e) => setWdChannel(e.target.value as 'WECHAT_TRANSFER' | 'ALIPAY_TRANSFER' | 'BANK_FALLBACK')}
              >
                <option value="WECHAT_TRANSFER">微信 V3 商家转账</option>
                <option value="ALIPAY_TRANSFER">支付宝单笔转账</option>
                <option value="BANK_FALLBACK">银行卡对公/对私降级</option>
              </select>
            </div>
            <div className="alop-inline-field">
              <label htmlFor="ap-wd-cred">租户 credential_ref</label>
              <input id="ap-wd-cred" value={wdCredentialRef} onChange={(e) => setWdCredentialRef(e.target.value)} />
            </div>
          </div>
          <div className="alop-form-row-2">
            <div className="alop-inline-field">
              <label htmlFor="ap-wd-name">实名收款人姓名</label>
              <input id="ap-wd-name" value={wdPayeeName} onChange={(e) => setWdPayeeName(e.target.value)} />
            </div>
            <div className="alop-inline-field">
              <label htmlFor="ap-wd-acct">收款账号 / OpenID / 银行卡号</label>
              <input
                id="ap-wd-acct"
                value={wdPayeeAccount}
                onChange={(e) => setWdPayeeAccount(e.target.value)}
                placeholder="脱敏留痕，严禁明文入日志"
              />
            </div>
          </div>
          <div className="alop-btn-row">
            <PermissionGuard code="ap:payout:execute">
              <button
                type="button"
                className="alop-action-primary"
                disabled={busy}
                onClick={() =>
                  run(`生成出款单 AP-WD-${wdRequestId}`, () =>
                    apOwnerApi.createWithdrawFromPaymentRequest(Number(wdRequestId), {
                      applicantUserId: Number(wdApplicantId),
                      sourceType: wdSourceType,
                      channel: wdChannel,
                      merchantMode: 'TENANT_DIRECT',
                      credentialRef: wdCredentialRef.trim() || undefined,
                      amount: Number(wdAmount),
                      currency: 'CNY',
                      payeeName: wdPayeeName.trim(),
                      payeeAccount: wdPayeeAccount.trim(),
                    })
                  )
                }
              >
                <CheckCircle size={15} aria-hidden="true" />
                <span>生成真实提现单 (withdraw_order)</span>
              </button>
            </PermissionGuard>
          </div>
        </div>
      </div>

      <PayloadInspector result={result} />
    </section>
  );
};
