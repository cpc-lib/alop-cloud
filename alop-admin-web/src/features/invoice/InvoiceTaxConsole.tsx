import React, { useCallback, useEffect, useState } from 'react';
import { App as AntApp, Empty, Select, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  Calculator,
  CheckCircle,
  Info,
  Invoice,
  Plus,
  Stamp,
} from '@phosphor-icons/react';
import { invoiceTaxApi } from '@/api/finance';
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
  { value: 'LEASE_SERVICE', label: '租赁服务 (LEASE_SERVICE)' },
  { value: 'PROPERTY_FEE', label: '物业管理 (PROPERTY_FEE)' },
  { value: 'PARKING_FEE', label: '停车位租赁 (PARKING_FEE)' },
  { value: 'UTILITY_WATER', label: '水费代收 (UTILITY_WATER)' },
  { value: 'UTILITY_ELECTRIC', label: '电费代收 (UTILITY_ELECTRIC)' },
  { value: 'REPAIR_SERVICE', label: '工程维修 (REPAIR_SERVICE)' },
];

const TAX_CATEGORY_LABEL: Record<string, string> = {
  LEASE_SERVICE: '租赁服务',
  PROPERTY_FEE: '物业管理',
  PARKING_FEE: '停车位租赁',
  UTILITY_WATER: '水费代收',
  UTILITY_ELECTRIC: '电费代收',
  REPAIR_SERVICE: '工程维修',
};

export const InvoiceTaxConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const [customerId, setCustomerId] = useState('501');
  const [invoiceTitle, setInvoiceTitle] = useState('Acme Enterprise Ltd');
  const [invoiceType, setInvoiceType] = useState<'VAT_SPECIAL' | 'VAT_NORMAL'>('VAT_SPECIAL');
  const [amount, setAmount] = useState('5000');

  const [taxCategoryCode, setTaxCategoryCode] = useState('LEASE_SERVICE');
  const [taxRate, setTaxRate] = useState('0.09');
  const [taxRuleId, setTaxRuleId] = useState('7101');
  const [taxRules, setTaxRules] = useState<TaxRuleRow[]>([]);
  const [loadingRules, setLoadingRules] = useState(false);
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
    void loadRulesSilent();
  }, [loadRulesSilent]);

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
            {r.jurisdictionCode || 'CN'} · {r.taxCategoryCode || ''}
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
        <span className="alop-mono" style={{ fontWeight: 700 }}>
          {val !== undefined ? `${(Number(val) * 100).toFixed(2)}%` : '-'}
        </span>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 100,
      render: (val?: string) => (
        <Tag color={val === 'PUBLISHED' || val === 'ACTIVE' ? 'green' : 'blue'}>{val || 'DRAFT'}</Tag>
      ),
    },
  ];

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<Invoice size={20} weight="duotone" />}
        title="发票管理与税务规则"
        code="Invoice & Tax Rules Console"
        description="基于有效核销额度（InvoiceQuotaReservation）发起蓝票申请，统一维护多管辖区增值税与计税规则版本。"
      />

      <div className="alop-callout alop-callout-info">
        <Info size={16} aria-hidden="true" />
        <span>
          <strong>开票合规闭环：</strong>开票依据为有效 Allocation 而非 Bill；税率规则须先创建草稿并经审核发布生效，历史已开票税快照不可篡改。
        </span>
      </div>

      <div className="alop-two-col">
        {/* Invoice Application Card */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">电子发票申请</h2>
              <p className="alop-panel-subtitle">提交开票申请并预占对应客户的可用开票额度</p>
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
                  增值税专票 (VAT_SPECIAL)
                </button>
                <button
                  type="button"
                  className={`alop-chip${invoiceType === 'VAT_NORMAL' ? ' is-active' : ''}`}
                  onClick={() => setInvoiceType('VAT_NORMAL')}
                >
                  增值税普票 (VAT_NORMAL)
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
                  placeholder="501"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="inv-amount">申请金额 (CNY)</label>
                <input
                  id="inv-amount"
                  value={amount}
                  onChange={(e) => setAmount(e.target.value)}
                  placeholder="5000"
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
                    run('提交电子开票申请', () =>
                      invoiceTaxApi.applyInvoice({
                        applicationNo: `INVAPP-${Date.now()}`,
                        customerId: Number(customerId),
                        invoiceType,
                        title: invoiceTitle,
                        requestedAmount: Number(amount),
                      })
                    )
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
              <p className="alop-panel-subtitle">维护 CN / LEASE_SERVICE 等税目草稿、发布及生效税率解析</p>
            </div>
            <Tag color="blue">VAT_EXCLUSIVE</Tag>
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

      <PayloadInspector result={result} />
    </section>
  );
};
