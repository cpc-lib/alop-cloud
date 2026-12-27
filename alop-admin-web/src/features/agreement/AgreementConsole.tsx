import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  App as AntApp,
  Button,
  Descriptions,
  Drawer,
  Empty,
  Input,
  InputNumber,
  Popconfirm,
  Select,
  Space,
  Steps,
  Switch,
  Table,
  Tag,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  CheckCircle,
  FileText,
  PaperPlaneTilt,
  PenNib,
  Plus,
  Trash,
  Wallet,
  WarningCircle,
  XCircle,
} from '@phosphor-icons/react';
import {
  agreementApi,
  depositApi,
  reservationApi,
  type AgreementListItem,
  type SecurityDepositAccount,
  type SecurityDepositTx,
} from '@/api/business';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { PermissionGuard } from '@/permissions/PermissionProvider';
import { useLeasingFlowStore } from '@/stores/leasingFlowStore';

type AgreementStage =
  | ''
  | 'DRAFT'
  | 'SUBMITTED'
  | 'PENDING_APPROVAL'
  | 'APPROVING'
  | 'APPROVED'
  | 'WAITING_SIGNATURE'
  | 'SIGNED'
  | 'ACTIVE'
  | 'EFFECTIVE'
  | 'EXPIRING'
  | 'TERMINATING'
  | 'EXPIRED'
  | 'TERMINATED'
  | 'CLOSED';

interface DeductionDraft {
  key: string;
  receivableId: number;
  amount: number;
}

const AGREEMENT_STATUS_META: Record<string, { label: string; color: string }> = {
  DRAFT: { label: '草稿', color: 'default' },
  SUBMITTED: { label: '审批中', color: 'processing' },
  PENDING_APPROVAL: { label: '审批中', color: 'processing' },
  APPROVING: { label: '审批中', color: 'processing' },
  APPROVED: { label: '待签署', color: 'cyan' },
  WAITING_SIGNATURE: { label: '待签署', color: 'cyan' },
  SIGNED: { label: '已签署', color: 'blue' },
  ACTIVE: { label: '履约中', color: 'green' },
  EFFECTIVE: { label: '履约中', color: 'green' },
  EXPIRING: { label: '即将到期', color: 'gold' },
  TERMINATING: { label: '退租结算中', color: 'orange' },
  EXPIRED: { label: '已到期', color: 'default' },
  TERMINATED: { label: '已终止', color: 'red' },
  CLOSED: { label: '已结清关闭', color: 'purple' },
};

const DEPOSIT_STATUS_META: Record<string, { label: string; color: string }> = {
  HELD: { label: '在押托管', color: 'blue' },
  PARTIALLY_DEDUCTED: { label: '部分抵扣', color: 'orange' },
  REFUNDING: { label: '退款中', color: 'cyan' },
  REFUNDED: { label: '已全额退还', color: 'green' },
  CLOSED: { label: '已结清', color: 'purple' },
};

const TX_TYPE_LABEL: Record<string, string> = {
  RECEIPT: '押金收取',
  DEDUCTION: '违约/损耗抵扣',
  REFUND_SUCCESS: '押金退还',
  REFUND_RESERVE: '退款冻结',
  REFUND_RELEASE: '冻结释放',
};

function canTerminateStatus(status: string): boolean {
  return ['EFFECTIVE', 'EXPIRING', 'SIGNED', 'ACTIVE'].includes(status);
}

