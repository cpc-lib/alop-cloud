import React, { useEffect, useState } from 'react';
import { Alert, App as AntApp, Space, Steps, Tabs, Tag } from 'antd';
import {
  ArrowsLeftRight,
  Calculator,
  Info,
  Receipt,
  SlidersHorizontal,
  Stamp,
} from '@phosphor-icons/react';
import { crmApi, type ScopedBillItem, type ScopedListResult } from '@/api/business';
import { financeApi } from '@/api/finance';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { DataScopeStrip } from '@/components/DataScopeStrip';
import { PayloadInspector, type OperationResult } from '@/components/PayloadInspector';
import { ReconciliationCenter } from '@/features/finance/ReconciliationCenter';
import { RentUtilityRuleConsole } from '@/features/finance/RentUtilityRuleConsole';
import { PermissionGuard } from '@/permissions/PermissionProvider';
import { useLeasingFlowStore } from '@/stores/leasingFlowStore';

const TAX_CATEGORIES = [
  { code: 'RENT_VAT', label: '租金增值税' },
  { code: 'LEASE_SERVICE', label: '租赁服务税' },
  { code: 'PROPERTY_MANAGEMENT_FEE', label: '物业管理费' },
];

export const FinanceConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const { focusBillId, focusBillLabel } = useLeasingFlowStore();
  const [billId, setBillId] = useState(() => focusBillId || '982002');
  const [billVersion, setBillVersion] = useState('0');
  const [collectionId, setCollectionId] = useState('2001');
  const [receivableId, setReceivableId] = useState('3001');
  const [allocAmount, setAllocAmount] = useState('10000');
  const [jurisdiction, setJurisdiction] = useState('CN');
  const [taxCategory, setTaxCategory] = useState('RENT_VAT');
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<OperationResult | null>(null);
  const [scopedBillInfo, setScopedBillInfo] = useState<ScopedListResult<ScopedBillItem> | null>(null);

  useEffect(() => {
    if (focusBillId) {
      setBillId(focusBillId);
    }
  }, [focusBillId]);

  useEffect(() => {
    let cancelled = false;
    crmApi
      .listScopedBills(50)
      .then((res) => {
        if (!cancelled) setScopedBillInfo(res);
      })
      .catch(() => {
        if (!cancelled) setScopedBillInfo(null);
      });
    return () => {
      cancelled = true;
    };
  }, []);

  const run = async (title: string, fn: () => Promise<unknown>) => {
    setBusy(true);
    try {
      const data = await fn();
      message.success(`${title}成功`);
      setResult({
        title: `${title} · 已完成`,
        ok: true,
        data,
        timestamp: new Date().toLocaleTimeString('zh-CN', { hour12: false }),
      });
    } catch (err) {
      const errMsg = err instanceof Error ? err.message : '操作失败';
      message.error(errMsg);
      setResult({
        title: `${title} · 异常`,
        ok: false,
        error: errMsg,
        timestamp: new Date().toLocaleTimeString('zh-CN', { hour12: false }),
      });
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<Receipt size={20} weight="duotone" />}
        title="账单出账与财务核销"
        code="Billing & Finance"
        description="严格区分客户账单（Bill）与财务债权（Receivable），通过收款核销（Allocation）驱动总账双分录平衡。"
      />

      <DataScopeStrip label="当前账单数据权限域" data={scopedBillInfo} unit="张" />

      {focusBillId && (
        <Alert
          type="info"
          showIcon
          message={`已从${focusBillLabel || '维修工单'}回写联动定位至账单 #${focusBillId}，下方「账单 ID」已自动填入。`}
        />
      )}

      <Tabs
        defaultActiveKey="billing"
        items={[
          {
            key: 'billing',
            label: (
              <Space size={6}>
                <Receipt size={15} />
                <span>账单出账与核销</span>
              </Space>
            ),
            children: (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
                <div className="alop-callout alop-callout-info">
        <Info size={16} aria-hidden="true" />
        <span>
          <strong>V7.0 资金红线：</strong>Bill 为客户对账单，Receivable 为财务应收债权，二者不可合并；支付成功仅生成 Collection，须经 Allocation 核销后方可冲减应收与释放开票额度。
        </span>
      </div>

      <div className="alop-panel" style={{ padding: '14px 20px' }}>
        <Steps
          size="small"
          current={3}
          items={[
            { title: '计费规则', description: '租金/物业/水电/车位' },
            { title: '客户账单', description: 'Bill 出账通知' },
            { title: '财务债权', description: 'Receivable 确认' },
            { title: '收款核销', description: 'Collection → Allocation' },
            { title: '双分录总账', description: 'SUM(DR)=SUM(CR)' },
          ]}
        />
      </div>

      <div className="alop-two-col">
        {/* Bill Issuing */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">账单出账发布</h2>
              <p className="alop-panel-subtitle">校验乐观锁版本后正式签发账单并生成财务应收事件</p>
            </div>
            <Tag color="cyan">CAS Version</Tag>
          </div>

          <div className="alop-form-stack">
            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="fin-bill-id">账单 ID</label>
                <input
                  id="fin-bill-id"
                  value={billId}
                  onChange={(e) => setBillId(e.target.value)}
                  placeholder="例如 1001"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="fin-bill-ver">乐观锁版本</label>
                <input
                  id="fin-bill-ver"
                  value={billVersion}
                  onChange={(e) => setBillVersion(e.target.value)}
                  placeholder="0"
                />
              </div>
            </div>

            <div className="alop-btn-row">
              <PermissionGuard code="billing:property-fee:manage">
                <button
                  type="button"
                  className="alop-action-primary"
                  disabled={busy}
                  onClick={() =>
                    run(`账单 #${billId} 出账`, () =>
                      financeApi.issueBill(Number(billId), Number(billVersion || 0))
                    )
                  }
                >
                  <Stamp size={15} aria-hidden="true" />
                  <span>发布账单 (Issue Bill)</span>
                </button>
              </PermissionGuard>
            </div>
          </div>
        </div>

        {/* Tax Rate Lookup */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">生效税率快查</h2>
              <p className="alop-panel-subtitle">按税务管辖区与费项分类实时解析计税快照</p>
            </div>
            <Tag color="blue">{jurisdiction}</Tag>
          </div>

          <div className="alop-form-stack">
            <div className="alop-inline-field">
              <label>费项税目</label>
              <div className="alop-chip-group" role="group" aria-label="选择费项税目">
                {TAX_CATEGORIES.map((cat) => (
                  <button
                    key={cat.code}
                    type="button"
                    className={`alop-chip${taxCategory === cat.code ? ' is-active' : ''}`}
                    onClick={() => setTaxCategory(cat.code)}
                  >
                    {cat.label}
                  </button>
                ))}
              </div>
            </div>

            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="fin-jurisdiction">税务管辖区</label>
                <input
                  id="fin-jurisdiction"
                  value={jurisdiction}
                  onChange={(e) => setJurisdiction(e.target.value)}
                  placeholder="CN"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="fin-tax-cat">税目编码</label>
                <input
                  id="fin-tax-cat"
                  value={taxCategory}
                  onChange={(e) => setTaxCategory(e.target.value)}
                />
              </div>
            </div>

            <div className="alop-btn-row">
              <PermissionGuard code="tax:rule:view">
                <button
                  type="button"
                  className="alop-action-info"
                  disabled={busy}
                  onClick={() =>
                    run(`查询 ${jurisdiction}/${taxCategory} 生效税率`, () =>
                      financeApi.resolveTaxRate(jurisdiction, taxCategory)
                    )
                  }
                >
                  <Calculator size={15} aria-hidden="true" />
                  <span>查询生效税率</span>
                </button>
              </PermissionGuard>
            </div>
          </div>
        </div>
      </div>

      {/* Allocation Workbench */}
      <div className="alop-panel">
        <div className="alop-panel-head">
          <div>
            <h2 className="alop-page-h2">收款核销配比（Collection → Receivable）</h2>
            <p className="alop-panel-subtitle">多收自动转客户预收款（CustomerAdvance），少付保持应收 PARTIALLY_SETTLED</p>
          </div>
          <Tag color="green">财务审计不可删</Tag>
        </div>

        <div className="alop-form-stack">
          <div className="alop-form-row-3">
            <div className="alop-inline-field">
              <label htmlFor="fin-coll-id">收款单 ID (Collection)</label>
              <input
                id="fin-coll-id"
                value={collectionId}
                onChange={(e) => setCollectionId(e.target.value)}
              />
            </div>
            <div className="alop-inline-field">
              <label htmlFor="fin-recv-id">应收债权 ID (Receivable)</label>
              <input
                id="fin-recv-id"
                value={receivableId}
                onChange={(e) => setReceivableId(e.target.value)}
              />
            </div>
            <div className="alop-inline-field">
              <label htmlFor="fin-alloc-amt">核销金额 (CNY)</label>
              <input
                id="fin-alloc-amt"
                value={allocAmount}
                onChange={(e) => setAllocAmount(e.target.value)}
              />
            </div>
          </div>

          <div className="alop-btn-row">
            <PermissionGuard code="billing:property-fee:manage">
              <button
                type="button"
                className="alop-action-primary"
                disabled={busy}
                onClick={() =>
                  run('执行收款核销分配', () =>
                    financeApi.allocatePayment({
                      collectionId: Number(collectionId),
                      collectionVersion: 0,
                      receivableId: Number(receivableId),
                      receivableVersion: 0,
                      amount: Number(allocAmount),
                      currency: 'CNY',
                    })
                  )
                }
              >
                <ArrowsLeftRight size={15} aria-hidden="true" />
                <span>提交核销分配</span>
              </button>
            </PermissionGuard>
          </div>
        </div>
      </div>

      <ReconciliationCenter />

      <PayloadInspector result={result} />
              </div>
            ),
          },
          {
            key: 'rules',
            label: (
              <Space size={6}>
                <SlidersHorizontal size={15} />
                <span>租金与水电规则中心</span>
              </Space>
            ),
            children: <RentUtilityRuleConsole />,
          },
        ]}
      />
    </section>
  );
};
