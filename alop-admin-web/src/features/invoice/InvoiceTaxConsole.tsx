import React, { useCallback, useEffect, useState } from 'react';
import { App as AntApp, Empty, Modal, Popconfirm, Select, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  Calculator,
  CheckCircle,
  CloudArrowDown,
  DownloadSimple,
  FileText,
  Info,
  Invoice,
  LinkSimple,
  Plus,
  Prohibit,
  Stamp,
} from '@phosphor-icons/react';
import {
  invoiceTaxApi,
  type InvoiceAdminItem,
  type InvoiceApplicationAdminItem,
} from '@/api/finance';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { PayloadInspector, type OperationResult } from '@/components/PayloadInspector';
import { PermissionGuard } from '@/permissions/PermissionProvider';

interface TaxRuleRow {
  id?: number | string;
  ruleId?: number | string;
  jurisdictionCode?: string;
  taxCategoryCode?: string;
  taxMode?: string;
  taxRate?: number;
  status?: string;
  version?: number;
}

const TAX_CATEGORY_OPTIONS = [
  { value: 'LEASE_SERVICE', label: '租赁服务' },
  { value: 'PROPERTY_FEE', label: '物业管理' },
  { value: 'PARKING_FEE', label: '停车位租赁' },
  { value: 'UTILITY_WATER', label: '水费代收' },
  { value: 'UTILITY_ELECTRIC', label: '电费代收' },
  { value: 'REPAIR_SERVICE', label: '工程维修' },
];

const TAX_CATEGORY_LABEL: Record<string, string> = {
  LEASE_SERVICE: '租赁服务',
  RENT_VAT: '房屋租赁增值税',
  PROPERTY_FEE: '物业管理',
  PROPERTY_MANAGEMENT_FEE: '物业管理服务',
  PARKING_FEE: '停车位租赁',
  UTILITY_WATER: '水费代收',
  UTILITY_ELECTRIC: '电费代收',
  REPAIR_SERVICE: '工程维修',
};

const INVOICE_TYPE_LABEL: Record<string, string> = {
  VAT_SPECIAL: '增值税专票',
  VAT_SPECIAL_E: '数电增值税专票',
  VAT_NORMAL: '增值税普票',
  VAT_NORMAL_E: '数电增值税普票',
};

const APP_STATUS_META: Record<string, { label: string; color: string }> = {
  DRAFT: { label: '草稿', color: 'default' },
  SUBMITTED: { label: '待开具', color: 'processing' },
  APPROVED: { label: '已审核待开', color: 'cyan' },
  ISSUING: { label: '开票中', color: 'blue' },
  ISSUED: { label: '已开蓝票', color: 'green' },
  REJECTED: { label: '已驳回', color: 'red' },
  FAILED: { label: '开票失败', color: 'red' },
  UNKNOWN: { label: '状态待核查', color: 'orange' },
};

const INVOICE_STATUS_META: Record<string, { label: string; color: string }> = {
  ISSUED: { label: '已开具', color: 'green' },
  RED_FLUSHED: { label: '已红冲', color: 'volcano' },
  PENDING: { label: '开票中', color: 'processing' },
  FAILED: { label: '失败', color: 'red' },
};

const TAX_STATUS_LABEL: Record<string, { label: string; color: string }> = {
  PUBLISHED: { label: '已发布生效', color: 'green' },
  ACTIVE: { label: '已生效', color: 'green' },
  DRAFT: { label: '草稿', color: 'blue' },
  ARCHIVED: { label: '已归档', color: 'default' },
};

function formatDateTime(raw?: string | null): string {
  if (!raw) return '-';
  return raw.replace('T', ' ').slice(0, 16);
}

