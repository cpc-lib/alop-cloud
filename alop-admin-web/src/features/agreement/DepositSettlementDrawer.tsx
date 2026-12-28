import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  App as AntApp,
  Button,
  Descriptions,
  Divider,
  Drawer,
  Empty,
  Input,
  InputNumber,
  Popconfirm,
  Select,
  Space,
  Switch,
  Table,
  Tag,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowRight,
  ArrowsLeftRight,
  Bank,
  Gauge,
  Plus,
  Trash,
  WarningCircle,
} from '@phosphor-icons/react';
import {
  depositApi,
  handoverAdminApi,
  type AgreementListItem,
  type DepositWithdrawOrderResult,
  type HandoverItemSummary,
  type HandoverOrderSummary,
  type RenewalDepositCarryoverResult,
  type SecurityDepositAccount,
  type SecurityDepositTx,
} from '@/api/business';
import { billingRuleApi, type UtilityTariffPlanItem } from '@/api/finance';
import { PermissionGuard } from '@/permissions/PermissionProvider';

interface DeductionDraft {
  key: string;
  receivableId: number;
  amount: number;
  label?: string;
}

const DEPOSIT_STATUS_META: Record<string, { label: string; color: string }> = {
  HELD: { label: '在押托管', color: 'blue' },
  PAID: { label: '在押已实收', color: 'blue' },
  TOP_UP_REQUIRED: { label: '待补交押金差额', color: 'volcano' },
  CARRIED_OVER: { label: '已结转至续租合同', color: 'purple' },
  PARTIALLY_DEDUCTED: { label: '部分抵扣', color: 'orange' },
  REFUNDING: { label: '退款出款中', color: 'cyan' },
  REFUNDED: { label: '已结算待出款确认', color: 'geekblue' },
  REFUND_FAILED: { label: '出款失败待重试', color: 'red' },
  CLOSED: { label: '已出款结清', color: 'green' },
};

const TX_TYPE_LABEL: Record<string, string> = {
  RECEIPT: '押金收取',
  DEDUCTION: '违约/损耗抵扣',
  CARRYOVER_OUT: '续租押金转出',
  CARRYOVER_IN: '续租押金转入',
  TOP_UP_RECEIPT: '押金补差实收',
  REFUND_SUCCESS: '押金结算释放',
  REFUND_CONFIRMED: '出款成功回写',
  REFUND_FAILED: '出款失败回写',
  REFUND_PROCESSING: '出款处理中',
  REFUND_UNKNOWN: '出款待查证',
  REFUND_RESERVE: '退款冻结',
  REFUND_RELEASE: '冻结释放',
};

const HANDOVER_ITEM_TYPE_LABEL: Record<string, string> = {
  WATER_METER: '水表抄表',
  ELECTRIC_METER: '电表抄表',
  GAS_METER: '燃气抄表',
  DAMAGE: '房屋损耗',
  CLEANING: '保洁费',
  KEY_CARD: '门禁/钥匙',
  OTHER: '其他费用',
};

const WITHDRAW_STATUS_LABEL: Record<string, { label: string; color: string }> = {
  PENDING_REVIEW: { label: '待双人复核', color: 'orange' },
  FROZEN: { label: '已冻结待出款', color: 'cyan' },
  APPROVED: { label: '已审批', color: 'blue' },
  SUCCEEDED: { label: '已出款', color: 'green' },
};