function fmtMoney(v?: number | null): string {
  return `¥${Number(v ?? 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
}

export const AgreementConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const flow = useLeasingFlowStore();
  const [reservationId, setReservationId] = useState(flow.reservationId || '1001');
  const [agreementNo, setAgreementNo] = useState(flow.agreementNo || 'AG-2026-001');
  const [agreementId, setAgreementId] = useState(flow.agreementId || '');
  const [agreementStatus, setAgreementStatus] = useState<AgreementStage>(
    (flow.agreementStatus || '') as AgreementStage,
  );
  const [version, setVersion] = useState(0);

  // Real tenant agreement ledger
  const [agreements, setAgreements] = useState<AgreementListItem[]>([]);
  const [statusFilter, setStatusFilter] = useState<string>('');
  const [loadingList, setLoadingList] = useState(false);

  // Move-out Deposit Settlement Drawer state
  const [settleDrawerOpen, setSettleDrawerOpen] = useState(false);
  const [activeAgreement, setActiveAgreement] = useState<AgreementListItem | null>(null);
  const [depositAccount, setDepositAccount] = useState<SecurityDepositAccount | null>(null);
  const [depositTxs, setDepositTxs] = useState<SecurityDepositTx[]>([]);
  const [depositLoading, setDepositLoading] = useState(false);
  const [depositError, setDepositError] = useState('');
  const [deductions, setDeductions] = useState<DeductionDraft[]>([]);
  const [refundRemaining, setRefundRemaining] = useState(true);
  const [settleReason, setSettleReason] = useState('退租验收结算及剩余押金原路退回');
  const [settling, setSettling] = useState(false);
  const [closeReason, setCloseReason] = useState('NORMAL_EXPIRY');

  useEffect(() => {
    if (flow.reservationId) setReservationId(flow.reservationId);
  }, [flow.reservationId]);

  const loadAgreements = useCallback(async () => {
    setLoadingList(true);
    try {
      const res = await agreementApi.listAgreements(statusFilter || undefined, 50);
      setAgreements(Array.isArray(res?.items) ? res.items : []);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '加载合同台账失败');
      setAgreements([]);
    } finally {
      setLoadingList(false);
    }
  }, [message, statusFilter]);

  useEffect(() => {
    void loadAgreements();
  }, [loadAgreements]);

  const loadDepositDetail = useCallback(async (agId: number) => {
    setDepositLoading(true);
    setDepositError('');
    try {
      const [acct, txRes] = await Promise.all([
        depositApi.getByAgreement(agId),
        depositApi.listTransactions(agId).catch(() => ({ items: [] })),
      ]);
      setDepositAccount(acct);
      setDepositTxs(Array.isArray(txRes?.items) ? txRes.items : []);
    } catch (err) {
      setDepositAccount(null);
      setDepositTxs([]);
      setDepositError(err instanceof Error ? err.message : '暂未查到该合同的押金托管账户');
    } finally {
      setDepositLoading(false);
    }
  }, []);

  const openSettleDrawer = (row: AgreementListItem) => {
    setActiveAgreement(row);
    setDeductions([]);
    setRefundRemaining(true);
    setSettleReason('退租验收结算及剩余押金原路退回');
    setSettleDrawerOpen(true);
    void loadDepositDetail(row.id);
  };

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

  const handleCancelReservation = async () => {
    try {
      await reservationApi.cancelReservation(reservationId, 0);
      flow.setReservation(reservationId, flow.reservationNo || `RES-${reservationId}`, 'CANCELLED');
      message.success('关联预订已取消并释放档期');
    } catch (err) {
      message.error(err instanceof Error ? err.message : '取消预订失败');
    }
  };

  const handleCreateAgreement = async () => {
    try {
      const res = (await agreementApi.createAgreement({
        agreementNo,
        agreementType: 'LEASE',
        customerId: Number(flow.customerId || 501),
        quotationVersionId: 601,
        reservationId: Number(reservationId),
        startTime: '2026-12-20T00:00:00Z',
        endTime: '2027-12-20T00:00:00Z',
        currency: 'CNY',
        totalAmount: 120000,
        depositAmount: 20000,
      })) as { id?: number | string; agreementId?: number | string; version?: number };
      const idStr = String(res?.id ?? res?.agreementId ?? '');
      if (idStr) setAgreementId(idStr);
      setVersion(typeof res?.version === 'number' ? res.version : 0);
      setAgreementStatus('DRAFT');
      flow.setAgreement(idStr, agreementNo, 'DRAFT');
      message.success(`合同草稿 ${agreementNo} 已创建`);
      void loadAgreements();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '创建合同失败');
    }
  };

  const handleSubmitAgreement = async (id: string | number = agreementId, ver = version) => {
    if (!id) return;
    try {
      const res = (await agreementApi.submitAgreement(id, ver)) as { version?: number };
      setVersion(typeof res?.version === 'number' ? res.version : ver + 1);
      setAgreementStatus('SUBMITTED');
      flow.setAgreement(String(id), agreementNo, 'APPROVING');
      message.success('合同已提交审批');
      void loadAgreements();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '提交审批失败');
    }
  };

  const handleSignAgreement = async (id: string | number = agreementId, ver = version) => {
    if (!id) return;
    try {
      const res = (await agreementApi.signAgreement(
        id,
        ver,
        `SIGN-${Date.now()}`,
      )) as { version?: number; status?: AgreementStage };
      const nextStatus: AgreementStage = (res?.status || 'SIGNED') as AgreementStage;
      setVersion(typeof res?.version === 'number' ? res.version : ver + 1);
      setAgreementStatus(nextStatus);
      flow.setAgreement(String(id), agreementNo, 'SIGNED');
      message.success('合同签署成功，已冻结快照并锁定房源占用');
      void loadAgreements();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '签署失败');
    }
  };

  const handleTerminate = async (row: AgreementListItem) => {
    try {
      await agreementApi.terminateAgreement(row.id, row.version);
      message.success(`合同 ${row.agreementNo} 已发起退租，进入退租结算中`);
      setAgreementStatus('TERMINATING');
      await loadAgreements();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '发起退租失败');
    }
  };

  const handleClose = async (row: AgreementListItem) => {
    try {
      await agreementApi.closeAgreement(row.id, row.version, closeReason);
      message.success(`合同 ${row.agreementNo} 已通过财务门禁并结清关闭`);
      setAgreementStatus('CLOSED');
      await loadAgreements();
    } catch (err) {
      const msg = err instanceof Error ? err.message : '关闭合同失败';
      message.error(`关闭被门禁拦截：${msg}`);
    }
  };

  const handleSettleDeposit = async () => {
    if (!activeAgreement || !depositAccount) return;
    if (overDeducted) {
      message.warning('扣款合计超过当前可用押金余额');
      return;
    }
    const validDeductions = deductions
      .filter((d) => d.amount > 0)
      .map((d) => ({ receivableId: d.receivableId, amount: d.amount }));
    setSettling(true);
    try {
      const updated = await depositApi.settle(activeAgreement.id, {
        version: depositAccount.version,
        deductions: validDeductions,
        refundRemaining,
        reason: settleReason.trim() || '退租押金结算',
      });
      setDepositAccount(updated);
      setDeductions([]);
      const txRes = await depositApi.listTransactions(activeAgreement.id).catch(() => ({ items: [] }));
      setDepositTxs(Array.isArray(txRes?.items) ? txRes.items : []);
      message.success(
        `押金结算完成 · 当前余额 ${fmtMoney(updated.availableBalance)}（状态：${DEPOSIT_STATUS_META[updated.status]?.label ?? updated.status}）`,
      );
    } catch (err) {
      message.error(err instanceof Error ? err.message : '押金结算失败');
    } finally {
      setSettling(false);
    }
  };

  const columns: ColumnsType<AgreementListItem> = [
    {
      title: '合同编号',
      dataIndex: 'agreementNo',
      key: 'agreementNo',
      width: 170,
      render: (val: string, row) => (
        <div>
          <strong className="alop-mono">{val}</strong>
          <div style={{ fontSize: 11, color: 'var(--alop-ink-muted)' }}>
            #{row.id} · 客户 #{row.customerId} · v{row.version}
          </div>
        </div>
      ),
    },
    {
      title: '租期总额 / 押金',
      key: 'amounts',
      width: 168,
      render: (_, row) => (
        <span className="alop-mono">
          {fmtMoney(row.totalAmount)} / <strong>{fmtMoney(row.depositAmount)}</strong>
        </span>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 112,
      render: (val: string) => {
        const meta = AGREEMENT_STATUS_META[val] ?? { label: val, color: 'default' };
        return <Tag color={meta.color} style={{ marginInlineEnd: 0 }}>{meta.label}</Tag>;
      },
    },
    {
      title: '操作',
      key: 'actions',
      width: 280,
      render: (_, row) => (
        <Space size={6} wrap>
          {row.status === 'DRAFT' && (
            <PermissionGuard code="agreement:approve">
              <Button size="small" onClick={() => void handleSubmitAgreement(row.id, row.version)}>
                提交审批
              </Button>
            </PermissionGuard>
          )}
          {row.status === 'SUBMITTED' && (
            <PermissionGuard code="agreement:sign">
              <Button size="small" type="primary" onClick={() => void handleSignAgreement(row.id, row.version)}>
                签署
              </Button>
            </PermissionGuard>
          )}
          {canTerminateStatus(row.status) && (
            <PermissionGuard code="agreement:terminate">
              <Popconfirm
                title="发起退租申请？"
                description={`合同 ${row.agreementNo} 将进入「退租结算中 (TERMINATING)」，后续须完成押金结算并通过财务门禁方可关闭。`}
                okText="确认退租"
                cancelText="取消"
                onConfirm={() => void handleTerminate(row)}
              >
                <Button size="small" danger>
                  发起退租
                </Button>
              </Popconfirm>
            </PermissionGuard>
          )}
          <PermissionGuard code="finance:deposit:view">
            <Button
              size="small"
              icon={<Wallet size={13} />}
              onClick={() => openSettleDrawer(row)}
            >
              押金结算
            </Button>
          </PermissionGuard>
          {row.status === 'TERMINATING' && (
            <PermissionGuard code="agreement:terminate">
              <Popconfirm
                title="关闭合同（触发财务结清门禁）？"
                description="alop-agreement 将实时调用 alop-finance 校验是否存在未结应收或 CRITICAL 对账异常（fail-closed）。"
                okText="校验并关闭"
                cancelText="取消"
                onConfirm={() => void handleClose(row)}
              >
                <Button size="small" type="primary" icon={<CheckCircle size={13} />}>
                  关闭合同
                </Button>
              </Popconfirm>
            </PermissionGuard>
          )}
        </Space>
      ),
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
          style={{ color: r.transactionType === 'DEDUCTION' ? '#b91c1c' : r.transactionType === 'REFUND_SUCCESS' ? '#0f766e' : undefined }}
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
      width: 150,
      render: (v?: string | null) => (v ? v.replace('T', ' ').slice(0, 19) : '-'),
    },
  ];

  const stageOrder: AgreementStage[] = ['DRAFT', 'APPROVING', 'SIGNED', 'EFFECTIVE', 'TERMINATING', 'CLOSED'];
  const normalizedStage: AgreementStage =
    agreementStatus === 'ACTIVE'
      ? 'EFFECTIVE'
      : agreementStatus === 'PENDING_APPROVAL' || agreementStatus === 'SUBMITTED'
        ? 'APPROVING'
        : agreementStatus;
  const currentStep = Math.max(0, stageOrder.indexOf(normalizedStage));

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<FileText size={20} weight="duotone" />}
        title="合同履约、退租与押金结算工作台"
        code="Agreement & Deposit Settlement"
        description="覆盖合同起草审批签署、退租发起（EFFECTIVE/EXPIRING → TERMINATING）、押金多笔抵扣结算与财务 fail-closed 关闭门禁。"
      />

      <div className="alop-panel">
        <div className="alop-toolbar">
          <h2 className="alop-page-h2">租赁合同台账（{agreements.length}）</h2>
          <Space>
            <Select
              size="small"
              value={statusFilter}
              onChange={setStatusFilter}
              style={{ width: 140 }}
              options={[
                { value: '', label: '全部状态' },
                { value: 'DRAFT', label: '草稿' },
                { value: 'PENDING_APPROVAL', label: '审批中' },
                { value: 'SIGNED', label: '已签署' },
                { value: 'EFFECTIVE', label: '履约中 (EFFECTIVE)' },
                { value: 'ACTIVE', label: '履约中 (ACTIVE)' },
                { value: 'TERMINATING', label: '退租结算中' },
                { value: 'CLOSED', label: '已结清关闭' },
              ]}
            />
            <Select
              size="small"
              value={closeReason}
              onChange={setCloseReason}
              style={{ width: 140 }}
              options={[
                { value: 'NORMAL_EXPIRY', label: '到期正常退租' },
                { value: 'EARLY_TERMINATION', label: '提前协商退租' },
                { value: 'BREACH_TERMINATION', label: '违约清退' },
              ]}
            />
            <Button size="small" icon={<ArrowClockwise size={14} />} loading={loadingList} onClick={() => void loadAgreements()}>
              刷新
            </Button>
          </Space>
        </div>

        <Table<AgreementListItem>
          size="middle"
          rowKey="id"
          columns={columns}
          dataSource={agreements}
          loading={loadingList}
          scroll={{ x: 'max-content' }}
          pagination={{ pageSize: 8, hideOnSinglePage: true }}
          locale={{
            emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无符合条件的合同记录" />,
          }}
        />
      </div>

      <div className="alop-split-grid">
        <div className="alop-panel">
          <div className="alop-toolbar">
            <h2 className="alop-page-h2">快速起草与签署</h2>
            <Tag color={AGREEMENT_STATUS_META[agreementStatus]?.color ?? 'default'}>
              {AGREEMENT_STATUS_META[agreementStatus]?.label || '待起草'}
            </Tag>
          </div>

          <div className="alop-form-stack">
            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="ag-resv-id">预订 ID</label>
                <input
                  id="ag-resv-id"
                  value={reservationId}
                  onChange={(e) => setReservationId(e.target.value)}
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="ag-no">合同编号</label>
                <input
                  id="ag-no"
                  value={agreementNo}
                  onChange={(e) => setAgreementNo(e.target.value)}
                />
              </div>
            </div>

            <div className="alop-btn-row">
              <PermissionGuard code="agreement:create">
                <button type="button" className="alop-action-primary" onClick={() => void handleCreateAgreement()}>
                  <FileText size={15} />
                  <span>创建合同草稿</span>
                </button>
              </PermissionGuard>
              <PermissionGuard code="agreement:approve">
                <button type="button" onClick={() => void handleSubmitAgreement()} disabled={!agreementId}>
                  <PaperPlaneTilt size={15} />
                  <span>提交审批</span>
                </button>
              </PermissionGuard>
              <PermissionGuard code="agreement:sign">
                <button type="button" onClick={() => void handleSignAgreement()} disabled={!agreementId}>
                  <PenNib size={15} />
                  <span>电子签署</span>
                </button>
              </PermissionGuard>
              <PermissionGuard code="reservation:confirm">
                <button type="button" className="alop-action-danger" onClick={() => void handleCancelReservation()}>
                  <XCircle size={15} />
                  <span>取消预订</span>
                </button>
              </PermissionGuard>
            </div>
          </div>
        </div>

        <div className="alop-panel">
          <div className="alop-toolbar" style={{ marginBottom: 14 }}>
            <h2 className="alop-page-h2">履约与退租状态机</h2>
          </div>
          <Steps
            direction="vertical"
            size="small"
            current={agreementStatus ? currentStep : 0}
            items={[
              { title: '合同起草 (DRAFT)', description: '关联预订与多资源条款' },
              { title: '流程审批 (APPROVING)', description: '工作流审批与风控校验' },
              { title: '电子签署 (SIGNED)', description: '冻结不可变快照并确认占档' },
              { title: '生效履约 (EFFECTIVE)', description: '入住交房、水电抄表与账单计划' },
              { title: '退租结算 (TERMINATING)', description: '交割验收、押金抵扣与应退余额计算' },
              { title: '财务结清关闭 (CLOSED)', description: '通过 alop-finance close-readiness 门禁后归档' },
            ]}
          />
        </div>
      </div>

      <Drawer
        title={`押金托管与退租结算 · ${activeAgreement?.agreementNo ?? ''}`}
        open={settleDrawerOpen}
        onClose={() => setSettleDrawerOpen(false)}
        width={620}
      >
        {depositLoading ? (
          <div style={{ padding: 32, textAlign: 'center', color: 'var(--alop-ink-muted)' }}>加载押金账户中…</div>
        ) : depositError ? (
          <div className="alop-callout alop-callout-info" style={{ gap: 8 }}>
            <WarningCircle size={18} />
            <span>{depositError}</span>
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
                      添加扣款项（欠租/损耗/水电）
                    </Button>
                  </div>

                  {deductions.map((item) => (
                    <Space key={item.key} align="center" wrap>
                      <span style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>应收单 ID</span>
                      <InputNumber
                        min={0}
                        size="small"
                        value={item.receivableId}
                        onChange={(v) =>
                          setDeductions((prev) =>
                            prev.map((d) => (d.key === item.key ? { ...d, receivableId: Number(v ?? 0) } : d)),
                          )
                        }
                        style={{ width: 140 }}
                      />
                      <span style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>抵扣金额 (¥)</span>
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
                        style={{ width: 130 }}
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
                    <span>退回剩余押金</span>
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
                      预计退还：
                      <strong className="alop-mono" style={{ color: overDeducted ? '#cf1322' : '#0f766e' }}>
                        {overDeducted ? '余额不足' : fmtMoney(estimatedRefund)}
                      </strong>
                    </span>
                  </div>

                  <Popconfirm
                    title="确认执行退租押金结算？"
                    description={`抵扣 ${fmtMoney(deductionTotal)}，退还 ${fmtMoney(estimatedRefund)}；操作写入审计日志。`}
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
    </section>
  );
};
