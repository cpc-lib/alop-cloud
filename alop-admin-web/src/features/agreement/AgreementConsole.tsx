import React, { useCallback, useEffect, useState } from 'react';
import {
  App as AntApp,
  Button,
  Empty,
  Popconfirm,
  Select,
  Space,
  Steps,
  Table,
  Tag,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  Calculator,
  CheckCircle,
  FileText,
  Gavel,
  PaperPlaneTilt,
  PenNib,
  Wallet,
  XCircle,
} from '@phosphor-icons/react';
import {
  agreementApi,
  reservationApi,
  type AgreementListItem,
} from '@/api/business';
import { billingRuleApi, type RentPricingRuleItem } from '@/api/finance';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { DepositSettlementDrawer } from '@/features/agreement/DepositSettlementDrawer';
import { RenewalPrelistDrawer } from '@/features/agreement/RenewalPrelistDrawer';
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

  // Rent pricing rule binding for quick draft calculation
  const [rentRules, setRentRules] = useState<RentPricingRuleItem[]>([]);
  const [selectedRuleId, setSelectedRuleId] = useState<number | undefined>(undefined);
  const [draftAreaSqm, setDraftAreaSqm] = useState('100');
  const [draftStartDate, setDraftStartDate] = useState('2027-01-01');
  const [draftEndDate, setDraftEndDate] = useState('2027-12-31');
  const [draftTotalAmount, setDraftTotalAmount] = useState('120000');
  const [draftDepositAmount, setDraftDepositAmount] = useState('20000');
  const [simulatingDraft, setSimulatingDraft] = useState(false);

  // Real tenant agreement ledger
  const [agreements, setAgreements] = useState<AgreementListItem[]>([]);
  const [statusFilter, setStatusFilter] = useState<string>('');
  const [loadingList, setLoadingList] = useState(false);

  // Move-out Deposit Settlement & Renewal/Pre-listing drawers
  const [settleDrawerOpen, setSettleDrawerOpen] = useState(false);
  const [renewalDrawerOpen, setRenewalDrawerOpen] = useState(false);
  const [activeAgreement, setActiveAgreement] = useState<AgreementListItem | null>(null);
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

  useEffect(() => {
    billingRuleApi
      .listRentRules('ACTIVE')
      .then((res) => setRentRules(Array.isArray(res?.items) ? res.items : []))
      .catch(() => setRentRules([]));
  }, []);

  const handleApplyRentRule = async () => {
    if (!selectedRuleId) {
      message.warning('请先选择一条租金规则模板');
      return;
    }
    setSimulatingDraft(true);
    try {
      const sim = await billingRuleApi.simulateRentSchedule({
        ruleId: selectedRuleId,
        areaSqm: Number(draftAreaSqm || 100),
        startDate: draftStartDate,
        endDate: draftEndDate,
      });
      setDraftTotalAmount(String(sim.totalPayableAmount));
      const suggestedDeposit = Number((Number(sim.baseMonthlyRent) * 2).toFixed(2));
      setDraftDepositAmount(String(suggestedDeposit));
      message.success(
        `已按规则测算：${sim.periodCount} 期总租金 ${fmtMoney(sim.totalPayableAmount)}，建议押金（2个月）${fmtMoney(suggestedDeposit)}`,
      );
    } catch (err) {
      message.error(err instanceof Error ? err.message : '按租金规则测算失败');
    } finally {
      setSimulatingDraft(false);
    }
  };

  const openSettleDrawer = (row: AgreementListItem) => {
    setActiveAgreement(row);
    setSettleDrawerOpen(true);
  };

  const openRenewalDrawer = (row: AgreementListItem) => {
    setActiveAgreement(row);
    setRenewalDrawerOpen(true);
  };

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
        startTime: `${draftStartDate}T00:00:00Z`,
        endTime: `${draftEndDate}T23:59:59Z`,
        currency: 'CNY',
        totalAmount: Number(draftTotalAmount || 120000),
        depositAmount: Number(draftDepositAmount || 20000),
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
      width: 380,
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
          <PermissionGuard code="agreement:create">
            <Button
              size="small"
              icon={<Gavel size={13} />}
              onClick={() => openRenewalDrawer(row)}
            >
              续租/预挂网
            </Button>
          </PermissionGuard>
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
              押金/抄表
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
        title="合同履约、续租预挂网与退租押金工作台"
        code="Agreement · Renewal Pre-listing · Deposit"
        description="覆盖合同起草签署、退租验收抄表联动扣款、押金结算一键推送 alop-payment 待复核出款单、到期前 90 天不续租预挂网及原租户保留竞租资格。"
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

            {rentRules.length > 0 && (
              <div
                style={{
                  padding: '10px 12px',
                  borderRadius: 8,
                  background: '#f8fafc',
                  border: '1px solid var(--alop-border)',
                  display: 'flex',
                  flexDirection: 'column',
                  gap: 8,
                }}
              >
                <div style={{ fontSize: 12, fontWeight: 600 }}>引用租金规则自动测算（联动 alop-billing）</div>
                <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', alignItems: 'center' }}>
                  <Select
                    size="small"
                    allowClear
                    placeholder="选择已生效租金规则模板"
                    value={selectedRuleId}
                    onChange={setSelectedRuleId}
                    style={{ flex: 1, minWidth: 200 }}
                    options={rentRules.map((r) => ({ value: r.id, label: `${r.ruleName} (${r.ruleCode})` }))}
                  />
                  <input
                    aria-label="计租面积"
                    value={draftAreaSqm}
                    onChange={(e) => setDraftAreaSqm(e.target.value)}
                    placeholder="面积㎡"
                    style={{ width: 76 }}
                  />
                  <Button
                    size="small"
                    icon={<Calculator size={13} />}
                    loading={simulatingDraft}
                    disabled={!selectedRuleId}
                    onClick={() => void handleApplyRentRule()}
                  >
                    按规则测算填入
                  </Button>
                </div>
              </div>
            )}

            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="ag-start">起租日期</label>
                <input
                  id="ag-start"
                  type="date"
                  value={draftStartDate}
                  onChange={(e) => setDraftStartDate(e.target.value)}
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="ag-end">到期日期</label>
                <input
                  id="ag-end"
                  type="date"
                  value={draftEndDate}
                  onChange={(e) => setDraftEndDate(e.target.value)}
                />
              </div>
            </div>

            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="ag-total">租期总额 (¥)</label>
                <input
                  id="ag-total"
                  value={draftTotalAmount}
                  onChange={(e) => setDraftTotalAmount(e.target.value)}
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="ag-deposit">履约押金 (¥)</label>
                <input
                  id="ag-deposit"
                  value={draftDepositAmount}
                  onChange={(e) => setDraftDepositAmount(e.target.value)}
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

      <DepositSettlementDrawer
        open={settleDrawerOpen}
        agreement={activeAgreement}
        onClose={() => setSettleDrawerOpen(false)}
      />

      <RenewalPrelistDrawer
        open={renewalDrawerOpen}
        agreement={activeAgreement}
        onClose={() => setRenewalDrawerOpen(false)}
        onDraftCreated={() => void loadAgreements()}
      />
    </section>
  );
};