export const InvoiceTaxConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const [customerId, setCustomerId] = useState('1001');
  const [invoiceTitle, setInvoiceTitle] = useState('星辰科技有限公司');
  const [invoiceType, setInvoiceType] = useState<'VAT_SPECIAL' | 'VAT_NORMAL'>('VAT_SPECIAL');
  const [amount, setAmount] = useState('5520');

  const [taxCategoryCode, setTaxCategoryCode] = useState('LEASE_SERVICE');
  const [taxRate, setTaxRate] = useState('0.09');
  const [taxRuleId, setTaxRuleId] = useState('7101');

  const [applications, setApplications] = useState<InvoiceApplicationAdminItem[]>([]);
  const [appStatusFilter, setAppStatusFilter] = useState<string>('');
  const [loadingApps, setLoadingApps] = useState(false);

  const [invoices, setInvoices] = useState<InvoiceAdminItem[]>([]);
  const [loadingInvoices, setLoadingInvoices] = useState(false);

  const [taxRules, setTaxRules] = useState<TaxRuleRow[]>([]);
  const [loadingRules, setLoadingRules] = useState(false);

  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<OperationResult | null>(null);

  const [syncTarget, setSyncTarget] = useState<InvoiceAdminItem | null>(null);
  const [syncSerialNo, setSyncSerialNo] = useState('');
  const [syncPdfUrl, setSyncPdfUrl] = useState('');
  const [syncOfdUrl, setSyncOfdUrl] = useState('');
  const [syncXmlUrl, setSyncXmlUrl] = useState('');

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

  const loadApplicationsSilent = useCallback(async (statusOverride?: string) => {
    setLoadingApps(true);
    try {
      const res = await invoiceTaxApi.listApplications(statusOverride ?? appStatusFilter);
      setApplications(Array.isArray(res?.items) ? res.items : []);
    } catch {
      // silent initial load
    } finally {
      setLoadingApps(false);
    }
  }, [appStatusFilter]);

  const loadInvoicesSilent = useCallback(async () => {
    setLoadingInvoices(true);
    try {
      const res = await invoiceTaxApi.listInvoices();
      setInvoices(Array.isArray(res?.items) ? res.items : []);
    } catch {
      // silent initial load
    } finally {
      setLoadingInvoices(false);
    }
  }, []);

  const loadRulesSilent = useCallback(async () => {
    setLoadingRules(true);
    try {
      const data = await invoiceTaxApi.listTaxRules();
      const arr = Array.isArray(data)
        ? data
        : Array.isArray((data as { items?: unknown[] })?.items)
          ? (data as { items: unknown[] }).items
          : [];
      setTaxRules(arr as TaxRuleRow[]);
    } catch {
      // Initial silent auto-load should not spam error toasts if user lacks tax:rule:view
    } finally {
      setLoadingRules(false);
    }
  }, []);

  useEffect(() => {
    void loadApplicationsSilent();
    void loadInvoicesSilent();
    void loadRulesSilent();
  }, [loadApplicationsSilent, loadInvoicesSilent, loadRulesSilent]);

  const handleIssueBlue = async (row: InvoiceApplicationAdminItem) => {
    const rate = Number(taxRate);
    const validRate = Number.isFinite(rate) && rate >= 0 && rate < 1 ? rate : undefined;
    await run(`开具电子蓝票 (${row.applicationNo})`, async () => {
      const res = await invoiceTaxApi.issueBlueInvoice(row.id, {
        version: row.version,
        provider: 'MOCK_NUONUO',
        taxRate: validRate,
      });
      await Promise.all([loadApplicationsSilent(), loadInvoicesSilent()]);
      return res;
    });
  };

  const handleRedFlush = async (row: InvoiceAdminItem) => {
    const redNo = `RED-${row.invoiceNo}-${Date.now().toString().slice(-4)}`;
    await run(`发票红冲 (${row.invoiceNo})`, async () => {
      const res = await invoiceTaxApi.redFlush(row.id, redNo, row.version);
      await loadInvoicesSilent();
      return res;
    });
  };

  const handleDownloadPdf = async (row: InvoiceAdminItem) => {
    await run(`下载电子发票 PDF (${row.invoiceNo})`, () =>
      invoiceTaxApi.downloadInvoicePdf(row.id, row.invoiceNo)
    );
  };

  const openSyncModal = (row: InvoiceAdminItem) => {
    setSyncTarget(row);
    setSyncSerialNo(row.providerSerialNo ?? '');
    setSyncPdfUrl(row.pdfUrl ?? '');
    setSyncOfdUrl(row.ofdUrl ?? '');
    setSyncXmlUrl(row.xmlUrl ?? '');
  };

  const handleSyncNuonuo = async (mode: 'api' | 'manual') => {
    if (!syncTarget) return;
    const payload =
      mode === 'api'
        ? { providerSerialNo: syncSerialNo.trim() || undefined }
        : {
            providerSerialNo: syncSerialNo.trim() || undefined,
            pdfUrl: syncPdfUrl.trim() || undefined,
            ofdUrl: syncOfdUrl.trim() || undefined,
            xmlUrl: syncXmlUrl.trim() || undefined,
          };
    const res = await run(
      mode === 'api'
        ? `从诺诺接口同步版式 (${syncTarget.invoiceNo})`
        : `绑定诺诺官方版式地址 (${syncTarget.invoiceNo})`,
      async () => {
        const updated = await invoiceTaxApi.syncNuonuoFiles(syncTarget.id, payload);
        await loadInvoicesSilent();
        return updated;
      }
    );
    if (res) {
      setSyncTarget(null);
    }
  };

  const handleCopyUrl = async (label: string, url: string) => {
    try {
      await navigator.clipboard.writeText(url);
      message.success(`已复制诺诺官方 ${label} 地址`);
    } catch {
      window.open(url, '_blank', 'noopener,noreferrer');
    }
  };

  const handleLoadRules = async () => {
    setLoadingRules(true);
    try {
      const data = await run('加载税务规则列表', () => invoiceTaxApi.listTaxRules());
      const arr = Array.isArray(data)
        ? data
        : Array.isArray((data as { items?: unknown[] })?.items)
          ? (data as { items: unknown[] }).items
          : [];
      setTaxRules(arr as TaxRuleRow[]);
    } finally {
      setLoadingRules(false);
    }
  };

  const pendingCount = applications.filter((a) => a.status === 'SUBMITTED' || a.status === 'APPROVED').length;
  const issuedCount = invoices.filter((i) => i.status === 'ISSUED').length;

  const appColumns: ColumnsType<InvoiceApplicationAdminItem> = [
    {
      title: '申请单号',
      dataIndex: 'applicationNo',
      key: 'applicationNo',
      width: 175,
      render: (val: string, r) => (
        <div style={{ whiteSpace: 'nowrap' }}>
          <div className="alop-mono" style={{ fontWeight: 600 }}>{val}</div>
          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>客户 #{r.customerId}</div>
        </div>
      ),
    },
    {
      title: '发票抬头 / 种类',
      key: 'title',
      width: 190,
      render: (_, r) => (
        <div style={{ whiteSpace: 'nowrap' }}>
          <div style={{ fontWeight: 600 }}>{r.title}</div>
          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>
            {INVOICE_TYPE_LABEL[r.invoiceType] ?? r.invoiceType}
          </div>
        </div>
      ),
    },
    {
      title: '申请金额',
      dataIndex: 'requestedAmount',
      key: 'requestedAmount',
      width: 105,
      align: 'right',
      render: (val: number) => (
        <span className="alop-mono" style={{ fontWeight: 700, whiteSpace: 'nowrap' }}>
          ¥{Number(val ?? 0).toFixed(2)}
        </span>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 90,
      render: (val: string) => {
        const meta = APP_STATUS_META[val] ?? { label: val, color: 'default' };
        return <Tag color={meta.color} style={{ marginInlineEnd: 0, whiteSpace: 'nowrap' }}>{meta.label}</Tag>;
      },
    },
    {
      title: '提交时间',
      dataIndex: 'submittedAt',
      key: 'submittedAt',
      width: 140,
      render: (val?: string | null) => (
        <span className="alop-mono" style={{ fontSize: 12, whiteSpace: 'nowrap' }}>{formatDateTime(val)}</span>
      ),
    },
    {
      title: '操作',
      key: 'action',
      width: 108,
      align: 'right',
      render: (_, r) =>
        r.status === 'SUBMITTED' || r.status === 'APPROVED' ? (
          <PermissionGuard code="invoice:apply">
            <button
              type="button"
              className="alop-action-primary"
              style={{ padding: '4px 10px', fontSize: 12, whiteSpace: 'nowrap' }}
              disabled={busy}
              onClick={() => void handleIssueBlue(r)}
            >
              <Stamp size={13} aria-hidden="true" />
              <span>开具蓝票</span>
            </button>
          </PermissionGuard>
        ) : (
          <span style={{ fontSize: 12, color: 'var(--alop-ink-muted)', whiteSpace: 'nowrap' }}>已处理</span>
        ),
    },
  ];

  const invoiceColumns: ColumnsType<InvoiceAdminItem> = [
    {
      title: '发票号码',
      dataIndex: 'invoiceNo',
      key: 'invoiceNo',
      width: 155,
      render: (val: string, r) => (
        <div style={{ whiteSpace: 'nowrap' }}>
          <div className="alop-mono" style={{ fontWeight: 600 }}>{val}</div>
          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>
            {r.applicationNo || `申请 #${r.applicationId}`}
          </div>
        </div>
      ),
    },
    {
      title: '抬头 / 票种',
      key: 'title',
      width: 155,
      render: (_, r) => (
        <div style={{ whiteSpace: 'nowrap' }}>
          <div style={{ fontWeight: 600 }}>{r.title || `客户 #${r.customerId ?? '-'}`}</div>
          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>
            {INVOICE_TYPE_LABEL[r.invoiceType] ?? r.invoiceType} · {r.blueOrRed === 'RED' ? '红字' : '蓝字'}
          </div>
        </div>
      ),
    },
    {
      title: '价税合计 / 税额',
      key: 'amount',
      width: 118,
      align: 'right',
      render: (_, r) => (
        <div style={{ whiteSpace: 'nowrap' }}>
          <div className="alop-mono" style={{ fontWeight: 700 }}>¥{Number(r.amount ?? 0).toFixed(2)}</div>
          <div className="alop-mono" style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>
            税额 ¥{Number(r.taxAmount ?? 0).toFixed(2)}
          </div>
        </div>
      ),
    },
    {
      title: '状态 / 开具时间',
      dataIndex: 'status',
      key: 'status',
      width: 128,
      render: (val: string, r) => {
        const meta = INVOICE_STATUS_META[val] ?? { label: val, color: 'default' };
        return (
          <div style={{ whiteSpace: 'nowrap', display: 'flex', flexDirection: 'column', gap: 3 }}>
            <div>
              <Tag color={meta.color} style={{ marginInlineEnd: 0, whiteSpace: 'nowrap' }}>{meta.label}</Tag>
            </div>
            <span className="alop-mono" style={{ fontSize: 11, color: 'var(--alop-ink-muted)' }}>
              {formatDateTime(r.issuedAt)}
            </span>
          </div>
        );
      },
    },
    {
      title: '诺诺官方版式',
      key: 'nuonuoFiles',
      width: 138,
      render: (_, r) => (
        <div style={{ whiteSpace: 'nowrap', display: 'flex', flexDirection: 'column', gap: 3 }}>
          <div>
            {r.pdfUrl ? (
              <Tag color="green" style={{ marginInlineEnd: 0, whiteSpace: 'nowrap' }}>诺诺官方 PDF</Tag>
            ) : (
              <Tag color="default" style={{ marginInlineEnd: 0, whiteSpace: 'nowrap' }}>待同步诺诺</Tag>
            )}
          </div>
          {(r.pdfUrl || r.ofdUrl || r.xmlUrl) && (
            <div style={{ display: 'inline-flex', alignItems: 'center', gap: 8, fontSize: 12 }}>
              {r.pdfUrl && (
                <a
                  href={r.pdfUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  onClick={(e) => {
                    e.preventDefault();
                    void handleCopyUrl('PDF', r.pdfUrl!);
                  }}
                  title={r.pdfUrl}
                >
                  PDF
                </a>
              )}
              {r.ofdUrl && (
                <a
                  href={r.ofdUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  onClick={(e) => {
                    e.preventDefault();
                    void handleCopyUrl('OFD', r.ofdUrl!);
                  }}
                  title={r.ofdUrl}
                >
                  OFD
                </a>
              )}
              {r.xmlUrl && (
                <a
                  href={r.xmlUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  onClick={(e) => {
                    e.preventDefault();
                    void handleCopyUrl('XML', r.xmlUrl!);
                  }}
                  title={r.xmlUrl}
                >
                  XML
                </a>
              )}
            </div>
          )}
        </div>
      ),
    },
    {
      title: '操作',
      key: 'action',
      width: 210,
      align: 'right',
      render: (_, r) => (
        <div style={{ display: 'inline-flex', alignItems: 'center', gap: 6, whiteSpace: 'nowrap' }}>
          <PermissionGuard code="invoice:apply">
            <button
              type="button"
              className="alop-action-info"
              style={{ padding: '4px 9px', fontSize: 12, whiteSpace: 'nowrap' }}
              disabled={busy}
              onClick={() => void handleDownloadPdf(r)}
            >
              <DownloadSimple size={13} aria-hidden="true" />
              <span>PDF</span>
            </button>
          </PermissionGuard>
          <PermissionGuard code="invoice:apply">
            <button
              type="button"
              style={{ padding: '4px 9px', fontSize: 12, whiteSpace: 'nowrap' }}
              disabled={busy}
              onClick={() => openSyncModal(r)}
            >
              <CloudArrowDown size={13} aria-hidden="true" />
              <span>同步诺诺</span>
            </button>
          </PermissionGuard>
          {r.status === 'ISSUED' && r.blueOrRed === 'BLUE' ? (
            <PermissionGuard code="invoice:red-flush">
              <Popconfirm
                title="确认对该蓝票执行红冲？"
                description="红冲后原蓝票将标记为「已红冲」、释放已占开票额度并推送租客通知。"
                okText="确认红冲"
                cancelText="取消"
                onConfirm={() => void handleRedFlush(r)}
              >
                <button
                  type="button"
                  style={{ padding: '4px 9px', fontSize: 12, whiteSpace: 'nowrap' }}
                  disabled={busy}
                >
                  <Prohibit size={13} aria-hidden="true" />
                  <span>红冲</span>
                </button>
              </Popconfirm>
            </PermissionGuard>
          ) : (
            <span style={{ fontSize: 12, color: 'var(--alop-ink-muted)', whiteSpace: 'nowrap' }}>已红冲</span>
          )}
        </div>
      ),
    },
  ];

  const ruleColumns: ColumnsType<TaxRuleRow> = [
    {
      title: '规则 ID',
      key: 'id',
      width: 90,
      render: (_, r) => <span className="alop-mono">#{r.id ?? r.ruleId ?? '-'}</span>,
    },
    {
      title: '管辖区 / 税目',
      key: 'cat',
      render: (_, r) => (
        <div>
          <span style={{ fontWeight: 600 }}>
            {r.taxCategoryCode ? `${TAX_CATEGORY_LABEL[r.taxCategoryCode] ?? r.taxCategoryCode}` : '-'}
          </span>
          <span className="alop-mono" style={{ marginLeft: 6, fontSize: 12, color: 'var(--alop-ink-muted)' }}>
            {r.jurisdictionCode || 'CN'}
          </span>
        </div>
      ),
    },
    {
      title: '税率',
      dataIndex: 'taxRate',
      key: 'taxRate',
      width: 96,
      align: 'right',
      render: (val?: number) => (
        <span className="alop-mono" style={{ fontWeight: 700, whiteSpace: 'nowrap' }}>
          {val !== undefined ? `${(Number(val) * 100).toFixed(2)}%` : '-'}
        </span>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 112,
      render: (val?: string) => {
        const meta = TAX_STATUS_LABEL[val || 'DRAFT'] ?? { label: val || '草稿', color: 'blue' };
        return <Tag color={meta.color} style={{ marginInlineEnd: 0 }}>{meta.label}</Tag>;
      },
    },
  ];

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<Invoice size={20} weight="duotone" />}
        title="发票管理与税务规则"
        code="Invoice & Tax Rules Console"
        description="统一处理租客 C 端提交的开票申请、执行电子蓝票开具与红冲作废，并维护多管辖区增值税规则版本。"
      />

      <div className="alop-callout alop-callout-info">
        <Info size={16} aria-hidden="true" />
        <span>
          <strong>诺诺开放平台官方版式闭环：</strong>租客在小程序勾选已核销款项提交申请后即进入下方待办队列；开具蓝票并同步诺诺官方 <code className="alop-mono">pdfUrl / ofdUrl / xmlUrl</code> 后，管理端与租客端下载均经服务端 SSRF 白名单代理回源（过期自动调用 <code className="alop-mono">queryInvoiceResult</code> 刷新），已开蓝票支持 CAS 乐观锁红冲。
        </span>
      </div>

      {/* Pending Applications Queue */}
      <div className="alop-panel">
        <div className="alop-toolbar">
          <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap' }}>
            <FileText size={18} weight="duotone" />
            <h2 className="alop-page-h2" style={{ margin: 0 }}>开票申请待办队列</h2>
            <Tag color={pendingCount > 0 ? 'processing' : 'default'}>待开具 {pendingCount} 笔</Tag>
          </div>
          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <Select
              size="small"
              style={{ width: 120 }}
              value={appStatusFilter}
              onChange={(val) => {
                setAppStatusFilter(val);
                void loadApplicationsSilent(val);
              }}
              options={[
                { value: '', label: '全部状态' },
                { value: 'SUBMITTED', label: '仅看待开具' },
                { value: 'ISSUED', label: '已开蓝票' },
              ]}
            />
            <button type="button" onClick={() => void loadApplicationsSilent()} disabled={loadingApps}>
              <ArrowClockwise size={14} aria-hidden="true" />
              <span>刷新队列</span>
            </button>
          </div>
        </div>
        <Table<InvoiceApplicationAdminItem>
          size="middle"
          rowKey="id"
          columns={appColumns}
          dataSource={applications}
          loading={loadingApps}
          scroll={{ x: 'max-content' }}
          pagination={{ pageSize: 6, hideOnSinglePage: true }}
          locale={{
            emptyText: (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无开票申请记录" />
            ),
          }}
        />
      </div>

      {/* Issued Invoices Ledger */}
      <div className="alop-panel">
        <div className="alop-toolbar">
          <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap' }}>
            <Invoice size={18} weight="duotone" />
            <h2 className="alop-page-h2" style={{ margin: 0 }}>已开具电子发票台账</h2>
            <Tag color="green">有效蓝票 {issuedCount} 张</Tag>
          </div>
          <button type="button" onClick={() => void loadInvoicesSilent()} disabled={loadingInvoices}>
            <ArrowClockwise size={14} aria-hidden="true" />
            <span>刷新台账</span>
          </button>
        </div>
        <Table<InvoiceAdminItem>
          size="middle"
          rowKey="id"
          columns={invoiceColumns}
          dataSource={invoices}
          loading={loadingInvoices}
          scroll={{ x: 'max-content' }}
          pagination={{ pageSize: 6, hideOnSinglePage: true }}
          locale={{
            emptyText: (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无已开具电子发票" />
            ),
          }}
        />
      </div>

      <div className="alop-two-col">
        {/* Manual Invoice Application Card */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">代客发起开票申请</h2>
              <p className="alop-panel-subtitle">财务人员可手工代客提交开票申请并进入上方开票队列</p>
            </div>
            <Tag color="cyan">额度预占保护</Tag>
          </div>

          <div className="alop-form-stack">
            <div className="alop-inline-field">
              <label>发票类型</label>
              <div className="alop-chip-group" role="group" aria-label="选择发票类型">
                <button
                  type="button"
                  className={`alop-chip${invoiceType === 'VAT_SPECIAL' ? ' is-active' : ''}`}
                  onClick={() => setInvoiceType('VAT_SPECIAL')}
                >
                  增值税专票
                </button>
                <button
                  type="button"
                  className={`alop-chip${invoiceType === 'VAT_NORMAL' ? ' is-active' : ''}`}
                  onClick={() => setInvoiceType('VAT_NORMAL')}
                >
                  增值税普票
                </button>
              </div>
            </div>

            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="inv-cust-id">客户 ID</label>
                <input
                  id="inv-cust-id"
                  value={customerId}
                  onChange={(e) => setCustomerId(e.target.value)}
                  placeholder="1001"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="inv-amount">申请金额 (CNY)</label>
                <input
                  id="inv-amount"
                  value={amount}
                  onChange={(e) => setAmount(e.target.value)}
                  placeholder="5520"
                />
              </div>
            </div>

            <div className="alop-inline-field">
              <label htmlFor="inv-title">发票抬头</label>
              <input
                id="inv-title"
                value={invoiceTitle}
                onChange={(e) => setInvoiceTitle(e.target.value)}
                placeholder="输入企业或个人抬头"
              />
            </div>

            <div className="alop-btn-row">
              <PermissionGuard code="invoice:apply">
                <button
                  type="button"
                  className="alop-action-primary"
                  disabled={busy}
                  onClick={() =>
                    run('提交电子开票申请', async () => {
                      const created = await invoiceTaxApi.applyInvoice({
                        applicationNo: `INVAPP-${Date.now()}`,
                        customerId: Number(customerId),
                        invoiceType,
                        title: invoiceTitle,
                        requestedAmount: Number(amount),
                      });
                      await loadApplicationsSilent();
                      return created;
                    })
                  }
                >
                  <Stamp size={15} aria-hidden="true" />
                  <span>发起开票申请</span>
                </button>
              </PermissionGuard>
            </div>
          </div>
        </div>

        {/* Tax Rules Form Card */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">税务规则配置与发布</h2>
              <p className="alop-panel-subtitle">维护租赁、物业、水电等税目草稿、发布及生效税率解析</p>
            </div>
            <Tag color="blue">价外增值税</Tag>
          </div>

          <div className="alop-form-stack">
            <div className="alop-inline-field">
              <label htmlFor="tax-category">税目分类</label>
              <Select
                id="tax-category"
                value={taxCategoryCode}
                onChange={setTaxCategoryCode}
                options={TAX_CATEGORY_OPTIONS}
              />
            </div>
            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="tax-rate">税率（小数，如 0.09）</label>
                <input
                  id="tax-rate"
                  value={taxRate}
                  onChange={(e) => setTaxRate(e.target.value)}
                  placeholder="0.09"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="tax-rule-id">待发布规则 ID</label>
                <input
                  id="tax-rule-id"
                  value={taxRuleId}
                  onChange={(e) => setTaxRuleId(e.target.value)}
                  placeholder="7101"
                />
              </div>
            </div>

            <div className="alop-btn-row">
              <PermissionGuard code="tax:rule:manage">
                <button
                  type="button"
                  className="alop-action-primary"
                  disabled={busy}
                  onClick={() =>
                    run('新建税务规则草稿', async () => {
                      const created = (await invoiceTaxApi.createTaxRule({
                        jurisdictionCode: 'CN',
                        taxCategoryCode,
                        taxMode: 'VAT_EXCLUSIVE',
                        taxRate: Number(taxRate),
                        effectiveFrom: new Date().toISOString(),
                      })) as { id?: number | string };
                      if (created?.id !== undefined) setTaxRuleId(String(created.id));
                      void loadRulesSilent();
                      return created;
                    })
                  }
                >
                  <Plus size={15} weight="bold" aria-hidden="true" />
                  <span>创建草稿规则</span>
                </button>
              </PermissionGuard>

              <PermissionGuard code="tax:rule:publish">
                <button
                  type="button"
                  disabled={busy}
                  onClick={() =>
                    run(`发布规则 #${taxRuleId}`, async () => {
                      const res = await invoiceTaxApi.publishTaxRule(Number(taxRuleId), 0);
                      void loadRulesSilent();
                      return res;
                    })
                  }
                >
                  <CheckCircle size={15} aria-hidden="true" />
                  <span>发布生效</span>
                </button>
              </PermissionGuard>

              <PermissionGuard code="tax:rule:view">
                <button
                  type="button"
                  className="alop-action-info"
                  disabled={busy}
                  onClick={() =>
                    run(`查询 CN / ${TAX_CATEGORY_LABEL[taxCategoryCode] ?? taxCategoryCode} 生效税率`, () =>
                      invoiceTaxApi.resolveTaxRate('CN', taxCategoryCode)
                    )
                  }
                >
                  <Calculator size={15} aria-hidden="true" />
                  <span>测算生效税率</span>
                </button>
              </PermissionGuard>
            </div>
          </div>
        </div>
      </div>

      {/* Tax Rules Table */}
      <div className="alop-panel">
        <div className="alop-toolbar">
          <h2 className="alop-page-h2">税务规则台账</h2>
          <PermissionGuard code="tax:rule:view">
            <button type="button" onClick={handleLoadRules} disabled={loadingRules}>
              <ArrowClockwise size={14} aria-hidden="true" />
              <span>刷新规则列表</span>
            </button>
          </PermissionGuard>
        </div>
        <Table<TaxRuleRow>
          size="middle"
          rowKey={(r, idx) => String(r.id ?? r.ruleId ?? idx)}
          columns={ruleColumns}
          dataSource={taxRules}
          loading={loadingRules}
          pagination={{ pageSize: 6, hideOnSinglePage: true }}
          locale={{
            emptyText: (
              <Empty
                image={Empty.PRESENTED_IMAGE_SIMPLE}
                description="点击右上角「刷新规则列表」加载当前租户税务规则"
              />
            ),
          }}
        />
      </div>

      <Modal
        open={syncTarget !== null}
        title={syncTarget ? `同步诺诺官方版式地址 · ${syncTarget.invoiceNo}` : '同步诺诺官方版式地址'}
        onCancel={() => setSyncTarget(null)}
        footer={null}
        width={560}
      >
        <div className="alop-form-stack" style={{ marginTop: 8 }}>
          <div className="alop-callout alop-callout-info" style={{ fontSize: 12 }}>
            <LinkSimple size={15} aria-hidden="true" />
            <span>
              仅允许绑定诺诺开放平台官方 HTTPS 域名（<code className="alop-mono">*.nuonuo.com</code> / <code className="alop-mono">*.nuonuocs.cn</code> / <code className="alop-mono">*.jss.com.cn</code> / <code className="alop-mono">*.kailingteck.com</code>），服务端强制拦截非法 SSRF 地址。
            </span>
          </div>

          <div className="alop-inline-field">
            <label htmlFor="nn-serial">诺诺流水号（serialNo / invoiceSerialNum）</label>
            <input
              id="nn-serial"
              value={syncSerialNo}
              onChange={(e) => setSyncSerialNo(e.target.value)}
              placeholder="例如 NUO-DEMO-001（调用诺诺 queryInvoiceResult 必填）"
            />
          </div>

          <div className="alop-inline-field">
            <label htmlFor="nn-pdf">官方 PDF 地址（pdfUrl，留空则直接调诺诺接口查询）</label>
            <input
              id="nn-pdf"
              value={syncPdfUrl}
              onChange={(e) => setSyncPdfUrl(e.target.value)}
              placeholder="https://inv.jss.com.cn/fp/..."
            />
          </div>

          <div className="alop-form-row-2">
            <div className="alop-inline-field">
              <label htmlFor="nn-ofd">官方 OFD 地址（可选）</label>
              <input
                id="nn-ofd"
                value={syncOfdUrl}
                onChange={(e) => setSyncOfdUrl(e.target.value)}
                placeholder="https://inv.jss.com.cn/fp/....ofd"
              />
            </div>
            <div className="alop-inline-field">
              <label htmlFor="nn-xml">官方 XML 地址（可选）</label>
              <input
                id="nn-xml"
                value={syncXmlUrl}
                onChange={(e) => setSyncXmlUrl(e.target.value)}
                placeholder="https://inv.jss.com.cn/fp/....xml"
              />
            </div>
          </div>

          <div className="alop-btn-row" style={{ justifyContent: 'flex-end', marginTop: 8 }}>
            <button type="button" onClick={() => setSyncTarget(null)} disabled={busy}>
              取消
            </button>
            <button
              type="button"
              className="alop-action-info"
              disabled={busy}
              onClick={() => void handleSyncNuonuo('api')}
            >
              <CloudArrowDown size={14} aria-hidden="true" />
              <span>从诺诺接口拉取</span>
            </button>
            <button
              type="button"
              className="alop-action-primary"
              disabled={busy || (!syncPdfUrl.trim() && !syncOfdUrl.trim() && !syncXmlUrl.trim())}
              onClick={() => void handleSyncNuonuo('manual')}
            >
              <CheckCircle size={14} aria-hidden="true" />
              <span>保存官方地址</span>
            </button>
          </div>
        </div>
      </Modal>

      <PayloadInspector result={result} />
    </section>
  );
};
