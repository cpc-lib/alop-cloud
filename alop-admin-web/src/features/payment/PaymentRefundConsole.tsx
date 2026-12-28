import React, { useEffect, useState } from 'react';
import { Alert, App as AntApp, Descriptions, Tag } from 'antd';
import {
  ArrowCounterClockwise,
  CreditCard,
  MagnifyingGlass,
  Plus,
  Prohibit,
  ShieldWarning,
} from '@phosphor-icons/react';
import { paymentApi } from '@/api/finance';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { PayloadInspector, type OperationResult } from '@/components/PayloadInspector';
import { WithdrawApprovalPanel } from '@/features/payment/WithdrawApprovalPanel';
import { PermissionGuard } from '@/permissions/PermissionProvider';
import { useLeasingFlowStore } from '@/stores/leasingFlowStore';

const CHANNELS = [
  { code: 'WECHAT', label: '微信支付' },
  { code: 'ALIPAY', label: '支付宝' },
  { code: 'BANK_TRANSFER', label: '对公转账' },
];

const REFUND_REASONS = [
  { code: 'CUSTOMER_REQUEST', label: '客户申请退款' },
  { code: 'DEPOSIT_SETTLEMENT', label: '退租押金结算' },
  { code: 'DUPLICATE_PAYMENT', label: '重复支付退回' },
];