function fmtMoney(v?: number | null): string {
  return `¥${Number(v ?? 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
}

interface DepositSettlementDrawerProps {
  open: boolean;
  agreement: AgreementListItem | null;
  onClose: () => void;
}

export const DepositSettlementDrawer: React.FC<DepositSettlementDrawerProps> = ({
  open,
  agreement,
  onClose,
}) => {
  const { message } = AntApp.useApp();
  const [depositAccount, setDepositAccount] = useState<SecurityDepositAccount | null>(null);
  const [depositTxs, setDepositTxs] = useState<SecurityDepositTx[]>([]);
  const [depositLoading, setDepositLoading] = useState(false);
  const [depositError, setDepositError] = useState('');

  // Handover & utility meter readings
  const [moveOutOrder, setMoveOutOrder] = useState<HandoverOrderSummary | null>(null);
  const [handoverItems, setHandoverItems] = useState<HandoverItemSummary[]>([]);
  const [handoverBusy, setHandoverBusy] = useState(false);
  const [meterType, setMeterType] = useState('WATER_METER');
  const [meterName, setMeterName] = useState('水表退租抄表');
  const [beforeVal, setBeforeVal] = useState('');
  const [afterVal, setAfterVal] = useState('');
  const [unitPrice, setUnitPrice] = useState<number | null>(4.5);
  const [directAmt, setDirectAmt] = useState<number | null>(null);
  const [activeTariffs, setActiveTariffs] = useState<UtilityTariffPlanItem[]>([]);

  // Settlement draft
  const [deductions, setDeductions] = useState<DeductionDraft[]>([]);
  const [refundRemaining, setRefundRemaining] = useState(true);
  const [settleReason, setSettleReason] = useState('退租验收结算及剩余押金原路退回');
  const [settling, setSettling] = useState(false);

  // Bridge to alop-payment DEPOSIT_REFUND withdraw_order
  const [wdChannel, setWdChannel] = useState('BANK_FALLBACK');
  const [wdPayeeName, setWdPayeeName] = useState('演示租户');
  const [wdPayeeAccount, setWdPayeeAccount] = useState('6222021234567890');
  const [wdBankName, setWdBankName] = useState('招商银行');
  const [wdAmount, setWdAmount] = useState<number | null>(null);
  const [wdCreating, setWdCreating] = useState(false);
  const [lastWithdraw, setLastWithdraw] = useState<DepositWithdrawOrderResult | null>(null);

  // Renewal deposit carryover & top-up
  const [sourceAgIdInput, setSourceAgIdInput] = useState('');
  const [sourceDeposit, setSourceDeposit] = useState<SecurityDepositAccount | null>(null);
  const [sourceLookupBusy, setSourceLookupBusy] = useState(false);
  const [newRequiredDeposit, setNewRequiredDeposit] = useState<number>(0);
  const [createTopUpRecv, setCreateTopUpRecv] = useState(true);
  const [topUpDueDate, setTopUpDueDate] = useState('');
  const [carryoverBusy, setCarryoverBusy] = useState(false);
  const [carryoverResult, setCarryoverResult] = useState<RenewalDepositCarryoverResult | null>(null);
  const [topUpAmount, setTopUpAmount] = useState<number | null>(null);
  const [topUpRef, setTopUpRef] = useState('');
  const [topUpBusy, setTopUpBusy] = useState(false);

  const loadAll = useCallback(async (agId: number) => {
    setDepositLoading(true);
    setDepositError('');
    setLastWithdraw(null);
    try {
      const [acct, txRes, hoRes] = await Promise.all([
        depositApi.getByAgreement(agId),
        depositApi.listTransactions(agId).catch(() => ({ items: [] })),
        handoverAdminApi.listByAgreement(agId).catch(() => ({ items: [] })),
      ]);
      setDepositAccount(acct);
      setDepositTxs(Array.isArray(txRes?.items) ? txRes.items : []);
      const defaultWd = Number(acct.refundedAmount) > 0 && Number(acct.availableBalance) === 0
        ? Number(acct.refundedAmount)
        : Number(acct.availableBalance);
      setWdAmount(defaultWd > 0 ? defaultWd : null);

      const moveOut = (hoRes?.items ?? []).find((h) => h.handoverType === 'MOVE_OUT') ?? null;
      setMoveOutOrder(moveOut);
      if (moveOut) {
        const itemRes = await handoverAdminApi.listItems(moveOut.id).catch(() => ({ items: [] }));
        setHandoverItems(Array.isArray(itemRes?.items) ? itemRes.items : []);
      } else {
        setHandoverItems([]);
      }
    } catch (err) {
      setDepositAccount(null);
      setDepositTxs([]);
      setMoveOutOrder(null);
      setHandoverItems([]);
      setDepositError(err instanceof Error ? err.message : '暂未查到该合同的押金托管账户');
    } finally {
      setDepositLoading(false);
    }
  }, []);

  useEffect(() => {
    if (open && agreement) {
      setDeductions([]);
      setRefundRemaining(true);
      setSettleReason('退租验收结算及剩余押金原路退回');
      setSourceDeposit(null);
      setCarryoverResult(null);
      setNewRequiredDeposit(Number(agreement.depositAmount ?? 0));
      setSourceAgIdInput(agreement.previousAgreementId ? String(agreement.previousAgreementId) : '');
      setTopUpDueDate(agreement.startTime ? agreement.startTime.slice(0, 10) : '');
      setTopUpRef('');
      void loadAll(agreement.id);
      if (agreement.previousAgreementId) {
        depositApi
          .getByAgreement(agreement.previousAgreementId)
          .then((src) => setSourceDeposit(src))
          .catch(() => setSourceDeposit(null));
      }
      billingRuleApi
        .listUtilityTariffs({ status: 'ACTIVE' })
        .then((res) => setActiveTariffs(Array.isArray(res?.items) ? res.items : []))
        .catch(() => setActiveTariffs([]));
    }
  }, [agreement, loadAll, open]);

  const meterPreviewAmount = useMemo(() => {
    if (unitPrice && unitPrice > 0 && beforeVal.trim() !== '' && afterVal.trim() !== '') {
      const b = Number(beforeVal);
      const a = Number(afterVal);
      if (Number.isFinite(b) && Number.isFinite(a) && a >= b) {
        return Number(((a - b) * unitPrice).toFixed(2));
      }
      return null;
    }
    return directAmt != null && directAmt >= 0 ? Number(directAmt.toFixed(2)) : null;
  }, [afterVal, beforeVal, directAmt, unitPrice]);

  const handoverTotal = useMemo(
    () => handoverItems.reduce((sum, i) => sum + Number(i.amount ?? 0), 0),
    [handoverItems],
  );

  const deductionTotal = useMemo(
    () => deductions.reduce((sum, d) => sum + (Number(d.amount) || 0), 0),
    [deductions],
  );

  const estimatedRefund = useMemo(() => {
    if (!depositAccount) return 0;
    const rem = Number(depositAccount.availableBalance) - deductionTotal;
    return refundRemaining ? Math.max(0, rem) : 0;
  }, [depositAccount, deductionTotal, refundRemaining]);

  const overDeducted = useMemo(
    () => Boolean(depositAccount && deductionTotal > Number(depositAccount.availableBalance)),
    [depositAccount, deductionTotal],
  );

  const refundableForWithdraw = useMemo(() => {
    if (!depositAccount) return 0;
    const avail = Number(depositAccount.availableBalance ?? 0);
    const refunded = Number(depositAccount.refundedAmount ?? 0);
    return avail > 0 ? avail : refunded;
  }, [depositAccount]);

  const depositShortfall = useMemo(() => {
    if (!depositAccount) return 0;
    return Math.max(0, Number(depositAccount.requiredAmount ?? 0) - Number(depositAccount.availableBalance ?? 0));
  }, [depositAccount]);

  const carryoverPreview = useMemo(() => {
    const srcAvail = Number(sourceDeposit?.availableBalance ?? 0);
    const reqAmt = Number(newRequiredDeposit ?? 0);
    const carried = Math.min(srcAvail, Math.max(0, reqAmt));
    const shortfall = Math.max(0, reqAmt - carried);
    const excess = Math.max(0, srcAvail - carried);
    return { srcAvail, reqAmt, carried, shortfall, excess };
  }, [newRequiredDeposit, sourceDeposit]);

  const handleLookupSourceDeposit = async () => {
    const id = Number(sourceAgIdInput.trim());
    if (!Number.isFinite(id) || id <= 0) {
      message.warning('请输入有效的原合同 ID');
      return;
    }
    setSourceLookupBusy(true);
    try {
      const acct = await depositApi.getByAgreement(id);
      setSourceDeposit(acct);
      message.success(`已读取原合同 #${id} 可用押金 ${fmtMoney(acct.availableBalance)}`);
    } catch (err) {
      setSourceDeposit(null);
      message.error(err instanceof Error ? err.message : '未查到原合同押金账户');
    } finally {
      setSourceLookupBusy(false);
    }
  };

  const handleExecuteCarryover = async () => {
    if (!agreement) return;
    const srcId = Number(sourceAgIdInput.trim());
    if (!Number.isFinite(srcId) || srcId <= 0) {
      message.warning('请输入有效的原合同 ID');
      return;
    }
    setCarryoverBusy(true);
    try {
      const res = await depositApi.renewalCarryover({
        sourceAgreementId: srcId,
        targetAgreementId: agreement.id,
        newRequiredAmount: Number(newRequiredDeposit ?? 0),
        createTopUpReceivable: createTopUpRecv,
        topUpDueDate: topUpDueDate.trim() || undefined,
        reason: `续租合同 ${agreement.agreementNo} 承接原合同 #${srcId} 押金`,
      });
      setCarryoverResult(res);
      setTopUpAmount(res.shortfallAmount > 0 ? res.shortfallAmount : null);
      message.success(
        res.shortfallAmount > 0
          ? `已结转 ${fmtMoney(res.carryoverAmount)}，待补交差额 ${fmtMoney(res.shortfallAmount)}`
          : `已结转 ${fmtMoney(res.carryoverAmount)}，押金已足额`,
      );
      await loadAll(agreement.id);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '续租押金结转失败');
    } finally {
      setCarryoverBusy(false);
    }
  };

  const handleRecordTopUpReceipt = async () => {
    if (!agreement || !depositAccount) return;
    const amt = Number(topUpAmount ?? depositShortfall);
    if (!Number.isFinite(amt) || amt <= 0) {
      message.warning('请填写有效的补差实收金额');
      return;
    }
    setTopUpBusy(true);
    try {
      const res = await depositApi.recordTopUpReceipt(agreement.id, {
        version: depositAccount.version,
        amount: amt,
        paymentRef: topUpRef.trim() || undefined,
        reason: `续租合同 ${agreement.agreementNo} 押金补差实收`,
      });
      setDepositAccount(res.account);
      setTopUpRef('');
      setTopUpAmount(res.remainingShortfall > 0 ? res.remainingShortfall : null);
      const txRes = await depositApi.listTransactions(agreement.id).catch(() => ({ items: [] }));
      setDepositTxs(Array.isArray(txRes?.items) ? txRes.items : []);
      message.success(
        res.remainingShortfall === 0
          ? `补差实收 ${fmtMoney(res.receivedNow)}，押金已足额转入「在押托管」`
          : `已登记补差 ${fmtMoney(res.receivedNow)}，仍待补差 ${fmtMoney(res.remainingShortfall)}`,
      );
    } catch (err) {
      message.error(err instanceof Error ? err.message : '登记补差实收失败');
    } finally {
      setTopUpBusy(false);
    }
  };

  const handleEnsureMoveOut = async () => {
    if (!agreement) return;
    setHandoverBusy(true);
    try {
      const created = await handoverAdminApi.ensureMoveOut(agreement.id);
      setMoveOutOrder(created);
      const itemRes = await handoverAdminApi.listItems(created.id).catch(() => ({ items: [] }));
      setHandoverItems(Array.isArray(itemRes?.items) ? itemRes.items : []);
      message.success(`退租验收单 ${created.handoverNo} 已就绪`);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '创建退租验收单失败');
    } finally {
      setHandoverBusy(false);
    }
  };

  const handleAddMeterItem = async () => {
    if (!moveOutOrder) return;
    if (!meterName.trim()) {
      message.warning('请填写抄表/验收项目名称');
      return;
    }
    setHandoverBusy(true);
    try {
      const useUnitPrice = unitPrice != null && unitPrice > 0 && beforeVal.trim() !== '' && afterVal.trim() !== '';
      const added = await handoverAdminApi.addItem(moveOutOrder.id, {
        itemType: meterType,
        itemName: meterName.trim(),
        beforeValue: beforeVal.trim() || undefined,
        afterValue: afterVal.trim() || undefined,
        unitPrice: useUnitPrice ? unitPrice : undefined,
        amount: !useUnitPrice ? (directAmt ?? 0) : undefined,
      });
      setHandoverItems((prev) => [...prev, added]);
      setBeforeVal('');
      setAfterVal('');
      setDirectAmt(null);
      message.success(`已录入「${added.itemName}」金额 ${fmtMoney(added.amount)}`);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '录入验收项失败');
    } finally {
      setHandoverBusy(false);
    }
  };

  const handleImportHandoverToDeductions = () => {
    const billable = handoverItems.filter((i) => Number(i.amount ?? 0) > 0);
    if (billable.length === 0) {
      message.warning('暂无可带入的验收费用项');
      return;
    }
    setDeductions(
      billable.map((item) => ({
        key: `ho-${item.id}`,
        receivableId: item.id,
        amount: Number(item.amount),
        label: item.itemName,
      })),
    );
    setSettleReason(`退租验收抄表扣款（共 ${billable.length} 项合计 ${fmtMoney(handoverTotal)}）及剩余押金退回`);
    message.success(`已一键带入 ${billable.length} 项验收费用，合计 ${fmtMoney(handoverTotal)}`);
  };

  const handleSettleDeposit = async () => {
    if (!agreement || !depositAccount) return;
    if (overDeducted) {
      message.warning('扣款合计超过当前可用押金余额');
      return;
    }
    const validDeductions = deductions
      .filter((d) => d.amount > 0)
      .map((d) => ({ receivableId: d.receivableId, amount: d.amount }));
    setSettling(true);
    try {
      const updated = await depositApi.settle(agreement.id, {
        version: depositAccount.version,
        deductions: validDeductions,
        refundRemaining,
        reason: settleReason.trim() || '退租押金结算',
      });
      setDepositAccount(updated);
      setDeductions([]);
      const nextWd = Number(updated.refundedAmount) > 0 && Number(updated.availableBalance) === 0
        ? Number(updated.refundedAmount)
        : Number(updated.availableBalance);
      setWdAmount(nextWd > 0 ? nextWd : null);
      const txRes = await depositApi.listTransactions(agreement.id).catch(() => ({ items: [] }));
      setDepositTxs(Array.isArray(txRes?.items) ? txRes.items : []);
      message.success(
        `押金结算完成 · 抵扣 ${fmtMoney(updated.deductedAmount)}，可出款退款 ${fmtMoney(nextWd)}`,
      );
    } catch (err) {
      message.error(err instanceof Error ? err.message : '押金结算失败');
    } finally {
      setSettling(false);
    }
  };

  const handleCreateWithdraw = async () => {
    if (!agreement || !depositAccount) return;
    if (!wdPayeeName.trim()) {
      message.warning('请填写收款人姓名');
      return;
    }
    if (wdChannel === 'BANK_FALLBACK' && !wdPayeeAccount.trim()) {
      message.warning('银行代付渠道必须填写收款卡号');
      return;
    }
    setWdCreating(true);
    try {
      const res = await depositApi.createWithdraw(agreement.id, {
        amount: wdAmount ?? undefined,
        channel: wdChannel,
        payeeName: wdPayeeName.trim(),
        payeeAccount: wdPayeeAccount.trim(),
        payeeBankName: wdBankName.trim() || undefined,
        reason: `合同 ${agreement.agreementNo} 退租押金退回出款`,
      });
      setLastWithdraw(res);
      message.success(`已生成出款单 ${res.withdrawNo}（${WITHDRAW_STATUS_LABEL[res.status]?.label ?? res.status}），请至「财务与风控 → 提现双人复核」处理`);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '生成出款单失败');
    } finally {
      setWdCreating(false);
    }
  };

  const handoverColumns: ColumnsType<HandoverItemSummary> = [
    {
      title: '类别',
      dataIndex: 'itemType',
      key: 'itemType',
      width: 96,
      render: (v: string) => <Tag style={{ marginInlineEnd: 0 }}>{HANDOVER_ITEM_TYPE_LABEL[v] ?? v}</Tag>,
    },
    {
      title: '项目',
      dataIndex: 'itemName',
      key: 'itemName',
      ellipsis: true,
    },
    {
      title: '起 → 止',
      key: 'reading',
      width: 118,
      render: (_, r) => (
        <span className="alop-mono">
          {r.beforeValue || r.afterValue ? `${r.beforeValue ?? '-'} → ${r.afterValue ?? '-'}` : '定额'}
        </span>
      ),
    },
    {
      title: '金额',
      dataIndex: 'amount',
      key: 'amount',
      width: 96,
      render: (v: number) => <strong className="alop-mono">{fmtMoney(v)}</strong>,
    },
  ];

  const txColumns: ColumnsType<SecurityDepositTx> = [
    {
      title: '类型',
      dataIndex: 'transactionType',
      key: 'transactionType',
      width: 112,
      render: (v: string) => <Tag style={{ marginInlineEnd: 0 }}>{TX_TYPE_LABEL[v] ?? v}</Tag>,
    },
    {
      title: '金额',
      dataIndex: 'amount',
      key: 'amount',
      width: 100,
      render: (v: number, r) => (
        <strong
          className="alop-mono"
          style={{
            color: r.transactionType === 'DEDUCTION' || r.transactionType === 'REFUND_FAILED'
              ? '#b91c1c'
              : r.transactionType === 'REFUND_SUCCESS' || r.transactionType === 'REFUND_CONFIRMED' ? '#0f766e' : undefined,
          }}
        >
          {fmtMoney(v)}
        </strong>
      ),
    },
    {
      title: '说明',
      dataIndex: 'reason',
      key: 'reason',
      ellipsis: true,
      render: (v) => v || '-',
    },
    {
      title: '时间',
      dataIndex: 'occurredAt',
      key: 'occurredAt',
      width: 148,
      render: (v?: string | null) => (v ? v.replace('T', ' ').slice(0, 19) : '-'),
    },
  ];

  return (
    <Drawer
      title={`押金托管、验收抄表与出款闭环 · ${agreement?.agreementNo ?? ''}`}
      open={open}
      onClose={onClose}
      width={700}
    >
      {depositLoading ? (
        <div style={{ padding: 32, textAlign: 'center', color: 'var(--alop-ink-muted)' }}>加载押金与验收单中…</div>
      ) : depositError ? (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <div className="alop-callout alop-callout-info" style={{ gap: 8 }}>
            <WarningCircle size={18} />
            <span>{depositError}</span>
          </div>

          <PermissionGuard code="finance:deposit:settle">
            <div className="alop-panel" style={{ padding: 14, display: 'flex', flexDirection: 'column', gap: 12 }}>
              <Space size={6}>
                <ArrowsLeftRight size={16} />
                <strong>续租押金结转与补差工作台</strong>
                {agreement?.agreementType === 'RENEWAL' && (
                  <Tag color="purple" style={{ marginInlineEnd: 0 }}>续租合同</Tag>
                )}
              </Space>
              <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>
                续租时原合同在押押金可直接结转至新合同，避免「全额重收+全额退款」。若新合同押金提高，自动记为 <strong>待补交押金差额</strong> 并可选生成 <code>DEPOSIT_TOP_UP</code> 补差应收单。
              </div>

              <div style={{ display: 'grid', gridTemplateColumns: '1fr auto 1fr', gap: 8, alignItems: 'end' }}>
                <div>
                  <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>原合同 ID</div>
                  <Input
                    value={sourceAgIdInput}
                    onChange={(e) => setSourceAgIdInput(e.target.value)}
                    placeholder="如 988001"
                  />
                </div>
                <Button loading={sourceLookupBusy} onClick={() => void handleLookupSourceDeposit()}>
                  读取原押金
                </Button>
                <div>
                  <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>新合同应押金额 (¥)</div>
                  <InputNumber
                    style={{ width: '100%' }}
                    min={0}
                    precision={2}
                    value={newRequiredDeposit}
                    onChange={(v) => setNewRequiredDeposit(Number(v ?? 0))}
                  />
                </div>
              </div>

              {sourceDeposit && (
                <div
                  style={{
                    padding: '10px 12px',
                    borderRadius: 8,
                    background: carryoverPreview.shortfall > 0
                      ? '#fff7ed'
                      : (carryoverPreview.excess > 0 ? '#f0f9ff' : '#f0fdf4'),
                    border: `1px solid ${carryoverPreview.shortfall > 0
                      ? '#fed7aa'
                      : (carryoverPreview.excess > 0 ? '#bae6fd' : '#bbf7d0')}`,
                    fontSize: 12.5,
                    display: 'flex',
                    flexDirection: 'column',
                    gap: 4,
                  }}
                >
                  <div>
                    原合同 #{sourceDeposit.agreementId} 可用押金：<strong className="alop-mono">{fmtMoney(carryoverPreview.srcAvail)}</strong>
                    （状态：{DEPOSIT_STATUS_META[sourceDeposit.status]?.label ?? sourceDeposit.status}）
                  </div>
                  <div>
                    拟结转金额：<strong className="alop-mono">{fmtMoney(carryoverPreview.carried)}</strong>
                    {' · '}
                    {carryoverPreview.shortfall > 0 ? (
                      <span style={{ color: '#c2410c' }}>
                        <strong>押金提高，需补交差额 {fmtMoney(carryoverPreview.shortfall)}</strong>
                      </span>
                    ) : carryoverPreview.excess > 0 ? (
                      <span style={{ color: '#0369a1' }}>
                        <strong>押金降低，原账户留存可退差额 {fmtMoney(carryoverPreview.excess)}</strong>
                      </span>
                    ) : (
                      <span style={{ color: '#15803d' }}><strong>押金持平，无需补缴或退差</strong></span>
                    )}
                  </div>
                </div>
              )}

              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', fontSize: 12.5, flexWrap: 'wrap', gap: 8 }}>
                <Space size={8}>
                  <Switch size="small" checked={createTopUpRecv} onChange={setCreateTopUpRecv} />
                  <span>差额 &gt; 0 时自动生成 <code>DEPOSIT_TOP_UP</code> 补差应收单</span>
                </Space>
                {createTopUpRecv && (
                  <Input
                    size="small"
                    type="date"
                    value={topUpDueDate}
                    onChange={(e) => setTopUpDueDate(e.target.value)}
                    style={{ width: 140 }}
                  />
                )}
              </div>

              <Popconfirm
                title="确认执行续租押金结转？"
                description={`将从原合同 #${sourceAgIdInput} 结转 ${fmtMoney(carryoverPreview.carried)} 至当前合同，写入不可变审计日志。`}
                okText="确认结转"
                cancelText="取消"
                disabled={!sourceDeposit || carryoverPreview.carried <= 0}
                onConfirm={() => void handleExecuteCarryover()}
              >
                <Button
                  type="primary"
                  icon={<ArrowsLeftRight size={14} />}
                  loading={carryoverBusy}
                  disabled={!sourceDeposit || carryoverPreview.carried <= 0}
                >
                  执行续租押金结转
                </Button>
              </Popconfirm>

              {carryoverResult && (
                <div style={{ fontSize: 12, color: '#0f766e' }}>
                  已结转 {fmtMoney(carryoverResult.carryoverAmount)}
                  {carryoverResult.topUpReceivableNo ? `，生成补差应收单 ${carryoverResult.topUpReceivableNo}` : ''}
                </div>
              )}
            </div>
          </PermissionGuard>
        </div>
      ) : depositAccount ? (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <Descriptions size="small" bordered column={2}>
            <Descriptions.Item label="押金账户状态">
              <Tag color={DEPOSIT_STATUS_META[depositAccount.status]?.color ?? 'default'}>
                {DEPOSIT_STATUS_META[depositAccount.status]?.label ?? depositAccount.status}
              </Tag>
            </Descriptions.Item>
            <Descriptions.Item label="乐观锁版本">v{depositAccount.version}</Descriptions.Item>
            <Descriptions.Item label="应收 / 实收押金">
              <span className="alop-mono">
                {fmtMoney(depositAccount.requiredAmount)} / {fmtMoney(depositAccount.receivedAmount)}
              </span>
            </Descriptions.Item>
            <Descriptions.Item label="可用押金余额">
              <strong className="alop-mono" style={{ color: '#0f766e' }}>
                {fmtMoney(depositAccount.availableBalance)}
              </strong>
            </Descriptions.Item>
            <Descriptions.Item label="累计已抵扣">
              <span className="alop-mono">{fmtMoney(depositAccount.deductedAmount)}</span>
            </Descriptions.Item>
            <Descriptions.Item label="累计已退还">
              <span className="alop-mono">{fmtMoney(depositAccount.refundedAmount)}</span>
            </Descriptions.Item>
          </Descriptions>

          {/* 0. Renewal Deposit Top-Up Receipt Card (when requiredAmount > availableBalance) */}
          {depositAccount.status === 'TOP_UP_REQUIRED' && depositShortfall > 0 && (
            <PermissionGuard code="finance:deposit:settle">
              <div
                style={{
                  padding: 14,
                  borderRadius: 10,
                  background: '#fff7ed',
                  border: '1px solid #fdba74',
                  display: 'flex',
                  flexDirection: 'column',
                  gap: 10,
                }}
              >
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 6 }}>
                  <strong style={{ color: '#9a3412' }}>续租押金待补交差额</strong>
                  <Tag color="volcano" style={{ marginInlineEnd: 0 }}>
                    尚差 {fmtMoney(depositShortfall)}
                  </Tag>
                </div>
                <div style={{ fontSize: 12.5, color: '#7c2d12' }}>
                  新合同应押 <strong className="alop-mono">{fmtMoney(depositAccount.requiredAmount)}</strong>
                  {' − '}已结转/实收 <strong className="alop-mono">{fmtMoney(depositAccount.availableBalance)}</strong>
                  {' = '}待补交 <strong className="alop-mono">{fmtMoney(depositShortfall)}</strong>
                </div>
                <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', alignItems: 'center' }}>
                  <InputNumber
                    size="small"
                    min={0.01}
                    max={depositShortfall}
                    precision={2}
                    value={topUpAmount ?? depositShortfall}
                    onChange={(v) => setTopUpAmount(v ?? null)}
                    addonBefore="实收¥"
                    style={{ width: 150 }}
                  />
                  <Input
                    size="small"
                    value={topUpRef}
                    onChange={(e) => setTopUpRef(e.target.value)}
                    placeholder="银行回单/支付凭证号（幂等）"
                    style={{ width: 210 }}
                  />
                  <Popconfirm
                    title="确认登记续租押金补差实收？"
                    description={`金额 ${fmtMoney(topUpAmount ?? depositShortfall)}，足额后状态自动转为「在押托管」。`}
                    okText="确认入账"
                    cancelText="取消"
                    onConfirm={() => void handleRecordTopUpReceipt()}
                  >
                    <Button size="small" type="primary" loading={topUpBusy}>
                      登记补差实收
                    </Button>
                  </Popconfirm>
                </div>
              </div>
            </PermissionGuard>
          )}

          {/* 1. Move-out Handover Meter Reading Linkage */}
          <div className="alop-panel" style={{ padding: 14, display: 'flex', flexDirection: 'column', gap: 10 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8 }}>
              <Space size={6}>
                <Gauge size={16} />
                <strong>退租验收抄表与损耗联动</strong>
                {moveOutOrder && (
                  <Tag color="blue" style={{ marginInlineEnd: 0 }}>{moveOutOrder.handoverNo}</Tag>
                )}
              </Space>
              <Space size={6}>
                {!moveOutOrder ? (
                  <PermissionGuard code="agreement:terminate">
                    <Button size="small" loading={handoverBusy} onClick={() => void handleEnsureMoveOut()}>
                      创建退租验收单
                    </Button>
                  </PermissionGuard>
                ) : (
                  <Button
                    size="small"
                    type="primary"
                    ghost
                    icon={<ArrowRight size={13} />}
                    disabled={handoverItems.length === 0 || Number(depositAccount.availableBalance) <= 0}
                    onClick={handleImportHandoverToDeductions}
                  >
                    一键带入扣款项（{fmtMoney(handoverTotal)}）
                  </Button>
                )}
              </Space>
            </div>

            {moveOutOrder && (
              <>
                <Table<HandoverItemSummary>
                  size="small"
                  rowKey="id"
                  columns={handoverColumns}
                  dataSource={handoverItems}
                  pagination={false}
                  locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无抄表/损耗明细" /> }}
                />
                <PermissionGuard code="agreement:terminate">
                  <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6, alignItems: 'center', paddingTop: 4 }}>
                    <Select
                      size="small"
                      value={meterType}
                      onChange={(v) => {
                        setMeterType(v);
                        if (v === 'WATER_METER') { setMeterName('水表退租抄表'); setUnitPrice(4.5); }
                        else if (v === 'ELECTRIC_METER') { setMeterName('电表退租抄表'); setUnitPrice(0.85); }
                        else if (v === 'GAS_METER') { setMeterName('燃气退租抄表'); setUnitPrice(3.2); }
                        else if (v === 'CLEANING') { setMeterName('深度保洁费'); setUnitPrice(null); }
                        else { setMeterName('墙面/家具损耗'); setUnitPrice(null); }
                      }}
                      style={{ width: 108 }}
                      options={Object.entries(HANDOVER_ITEM_TYPE_LABEL).map(([value, label]) => ({ value, label }))}
                    />
                    <Input
                      size="small"
                      value={meterName}
                      onChange={(e) => setMeterName(e.target.value)}
                      placeholder="项目名称"
                      style={{ width: 130 }}
                    />
                    <Input
                      size="small"
                      value={beforeVal}
                      onChange={(e) => setBeforeVal(e.target.value)}
                      placeholder="起度"
                      style={{ width: 70 }}
                    />
                    <Input
                      size="small"
                      value={afterVal}
                      onChange={(e) => setAfterVal(e.target.value)}
                      placeholder="止度"
                      style={{ width: 70 }}
                    />
                    <InputNumber
                      size="small"
                      min={0}
                      step={0.1}
                      value={unitPrice}
                      onChange={(v) => setUnitPrice(v ?? null)}
                      placeholder="单价"
                      style={{ width: 74 }}
                    />
                    <InputNumber
                      size="small"
                      min={0}
                      precision={2}
                      value={directAmt}
                      onChange={(v) => setDirectAmt(v ?? null)}
                      placeholder="定额¥"
                      style={{ width: 78 }}
                    />
                    <Button
                      size="small"
                      icon={<Plus size={12} />}
                      loading={handoverBusy}
                      onClick={() => void handleAddMeterItem()}
                    >
                      录入{meterPreviewAmount != null ? `(${fmtMoney(meterPreviewAmount)})` : ''}
                    </Button>
                  </div>
                  {activeTariffs.length > 0 && (
                    <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6, alignItems: 'center', fontSize: 12 }}>
                      <span style={{ color: 'var(--alop-ink-muted)' }}>费率引用：</span>
                      {activeTariffs.slice(0, 4).map((t) => {
                        const firstRate = t.tiers[0]?.unitPrice;
                        if (firstRate == null) return null;
                        return (
                          <Tag
                            key={t.id}
                            color="blue"
                            style={{ cursor: 'pointer', marginInlineEnd: 0 }}
                            onClick={() => {
                              setUnitPrice(Number(firstRate));
                              if (t.utilityType === 'WATER') { setMeterType('WATER_METER'); setMeterName(`${t.tariffName}抄表`); }
                              else if (t.utilityType === 'ELECTRICITY') { setMeterType('ELECTRIC_METER'); setMeterName(`${t.tariffName}抄表`); }
                              else if (t.utilityType === 'GAS') { setMeterType('GAS_METER'); setMeterName(`${t.tariffName}抄表`); }
                              message.success(`已填入「${t.tariffName}」基准单价 ¥${Number(firstRate)}/${t.unitCode}`);
                            }}
                          >
                            {t.tariffName.slice(0, 10)} ¥{Number(firstRate)}
                          </Tag>
                        );
                      })}
                    </div>
                  )}
                </PermissionGuard>
              </>
            )}
          </div>

          {/* 2. Deposit Deduction & Settlement */}
          {Number(depositAccount.availableBalance) > 0 && (
            <PermissionGuard code="finance:deposit:settle">
              <div className="alop-panel" style={{ padding: 14, display: 'flex', flexDirection: 'column', gap: 12 }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <strong>发起退租抵扣与结算</strong>
                  <Button
                    size="small"
                    icon={<Plus size={13} />}
                    onClick={() =>
                      setDeductions((prev) => [
                        ...prev,
                        { key: String(Date.now() + prev.length), receivableId: 0, amount: 0 },
                      ])
                    }
                  >
                    手动添加扣款项
                  </Button>
                </div>

                {deductions.map((item) => (
                  <Space key={item.key} align="center" wrap>
                    <span style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>
                      {item.label ? item.label : '应收单 ID'}
                    </span>
                    <InputNumber
                      min={0}
                      size="small"
                      value={item.receivableId}
                      onChange={(v) =>
                        setDeductions((prev) =>
                          prev.map((d) => (d.key === item.key ? { ...d, receivableId: Number(v ?? 0) } : d)),
                        )
                      }
                      style={{ width: 120 }}
                    />
                    <span style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>抵扣 (¥)</span>
                    <InputNumber
                      min={0}
                      precision={2}
                      size="small"
                      value={item.amount}
                      onChange={(v) =>
                        setDeductions((prev) =>
                          prev.map((d) => (d.key === item.key ? { ...d, amount: Number(v ?? 0) } : d)),
                        )
                      }
                      style={{ width: 120 }}
                    />
                    <Button
                      size="small"
                      danger
                      icon={<Trash size={13} />}
                      onClick={() => setDeductions((prev) => prev.filter((d) => d.key !== item.key))}
                    />
                  </Space>
                ))}

                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', fontSize: 13 }}>
                  <span>结算同时释放剩余押金待退金额</span>
                  <Switch checked={refundRemaining} onChange={setRefundRemaining} />
                </div>

                <Input
                  value={settleReason}
                  onChange={(e) => setSettleReason(e.target.value)}
                  placeholder="填写退租结算备注（写入不可变 audit_log）"
                />

                <div
                  style={{
                    display: 'flex',
                    justifyContent: 'space-between',
                    padding: '10px 12px',
                    borderRadius: 8,
                    background: overDeducted ? '#fff1f0' : 'var(--alop-surface-subtle, #f8fafc)',
                    border: `1px solid ${overDeducted ? '#ffa39e' : 'var(--alop-border)'}`,
                    fontSize: 13,
                  }}
                >
                  <span>
                    扣款合计：<strong className="alop-mono">{fmtMoney(deductionTotal)}</strong>
                  </span>
                  <span>
                    预计应退：
                    <strong className="alop-mono" style={{ color: overDeducted ? '#cf1322' : '#0f766e' }}>
                      {overDeducted ? '余额不足' : fmtMoney(estimatedRefund)}
                    </strong>
                  </span>
                </div>

                <Popconfirm
                  title="确认执行退租押金结算？"
                  description={`抵扣 ${fmtMoney(deductionTotal)}，应退 ${fmtMoney(estimatedRefund)}；操作写入不可变审计日志。`}
                  okText="确认结算"
                  cancelText="取消"
                  disabled={overDeducted}
                  onConfirm={() => void handleSettleDeposit()}
                >
                  <Button type="primary" loading={settling} disabled={overDeducted}>
                    执行押金结算
                  </Button>
                </Popconfirm>
              </div>
            </PermissionGuard>
          )}

          {/* 3. One-click Bridge to alop-payment DEPOSIT_REFUND withdraw_order */}
          {depositAccount.status === 'CLOSED' ? (
            <div
              style={{
                padding: '10px 14px',
                borderRadius: 8,
                background: '#f0fdf4',
                border: '1px solid #bbf7d0',
                fontSize: 12.5,
                color: '#166534',
              }}
            >
              该押金账户已出款结清（CLOSED），无需重复生成 DEPOSIT_REFUND 出款单。
            </div>
          ) : refundableForWithdraw > 0 && (
            <PermissionGuard code="finance:deposit:refund">
              <div className="alop-panel" style={{ padding: 14, display: 'flex', flexDirection: 'column', gap: 10 }}>
                <Space size={6}>
                  <Bank size={16} />
                  <strong>一键生成 DEPOSIT_REFUND 待复核出款单</strong>
                  <Tag color="orange" style={{ marginInlineEnd: 0 }}>直连 alop-payment</Tag>
                </Space>
                <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>
                  通过内部鉴权 API 推送至 `alop-payment`（禁止跨库直写）；`BANK_FALLBACK` 渠道或 ≥¥5,000 自动进入双人复核队列。
                </div>

                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8 }}>
                  <Select
                    size="small"
                    value={wdChannel}
                    onChange={setWdChannel}
                    options={[
                      { value: 'BANK_FALLBACK', label: '银行代付（强制双人复核）' },
                      { value: 'WECHAT_TRANSFER', label: '微信商家转账' },
                      { value: 'ALIPAY_TRANSFER', label: '支付宝转账' },
                    ]}
                  />
                  <InputNumber
                    size="small"
                    min={0.01}
                    max={refundableForWithdraw}
                    precision={2}
                    value={wdAmount}
                    onChange={(v) => setWdAmount(v ?? null)}
                    addonBefore="出款¥"
                    style={{ width: '100%' }}
                  />
                  <Input
                    size="small"
                    value={wdPayeeName}
                    onChange={(e) => setWdPayeeName(e.target.value)}
                    placeholder="收款人实名"
                  />
                  <Input
                    size="small"
                    value={wdPayeeAccount}
                    onChange={(e) => setWdPayeeAccount(e.target.value)}
                    placeholder="收款银行卡号/账号"
                  />
                  <Input
                    size="small"
                    value={wdBankName}
                    onChange={(e) => setWdBankName(e.target.value)}
                    placeholder="开户行（如招商银行）"
                    style={{ gridColumn: '1 / -1' }}
                  />
                </div>

                <Popconfirm
                  title="确认推送押金退款出款单？"
                  description={`金额 ${fmtMoney(wdAmount ?? refundableForWithdraw)}，将生成幂等 DEPOSIT_REFUND 出款单并写入审计日志。`}
                  okText="确认生成"
                  cancelText="取消"
                  onConfirm={() => void handleCreateWithdraw()}
                >
                  <Button type="primary" loading={wdCreating} icon={<Bank size={14} />}>
                    生成 DEPOSIT_REFUND 待复核出款单
                  </Button>
                </Popconfirm>

                {lastWithdraw && (
                  <div
                    style={{
                      padding: '8px 12px',
                      borderRadius: 8,
                      background: '#f0fdfa',
                      border: '1px solid #99f6e4',
                      fontSize: 12,
                      display: 'flex',
                      justifyContent: 'space-between',
                      alignItems: 'center',
                    }}
                  >
                    <span>
                      已创建出款单：<strong className="alop-mono">{lastWithdraw.withdrawNo}</strong>（{fmtMoney(lastWithdraw.amount)}）
                    </span>
                    <Tag color={WITHDRAW_STATUS_LABEL[lastWithdraw.status]?.color ?? 'orange'} style={{ marginInlineEnd: 0 }}>
                      {WITHDRAW_STATUS_LABEL[lastWithdraw.status]?.label ?? lastWithdraw.status}
                    </Tag>
                  </div>
                )}
              </div>
            </PermissionGuard>
          )}

          <Divider style={{ margin: '4px 0' }} />
          <div>
            <div style={{ fontWeight: 600, marginBottom: 8 }}>押金变动明细（{depositTxs.length}）</div>
            <Table<SecurityDepositTx>
              size="small"
              rowKey="id"
              columns={txColumns}
              dataSource={depositTxs}
              pagination={false}
              locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无押金流水" /> }}
            />
          </div>
        </div>
      ) : null}
    </Drawer>
  );
};