export const PaymentRefundConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const { focusBillId, focusBillAmount, focusBillLabel } = useLeasingFlowStore();
  const [paymentNo, setPaymentNo] = useState(() =>
    focusBillId ? `PAY-BILL-${focusBillId}` : 'PAY-202612-001',
  );
  const [customerId, setCustomerId] = useState(() => (focusBillId ? '1001' : '501'));
  const [amount, setAmount] = useState(() => focusBillAmount || '1000');
  const [channel, setChannel] = useState('WECHAT');
  const [refundReason, setRefundReason] = useState('CUSTOMER_REQUEST');
  const [currentOrder, setCurrentOrder] = useState<Record<string, unknown> | null>(null);
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<OperationResult | null>(null);

  useEffect(() => {
    if (focusBillId) {
      setPaymentNo(`PAY-BILL-${focusBillId}`);
      setCustomerId('1001');
      if (focusBillAmount) setAmount(focusBillAmount);
    }
  }, [focusBillId, focusBillAmount]);

  const run = async (title: string, fn: () => Promise<unknown>) => {
    setBusy(true);
    try {
      const data = await fn();
      if (data && typeof data === 'object' && !Array.isArray(data)) {
        setCurrentOrder(data as Record<string, unknown>);
      }
      message.success(`${title}完成`);
      setResult({
        title: `${title} · 成功`,
        ok: true,
        data,
        timestamp: new Date().toLocaleTimeString('zh-CN', { hour12: false }),
      });
    } catch (err) {
      const errMsg = err instanceof Error ? err.message : '请求失败';
      message.error(errMsg);
      setResult({
        title: `${title} · 失败`,
        ok: false,
        error: errMsg,
        timestamp: new Date().toLocaleTimeString('zh-CN', { hour12: false }),
      });
    } finally {
      setBusy(false);
    }
  };

  const orderStatus = String(currentOrder?.status || '');

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<CreditCard size={20} weight="duotone" />}
        title="支付订单与退款中心"
        code="Payment & Refund"
        description="基于 PaymentOrder → PaymentAttempt → PaymentTransaction 三层模型管理渠道收单、主动查单与原路退款。"
      />

      {focusBillId && (
        <Alert
          type="info"
          showIcon
          message={`已从${focusBillLabel || '维修工单'}带入关联维修账单 #${focusBillId}（¥${Number(focusBillAmount || 0).toFixed(2)}），可直接核验并创建收款指令。`}
        />
      )}

      <div className="alop-callout alop-callout-warn">
        <ShieldWarning size={16} aria-hidden="true" />
        <span>
          <strong>资金防重红线：</strong>任何处于 <code className="alop-mono">UNKNOWN</code> 状态的支付或退款尝试未核验前，严禁盲目重试创建新 Attempt，请优先执行「渠道查单」获取最终事实。
        </span>
      </div>

      <div className="alop-split-grid">
        {/* Left: Actions */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">支付单创建与指令操作</h2>
              <p className="alop-panel-subtitle">所有写操作携带幂等键防重，渠道回调强制验签 HMAC-SHA256</p>
            </div>
            <Tag color="cyan">三层真相模型</Tag>
          </div>

          <div className="alop-form-stack">
            <div className="alop-inline-field">
              <label>收单渠道</label>
              <div className="alop-chip-group" role="group" aria-label="选择收单渠道">
                {CHANNELS.map((c) => (
                  <button
                    key={c.code}
                    type="button"
                    className={`alop-chip${channel === c.code ? ' is-active' : ''}`}
                    onClick={() => setChannel(c.code)}
                  >
                    {c.label} ({c.code})
                  </button>
                ))}
              </div>
            </div>

            <div className="alop-form-row-3">
              <div className="alop-inline-field">
                <label htmlFor="pay-no">支付单号</label>
                <input
                  id="pay-no"
                  value={paymentNo}
                  onChange={(e) => setPaymentNo(e.target.value)}
                  placeholder="PAY-202612-001"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="pay-cust">客户 ID</label>
                <input
                  id="pay-cust"
                  value={customerId}
                  onChange={(e) => setCustomerId(e.target.value)}
                  placeholder="501"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="pay-amt">金额 (CNY)</label>
                <input
                  id="pay-amt"
                  value={amount}
                  onChange={(e) => setAmount(e.target.value)}
                  placeholder="1000"
                />
              </div>
            </div>

            <div className="alop-inline-field">
              <label htmlFor="pay-refund-reason">退款原因</label>
              <select
                id="pay-refund-reason"
                value={refundReason}
                onChange={(e) => setRefundReason(e.target.value)}
              >
                {REFUND_REASONS.map((r) => (
                  <option key={r.code} value={r.code}>
                    {r.label} ({r.code})
                  </option>
                ))}
              </select>
            </div>

            <div className="alop-btn-row">
              <PermissionGuard code="payment:create">
                <button
                  type="button"
                  className="alop-action-primary"
                  disabled={busy}
                  onClick={() =>
                    run('创建支付订单', () =>
                      paymentApi.createPayment({
                        paymentNo,
                        customerId: Number(customerId),
                        channel,
                        currency: 'CNY',
                        amount: Number(amount),
                        idempotencyKey: `idem-${paymentNo}`,
                      })
                    )
                  }
                >
                  <Plus size={15} weight="bold" aria-hidden="true" />
                  <span>创建支付单</span>
                </button>
              </PermissionGuard>

              <PermissionGuard code="payment:view">
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => run('查询支付详情', () => paymentApi.getPayment(paymentNo))}
                >
                  <MagnifyingGlass size={15} aria-hidden="true" />
                  <span>查询详情</span>
                </button>
              </PermissionGuard>

              <PermissionGuard code="payment:query-provider">
                <button
                  type="button"
                  className="alop-action-info"
                  disabled={busy}
                  onClick={() => run('渠道主动查单', () => paymentApi.providerQuery(paymentNo))}
                >
                  <ArrowCounterClockwise size={15} aria-hidden="true" />
                  <span>渠道查单核验</span>
                </button>
              </PermissionGuard>

              <PermissionGuard code="payment:close">
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => run('关闭未支付订单', () => paymentApi.closePayment(paymentNo))}
                >
                  <Prohibit size={15} aria-hidden="true" />
                  <span>关闭订单</span>
                </button>
              </PermissionGuard>

              <PermissionGuard code="payment:refund:apply">
                <button
                  type="button"
                  className="alop-action-danger"
                  disabled={busy}
                  onClick={() =>
                    run('提交退款申请', () =>
                      paymentApi.createRefund(paymentNo, {
                        amount: Number(amount),
                        reasonCode: refundReason,
                        reason: 'Admin refund request',
                      })
                    )
                  }
                >
                  <span>发起退款</span>
                </button>
              </PermissionGuard>
            </div>
          </div>
        </div>

        {/* Right: Current Payment Snapshot */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <h2 className="alop-page-h2">当前订单事实快照</h2>
            {orderStatus && (
              <Tag
                color={
                  orderStatus === 'SUCCESS' || orderStatus === 'PAID'
                    ? 'green'
                    : orderStatus === 'UNKNOWN'
                      ? 'orange'
                      : orderStatus === 'FAILED' || orderStatus === 'CLOSED'
                        ? 'red'
                        : 'blue'
                }
              >
                {orderStatus}
              </Tag>
            )}
          </div>

          <Descriptions column={1} bordered size="small">
            <Descriptions.Item label="支付单号">
              <span className="alop-mono">{String(currentOrder?.paymentNo || paymentNo)}</span>
            </Descriptions.Item>
            <Descriptions.Item label="收单渠道">
              <span className="alop-mono">{String(currentOrder?.channel || channel)}</span>
            </Descriptions.Item>
            <Descriptions.Item label="交易金额">
              <span className="alop-mono" style={{ fontWeight: 700, color: 'var(--alop-accent-ink)' }}>
                ¥{Number(currentOrder?.amount ?? amount).toLocaleString('zh-CN', { minimumFractionDigits: 2 })}
              </span>
            </Descriptions.Item>
            <Descriptions.Item label="订单状态">
              {orderStatus || '尚未查询或创建'}
            </Descriptions.Item>
            <Descriptions.Item label="真相优先级">
              <span style={{ fontSize: 12, color: 'var(--alop-ink-secondary)' }}>
                SDK &lt; Attempt &lt; Transaction &lt; Collection &lt; 对账
              </span>
            </Descriptions.Item>
          </Descriptions>
        </div>
      </div>

      <WithdrawApprovalPanel />

      <PayloadInspector result={result} />
    </section>
  );
};
