import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  App as AntApp,
  Button,
  Empty,
  Input,
  InputNumber,
  Modal,
  Popconfirm,
  Select,
  Space,
  Table,
  Tabs,
  Tag,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  Calculator,
  Drop,
  Flame,
  Lightning,
  Plus,
  ArrowsClockwise,
  Trash,
  TrendUp,
} from '@phosphor-icons/react';
import {
  billingRuleApi,
  type RentChargeMode,
  type RentPaymentCycle,
  type RentPeriodPreview,
  type RentPricingRuleItem,
  type RentRoundingMode,
  type RentScheduleSimulationResult,
  type UtilityAllocationMethod,
  type UtilityPricingMode,
  type UtilitySimulationResult,
  type UtilityTariffPlanItem,
  type UtilityTraceItem,
} from '@/api/finance';
import { PermissionGuard } from '@/permissions/PermissionProvider';

const CHARGE_MODE_META: Record<RentChargeMode, { label: string; unit: string; color: string }> = {
  FIXED_MONTHLY: { label: '固定月租', unit: '元/月', color: 'blue' },
  UNIT_AREA_MONTHLY: { label: '按面积月计', unit: '元/㎡/月', color: 'cyan' },
  UNIT_AREA_DAILY: { label: '按面积日计', unit: '元/㎡/天', color: 'geekblue' },
};

const CYCLE_META: Record<RentPaymentCycle, string> = {
  MONTHLY: '月付',
  QUARTERLY: '季付',
  SEMI_ANNUAL: '半年付',
  ANNUAL: '年付',
};

const ROUNDING_LABEL: Record<RentRoundingMode, string> = {
  HALF_UP: '四舍五入',
  DOWN: '向下截断',
  CEIL: '向上取整',
};

const UTILITY_TYPE_META: Record<string, { label: string; color: string; unit: string }> = {
  WATER: { label: '水费', color: 'blue', unit: 'm³' },
  ELECTRICITY: { label: '电费', color: 'gold', unit: 'kWh' },
  GAS: { label: '燃气', color: 'orange', unit: 'm³' },
};

const PRICING_MODE_META: Record<UtilityPricingMode, { label: string; color: string }> = {
  FLAT: { label: '单一平价', color: 'default' },
  TIERED: { label: '阶梯累进', color: 'purple' },
  TIME_OF_USE: { label: '峰平谷分时', color: 'magenta' },
};

const ALLOC_LABEL: Record<UtilityAllocationMethod, string> = {
  DIRECT: '独表直计',
  AREA_RATIO: '按面积公摊',
  HEADCOUNT: '按人头均摊',
};

function fmtMoney(v?: number | null): string {
  return `¥${Number(v ?? 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
}

interface TierDraft {
  key: string;
  upperBound: number | null;
  unitPrice: number;
}

export const RentUtilityRuleConsole: React.FC = () => {
  const { message } = AntApp.useApp();

  // ---- Rent Pricing Rules State ----
  const [rentRules, setRentRules] = useState<RentPricingRuleItem[]>([]);
  const [rentLoading, setRentLoading] = useState(false);
  const [rentModalOpen, setRentModalOpen] = useState(false);
  const [rentSaving, setRentSaving] = useState(false);

  const [rCode, setRCode] = useState('');
  const [rName, setRName] = useState('');
  const [rMode, setRMode] = useState<RentChargeMode>('UNIT_AREA_MONTHLY');
  const [rUnitPrice, setRUnitPrice] = useState<number>(120);
  const [rCycle, setRCycle] = useState<RentPaymentCycle>('QUARTERLY');
  const [rFreeDays, setRFreeDays] = useState<number>(30);
  const [rEscRate, setREscRate] = useState<number>(5);
  const [rEscInterval, setREscInterval] = useState<number>(12);
  const [rLateFeeRate, setRLateFeeRate] = useState<number>(0.05);
  const [rGraceDays, setRGraceDays] = useState<number>(5);
  const [rRounding, setRRounding] = useState<RentRoundingMode>('HALF_UP');
  const [rEffFrom, setREffFrom] = useState('2027-01-01');
  const [rRemark, setRRemark] = useState('');

  // Rent simulator
  const [simRuleId, setSimRuleId] = useState<number | undefined>(undefined);
  const [simArea, setSimArea] = useState<number>(100);
  const [simStartDate, setSimStartDate] = useState('2027-01-01');
  const [simEndDate, setSimEndDate] = useState('2028-12-31');
  const [simOverdueDays, setSimOverdueDays] = useState<number>(10);
  const [rentSimBusy, setRentSimBusy] = useState(false);
  const [rentSimResult, setRentSimResult] = useState<RentScheduleSimulationResult | null>(null);

  // ---- Utility Tariff Rules State ----
  const [tariffs, setTariffs] = useState<UtilityTariffPlanItem[]>([]);
  const [tariffLoading, setTariffLoading] = useState(false);
  const [tariffFilterType, setTariffFilterType] = useState<string | undefined>(undefined);
  const [tariffModalOpen, setTariffModalOpen] = useState(false);
  const [tariffSaving, setTariffSaving] = useState(false);

  const [tCode, setTCode] = useState('');
  const [tName, setTName] = useState('');
  const [tType, setTType] = useState<'WATER' | 'ELECTRICITY' | 'GAS'>('ELECTRICITY');
  const [tMode, setTMode] = useState<UtilityPricingMode>('TIERED');
  const [tFlatPrice, setTFlatPrice] = useState<number>(0.68);
  const [tTiers, setTTiers] = useState<TierDraft[]>([
    { key: '1', upperBound: 200, unitPrice: 0.62 },
    { key: '2', upperBound: 400, unitPrice: 0.72 },
    { key: '3', upperBound: null, unitPrice: 0.92 },
  ]);
  const [tPeakPrice, setTPeakPrice] = useState<number>(1.28);
  const [tFlatTouPrice, setTFlatTouPrice] = useState<number>(0.85);
  const [tValleyPrice, setTValleyPrice] = useState<number>(0.42);
  const [tMultiplier, setTMultiplier] = useState<number>(1);
  const [tLossPct, setTLossPct] = useState<number>(0);
  const [tAlloc, setTAlloc] = useState<UtilityAllocationMethod>('DIRECT');
  const [tMinCharge, setTMinCharge] = useState<number>(0);
  const [tPeakDesc, setTPeakDesc] = useState('峰 08:00-11:00,18:00-21:00；平 06:00-08:00,11:00-18:00,21:00-22:00；谷 22:00-06:00');
  const [tRemark, setTRemark] = useState('');

  // Utility simulator
  const [simTariffId, setSimTariffId] = useState<number | undefined>(undefined);
  const [simStartReading, setSimStartReading] = useState<number | null>(100);
  const [simEndReading, setSimEndReading] = useState<number | null>(130);
  const [simPeakUsage, setSimPeakUsage] = useState<number | null>(120);
  const [simFlatUsage, setSimFlatUsage] = useState<number | null>(200);
  const [simValleyUsage, setSimValleyUsage] = useState<number | null>(80);
  const [simOverrideMult, setSimOverrideMult] = useState<number | null>(null);
  const [utilSimBusy, setUtilSimBusy] = useState(false);
  const [utilSimResult, setUtilSimResult] = useState<UtilitySimulationResult | null>(null);

  const loadRentRules = useCallback(async () => {
    setRentLoading(true);
    try {
      const res = await billingRuleApi.listRentRules();
      const items = Array.isArray(res?.items) ? res.items : [];
      setRentRules(items);
      setSimRuleId((prev) => prev ?? items.find((r) => r.status === 'ACTIVE')?.id);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '加载租金规则失败');
    } finally {
      setRentLoading(false);
    }
  }, [message]);

  const loadTariffs = useCallback(async () => {
    setTariffLoading(true);
    try {
      const res = await billingRuleApi.listUtilityTariffs({ utilityType: tariffFilterType });
      const items = Array.isArray(res?.items) ? res.items : [];
      setTariffs(items);
      setSimTariffId((prev) => {
        if (prev && items.some((t) => t.id === prev)) return prev;
        return items.find((t) => t.status === 'ACTIVE')?.id;
      });
    } catch (err) {
      message.error(err instanceof Error ? err.message : '加载水电收费规则失败');
    } finally {
      setTariffLoading(false);
    }
  }, [message, tariffFilterType]);

  useEffect(() => {
    void loadRentRules();
  }, [loadRentRules]);

  useEffect(() => {
    void loadTariffs();
  }, [loadTariffs]);

  const selectedSimTariff = useMemo(
    () => tariffs.find((t) => t.id === simTariffId) ?? null,
    [simTariffId, tariffs],
  );

  const handleCreateRentRule = async () => {
    if (!rCode.trim() || !rName.trim()) {
      message.warning('请填写规则编码和规则名称');
      return;
    }
    setRentSaving(true);
    try {
      const created = await billingRuleApi.createRentRule({
        ruleCode: rCode.trim().toUpperCase(),
        ruleName: rName.trim(),
        chargeMode: rMode,
        unitPrice: rUnitPrice,
        currency: 'CNY',
        paymentCycle: rCycle,
        freeRentDays: rFreeDays,
        escalationRatePct: rEscRate,
        escalationIntervalMonths: rEscInterval,
        lateFeeDailyRatePct: rLateFeeRate,
        graceDays: rGraceDays,
        roundingMode: rRounding,
        effectiveFrom: rEffFrom,
        remark: rRemark.trim() || undefined,
      });
      message.success(`已创建租金规则「${created.ruleName}」`);
      setRentModalOpen(false);
      setRCode('');
      setRName('');
      setRRemark('');
      setSimRuleId(created.id);
      await loadRentRules();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '创建租金规则失败');
    } finally {
      setRentSaving(false);
    }
  };

  const handleToggleRentStatus = async (item: RentPricingRuleItem) => {
    const next = item.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE';
    try {
      await billingRuleApi.updateRentRuleStatus(item.id, next, item.version);
      message.success(`规则 ${item.ruleCode} 已${next === 'ACTIVE' ? '启用' : '停用'}`);
      await loadRentRules();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '状态切换失败（可能存在并发版本冲突）');
    }
  };

  const handleSimulateRent = async () => {
    if (!simRuleId) {
      message.warning('请先选择一条租金规则');
      return;
    }
    setRentSimBusy(true);
    try {
      const res = await billingRuleApi.simulateRentSchedule({
        ruleId: simRuleId,
        areaSqm: simArea,
        startDate: simStartDate,
        endDate: simEndDate,
        overdueDays: simOverdueDays,
      });
      setRentSimResult(res);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '租金试算失败');
    } finally {
      setRentSimBusy(false);
    }
  };

  const handleCreateTariff = async () => {
    if (!tCode.trim() || !tName.trim()) {
      message.warning('请填写方案编码和名称');
      return;
    }
    setTariffSaving(true);
    try {
      const created = await billingRuleApi.createUtilityTariff({
        tariffPlanCode: tCode.trim().toUpperCase(),
        tariffName: tName.trim(),
        chargeType: tType,
        tariffMode: tMode,
        currency: 'CNY',
        flatUnitPrice: tMode === 'FLAT' ? tFlatPrice : undefined,
        tiers: tMode === 'TIERED'
          ? tTiers.map((t, i) => ({
            tierCode: `T${i + 1}`,
            upperBound: i === tTiers.length - 1 ? null : t.upperBound,
            unitPrice: t.unitPrice,
          }))
          : undefined,
        timeOfUseRates: tMode === 'TIME_OF_USE'
          ? [
            { periodCode: 'PEAK', unitPrice: tPeakPrice },
            { periodCode: 'FLAT', unitPrice: tFlatTouPrice },
            { periodCode: 'VALLEY', unitPrice: tValleyPrice },
          ]
          : undefined,
        meterMultiplierDefault: tMultiplier,
        lossFactorPct: tLossPct,
        allocationMethod: tAlloc,
        minChargeAmount: tMinCharge,
        peakHoursDesc: tMode === 'TIME_OF_USE' ? tPeakDesc.trim() || undefined : undefined,
        remark: tRemark.trim() || undefined,
      });
      message.success(`已发布水电规则 ${created.tariffCode} v${created.versionNo}`);
      setTariffModalOpen(false);
      setTCode('');
      setTName('');
      setTRemark('');
      setSimTariffId(created.id);
      await loadTariffs();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '创建水电收费规则失败');
    } finally {
      setTariffSaving(false);
    }
  };

  const handleToggleTariffStatus = async (item: UtilityTariffPlanItem) => {
    const next = item.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE';
    try {
      await billingRuleApi.updateUtilityTariffStatus(item.id, next, item.status);
      message.success(`方案 ${item.tariffCode} v${item.versionNo} 已${next === 'ACTIVE' ? '启用' : '停用'}`);
      await loadTariffs();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '切换水电方案状态失败');
    }
  };

  const handleSimulateUtility = async () => {
    if (!selectedSimTariff) {
      message.warning('请先选择一条水电收费方案');
      return;
    }
    setUtilSimBusy(true);
    try {
      const res = await billingRuleApi.simulateUtilityCharge({
        tariffPlanId: selectedSimTariff.id,
        meterMultiplier: simOverrideMult ?? undefined,
        startReading: selectedSimTariff.pricingMode === 'TIME_OF_USE' ? null : simStartReading,
        endReading: selectedSimTariff.pricingMode === 'TIME_OF_USE' ? null : simEndReading,
        peakUsage: selectedSimTariff.pricingMode === 'TIME_OF_USE' ? simPeakUsage : null,
        flatUsage: selectedSimTariff.pricingMode === 'TIME_OF_USE' ? simFlatUsage : null,
        valleyUsage: selectedSimTariff.pricingMode === 'TIME_OF_USE' ? simValleyUsage : null,
      });
      setUtilSimResult(res);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '水电试算失败');
    } finally {
      setUtilSimBusy(false);
    }
  };

  const rentColumns: ColumnsType<RentPricingRuleItem> = [
    {
      title: '规则编码 / 名称',
      key: 'name',
      width: 240,
      render: (_, r) => (
        <div>
          <div style={{ fontWeight: 600 }}>{r.ruleName}</div>
          <div className="alop-mono" style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>{r.ruleCode}</div>
        </div>
      ),
    },
    {
      title: '计租方式 / 单价',
      key: 'price',
      width: 170,
      render: (_, r) => {
        const meta = CHARGE_MODE_META[r.chargeMode] ?? { label: r.chargeMode, unit: '', color: 'default' };
        return (
          <Space direction="vertical" size={2}>
            <Tag color={meta.color} style={{ marginInlineEnd: 0 }}>{meta.label}</Tag>
            <span className="alop-mono" style={{ fontWeight: 600 }}>
              ¥{Number(r.unitPrice).toLocaleString('zh-CN')} <span style={{ fontWeight: 400, fontSize: 12 }}>{meta.unit}</span>
            </span>
          </Space>
        );
      },
    },
    {
      title: '周期 / 免租 / 递增',
      key: 'terms',
      width: 185,
      render: (_, r) => (
        <div style={{ fontSize: 12.5, lineHeight: 1.5 }}>
          <div>{CYCLE_META[r.paymentCycle] ?? r.paymentCycle} · {ROUNDING_LABEL[r.roundingMode] ?? r.roundingMode}</div>
          <div style={{ color: 'var(--alop-ink-muted)' }}>
            免租 <strong>{r.freeRentDays}</strong> 天 · 年递增 <strong>{Number(r.escalationRatePct)}%</strong>/{r.escalationIntervalMonths}月
          </div>
        </div>
      ),
    },
    {
      title: '违约金 / 宽限',
      key: 'lateFee',
      width: 130,
      render: (_, r) => (
        <div style={{ fontSize: 12.5 }}>
          <div className="alop-mono">{Number(r.lateFeeDailyRatePct)}%/日</div>
          <div style={{ color: 'var(--alop-ink-muted)' }}>宽限 {r.graceDays} 天</div>
        </div>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 96,
      render: (s: string, r) => (
        <Tag color={s === 'ACTIVE' ? 'green' : 'default'} style={{ marginInlineEnd: 0 }}>
          {s === 'ACTIVE' ? '启用' : '停用'} · v{r.version}
        </Tag>
      ),
    },
    {
      title: '操作',
      key: 'actions',
      width: 148,
      render: (_, r) => (
        <Space size={6}>
          <Button
            size="small"
            type="link"
            onClick={() => {
              setSimRuleId(r.id);
              void billingRuleApi.simulateRentSchedule({
                ruleId: r.id,
                areaSqm: simArea,
                startDate: simStartDate,
                endDate: simEndDate,
                overdueDays: simOverdueDays,
              }).then(setRentSimResult).catch((err) => message.error(err instanceof Error ? err.message : '试算失败'));
            }}
          >
            试算
          </Button>
          <PermissionGuard code="billing:property-fee:manage">
            <Popconfirm
              title={r.status === 'ACTIVE' ? '确认停用该租金规则？' : '确认启用该租金规则？'}
              okText="确认"
              cancelText="取消"
              onConfirm={() => void handleToggleRentStatus(r)}
            >
              <Button size="small" type="link" danger={r.status === 'ACTIVE'}>
                {r.status === 'ACTIVE' ? '停用' : '启用'}
              </Button>
            </Popconfirm>
          </PermissionGuard>
        </Space>
      ),
    },
  ];

  const simPeriodColumns: ColumnsType<RentPeriodPreview> = [
    { title: '期次', dataIndex: 'periodNo', key: 'periodNo', width: 64, render: (v: number) => `第${v}期` },
    {
      title: '账期范围',
      key: 'range',
      width: 185,
      render: (_, r) => <span className="alop-mono">{r.periodStart} ~ {r.periodEnd}</span>,
    },
    {
      title: '递增档',
      dataIndex: 'escalationStep',
      key: 'step',
      width: 72,
      render: (v: number) => (v > 0 ? <Tag color="orange" style={{ marginInlineEnd: 0 }}>+{v}档</Tag> : '基准'),
    },
    { title: '月租基准', dataIndex: 'monthlyRate', key: 'monthlyRate', width: 105, render: (v: number) => <span className="alop-mono">{fmtMoney(v)}</span> },
    { title: '免租减免', dataIndex: 'freeDiscount', key: 'freeDiscount', width: 105, render: (v: number) => <span className="alop-mono" style={{ color: v > 0 ? '#0f766e' : undefined }}>{v > 0 ? `-${fmtMoney(v)}` : '-'}</span> },
    { title: '本期应收', dataIndex: 'payableAmount', key: 'payableAmount', width: 112, render: (v: number) => <strong className="alop-mono">{fmtMoney(v)}</strong> },
    { title: '计算公式', dataIndex: 'formulaDesc', key: 'formulaDesc', ellipsis: true },
  ];

  const tariffColumns: ColumnsType<UtilityTariffPlanItem> = [
    {
      title: '方案 / 版本',
      key: 'name',
      width: 240,
      render: (_, r) => {
        const uMeta = UTILITY_TYPE_META[r.utilityType] ?? { label: r.utilityType, color: 'default', unit: r.unitCode };
        return (
          <div>
            <Space size={6}>
              <Tag color={uMeta.color} style={{ marginInlineEnd: 0 }}>{uMeta.label}</Tag>
              <strong style={{ fontSize: 13.5 }}>{r.tariffName}</strong>
            </Space>
            <div className="alop-mono" style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginTop: 2 }}>
              {r.tariffCode} · v{r.versionNo}
            </div>
          </div>
        );
      },
    },
    {
      title: '计价模式与单价明细',
      key: 'tiers',
      render: (_, r) => {
        const mMeta = PRICING_MODE_META[r.pricingMode] ?? { label: r.pricingMode, color: 'default' };
        return (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
            <Tag color={mMeta.color} style={{ width: 'fit-content', marginInlineEnd: 0 }}>{mMeta.label}</Tag>
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6, fontSize: 12 }}>
              {r.tiers.map((t) => {
                if (r.pricingMode === 'FLAT') {
                  return <span key={t.tierNo} className="alop-mono">¥{Number(t.unitPrice)}/{r.unitCode}</span>;
                }
                if (r.pricingMode === 'TIME_OF_USE') {
                  const lbl = t.timeBucket === 'PEAK' ? '峰' : t.timeBucket === 'VALLEY' ? '谷' : '平';
                  return <Tag key={t.tierNo} style={{ marginInlineEnd: 0 }}>{lbl} ¥{Number(t.unitPrice)}</Tag>;
                }
                const range = t.thresholdTo == null ? `${Number(t.thresholdFrom)}+` : `${Number(t.thresholdFrom)}~${Number(t.thresholdTo)}`;
                return <Tag key={t.tierNo} style={{ marginInlineEnd: 0 }}>阶梯{t.tierNo}({range}): ¥{Number(t.unitPrice)}</Tag>;
              })}
            </div>
          </div>
        );
      },
    },
    {
      title: '倍率 / 损耗 / 保底',
      key: 'ext',
      width: 175,
      render: (_, r) => (
        <div style={{ fontSize: 12, lineHeight: 1.5 }}>
          <div>倍率 <strong>{Number(r.meterMultiplierDefault)}x</strong> · 损耗 <strong>{Number(r.lossFactorPct)}%</strong></div>
          <div style={{ color: 'var(--alop-ink-muted)' }}>{ALLOC_LABEL[r.allocationMethod] ?? r.allocationMethod} · 保底 {fmtMoney(r.minChargeAmount)}</div>
        </div>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 78,
      render: (s: string) => <Tag color={s === 'ACTIVE' ? 'green' : 'default'} style={{ marginInlineEnd: 0 }}>{s === 'ACTIVE' ? '启用' : '停用'}</Tag>,
    },
    {
      title: '操作',
      key: 'actions',
      width: 130,
      render: (_, r) => (
        <Space size={4}>
          <Button size="small" type="link" onClick={() => setSimTariffId(r.id)}>选入试算</Button>
          <PermissionGuard code="billing:utility-tariff:manage">
            <Popconfirm
              title={r.status === 'ACTIVE' ? '确认停用此版本费率？' : '确认启用此版本费率？'}
              okText="确认"
              cancelText="取消"
              onConfirm={() => void handleToggleTariffStatus(r)}
            >
              <Button size="small" type="link" danger={r.status === 'ACTIVE'}>
                {r.status === 'ACTIVE' ? '停用' : '启用'}
              </Button>
            </Popconfirm>
          </PermissionGuard>
        </Space>
      ),
    },
  ];

  const traceColumns: ColumnsType<UtilityTraceItem> = [
    { title: '计费项', dataIndex: 'label', key: 'label', width: 92 },
    { title: '区间 / 时段', dataIndex: 'rangeDesc', key: 'rangeDesc', width: 130 },
    { title: '计费用量', dataIndex: 'usage', key: 'usage', width: 100, render: (v: number) => <span className="alop-mono">{Number(v)}</span> },
    { title: '单价', dataIndex: 'unitPrice', key: 'unitPrice', width: 90, render: (v: number) => <span className="alop-mono">¥{Number(v)}</span> },
    { title: '金额', dataIndex: 'amount', key: 'amount', width: 96, render: (v: number) => <strong className="alop-mono">{fmtMoney(v)}</strong> },
  ];

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <Tabs
        type="card"
        items={[
          {
            key: 'rent',
            label: (
              <Space size={6}>
                <TrendUp size={15} />
                <span>租金定价与递增规则</span>
              </Space>
            ),
            children: (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
                <div className="alop-panel">
                  <div className="alop-panel-head">
                    <div>
                      <h2 className="alop-page-h2">租金规则模板库</h2>
                      <p className="alop-panel-subtitle">统一维护计租模式、付款周期、免租期、年递增率、逾期违约金及取整策略（乐观锁 CAS 版本管控）。</p>
                    </div>
                    <Space size={8}>
                      <Button icon={<ArrowsClockwise size={14} />} onClick={() => void loadRentRules()} loading={rentLoading}>
                        刷新
                      </Button>
                      <PermissionGuard code="billing:property-fee:manage">
                        <Button type="primary" icon={<Plus size={14} />} onClick={() => setRentModalOpen(true)}>
                          新建租金规则
                        </Button>
                      </PermissionGuard>
                    </Space>
                  </div>
                  <Table<RentPricingRuleItem>
                    rowKey="id"
                    size="small"
                    loading={rentLoading}
                    columns={rentColumns}
                    dataSource={rentRules}
                    pagination={false}
                    locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无租金规则模板" /> }}
                  />
                </div>

                <div className="alop-panel">
                  <div className="alop-panel-head">
                    <div>
                      <h2 className="alop-page-h2">租金账期与违约金实时试算器</h2>
                      <p className="alop-panel-subtitle">无状态纯 BigDecimal 演算：自动按付款周期分期、跨期扣减免租天数、复利递增与宽限期滞纳金估算。</p>
                    </div>
                    <Tag color="cyan">Decimal Precision</Tag>
                  </div>

                  <div style={{ display: 'flex', flexWrap: 'wrap', gap: 10, alignItems: 'end', marginBottom: 14 }}>
                    <div style={{ minWidth: 230 }}>
                      <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>选择规则模板</div>
                      <Select
                        style={{ width: '100%' }}
                        value={simRuleId}
                        onChange={setSimRuleId}
                        placeholder="选择租金规则"
                        options={rentRules.map((r) => ({ value: r.id, label: `${r.ruleName} (${CYCLE_META[r.paymentCycle]})` }))}
                      />
                    </div>
                    <div>
                      <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>计租面积 (㎡)</div>
                      <InputNumber min={1} value={simArea} onChange={(v) => setSimArea(Number(v ?? 100))} style={{ width: 110 }} />
                    </div>
                    <div>
                      <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>起租日期</div>
                      <Input type="date" value={simStartDate} onChange={(e) => setSimStartDate(e.target.value)} style={{ width: 144 }} />
                    </div>
                    <div>
                      <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>到期日期</div>
                      <Input type="date" value={simEndDate} onChange={(e) => setSimEndDate(e.target.value)} style={{ width: 144 }} />
                    </div>
                    <div>
                      <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>模拟逾期 (天)</div>
                      <InputNumber min={0} value={simOverdueDays} onChange={(v) => setSimOverdueDays(Number(v ?? 0))} style={{ width: 96 }} />
                    </div>
                    <Button type="primary" icon={<Calculator size={15} />} loading={rentSimBusy} onClick={() => void handleSimulateRent()}>
                      生成账期试算
                    </Button>
                  </div>

                  {rentSimResult && (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(150px, 1fr))', gap: 10 }}>
                        <div style={{ padding: '10px 12px', borderRadius: 8, background: '#f8fafc', border: '1px solid var(--alop-border)' }}>
                          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>基准月租 / 期数</div>
                          <div className="alop-mono" style={{ fontSize: 16, fontWeight: 700 }}>{fmtMoney(rentSimResult.baseMonthlyRent)} · {rentSimResult.periodCount}期</div>
                        </div>
                        <div style={{ padding: '10px 12px', borderRadius: 8, background: '#f8fafc', border: '1px solid var(--alop-border)' }}>
                          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>免租减免（{rentSimResult.totalFreeDaysApplied}天）</div>
                          <div className="alop-mono" style={{ fontSize: 16, fontWeight: 700, color: '#0f766e' }}>-{fmtMoney(rentSimResult.totalFreeRentDiscount)}</div>
                        </div>
                        <div style={{ padding: '10px 12px', borderRadius: 8, background: '#f0f9ff', border: '1px solid #bae6fd' }}>
                          <div style={{ fontSize: 12, color: '#0369a1' }}>合同期总应收</div>
                          <div className="alop-mono" style={{ fontSize: 16, fontWeight: 700, color: '#0c4a6e' }}>{fmtMoney(rentSimResult.totalPayableAmount)}</div>
                        </div>
                        <div style={{ padding: '10px 12px', borderRadius: 8, background: '#fff7ed', border: '1px solid #fed7aa' }}>
                          <div style={{ fontSize: 12, color: '#9a3412' }}>逾期滞纳金（计息 {rentSimResult.chargeableOverdueDays}天）</div>
                          <div className="alop-mono" style={{ fontSize: 16, fontWeight: 700, color: '#c2410c' }}>{fmtMoney(rentSimResult.estimatedLateFee)}</div>
                        </div>
                      </div>
                      <Table<RentPeriodPreview>
                        rowKey="periodNo"
                        size="small"
                        columns={simPeriodColumns}
                        dataSource={rentSimResult.periods}
                        pagination={{ pageSize: 8, hideOnSinglePage: true }}
                      />
                    </div>
                  )}
                </div>
              </div>
            ),
          },
          {
            key: 'utility',
            label: (
              <Space size={6}>
                <Lightning size={15} />
                <span>水电费收费规则（阶梯 / 峰平谷）</span>
              </Space>
            ),
            children: (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
                <div className="alop-panel">
                  <div className="alop-panel-head">
                    <div>
                      <h2 className="alop-page-h2">水电燃气费率方案库</h2>
                      <p className="alop-panel-subtitle">支持单一平价、累进阶梯与峰平谷分时电价；同编码发新版自动递增版本号，附带倍率、线损/公摊损耗与保底费用。</p>
                    </div>
                    <Space size={8} wrap>
                      <Select
                        allowClear
                        placeholder="全部能源类型"
                        style={{ width: 132 }}
                        value={tariffFilterType}
                        onChange={setTariffFilterType}
                        options={[
                          { value: 'ELECTRICITY', label: '电费' },
                          { value: 'WATER', label: '水费' },
                          { value: 'GAS', label: '燃气' },
                        ]}
                      />
                      <Button icon={<ArrowsClockwise size={14} />} onClick={() => void loadTariffs()} loading={tariffLoading}>
                        刷新
                      </Button>
                      <PermissionGuard code="billing:utility-tariff:manage">
                        <Button type="primary" icon={<Plus size={14} />} onClick={() => setTariffModalOpen(true)}>
                          发布新费率方案
                        </Button>
                      </PermissionGuard>
                    </Space>
                  </div>
                  <Table<UtilityTariffPlanItem>
                    rowKey="id"
                    size="small"
                    loading={tariffLoading}
                    columns={tariffColumns}
                    dataSource={tariffs}
                    pagination={false}
                    locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无水电燃气费率方案" /> }}
                  />
                </div>

                <div className="alop-panel">
                  <div className="alop-panel-head">
                    <div>
                      <h2 className="alop-page-h2">水电抄表与分项试算器</h2>
                      <p className="alop-panel-subtitle">支持按起止表底、互感器倍率、损耗率或峰平谷电量实时拆解每档费用，输出可追溯 calculation_trace JSON。</p>
                    </div>
                    <Space size={4}>
                      <Drop size={15} color="#0284c7" />
                      <Lightning size={15} color="#ca8a04" />
                      <Flame size={15} color="#ea580c" />
                    </Space>
                  </div>

                  <div style={{ display: 'flex', flexWrap: 'wrap', gap: 10, alignItems: 'end', marginBottom: 14 }}>
                    <div style={{ minWidth: 250 }}>
                      <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>选择费率方案</div>
                      <Select
                        style={{ width: '100%' }}
                        value={simTariffId}
                        onChange={setSimTariffId}
                        placeholder="选择费率方案"
                        options={tariffs.map((t) => ({
                          value: t.id,
                          label: `${t.tariffName} (v${t.versionNo} · ${PRICING_MODE_META[t.pricingMode]?.label ?? t.pricingMode})`,
                        }))}
                      />
                    </div>
                    {selectedSimTariff?.pricingMode === 'TIME_OF_USE' ? (
                      <>
                        <div>
                          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>峰时段用量</div>
                          <InputNumber min={0} value={simPeakUsage} onChange={(v) => setSimPeakUsage(v ?? 0)} style={{ width: 106 }} />
                        </div>
                        <div>
                          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>平时段用量</div>
                          <InputNumber min={0} value={simFlatUsage} onChange={(v) => setSimFlatUsage(v ?? 0)} style={{ width: 106 }} />
                        </div>
                        <div>
                          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>谷时段用量</div>
                          <InputNumber min={0} value={simValleyUsage} onChange={(v) => setSimValleyUsage(v ?? 0)} style={{ width: 106 }} />
                        </div>
                      </>
                    ) : (
                      <>
                        <div>
                          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>起度</div>
                          <InputNumber min={0} value={simStartReading} onChange={(v) => setSimStartReading(v ?? 0)} style={{ width: 106 }} />
                        </div>
                        <div>
                          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>止度</div>
                          <InputNumber min={0} value={simEndReading} onChange={(v) => setSimEndReading(v ?? 0)} style={{ width: 106 }} />
                        </div>
                      </>
                    )}
                    <div>
                      <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)', marginBottom: 4 }}>覆盖倍率 (可选)</div>
                      <InputNumber min={0.1} step={0.5} value={simOverrideMult} onChange={(v) => setSimOverrideMult(v ?? null)} placeholder="默认" style={{ width: 106 }} />
                    </div>
                    <Button type="primary" icon={<Calculator size={15} />} loading={utilSimBusy} onClick={() => void handleSimulateUtility()}>
                      计算明细
                    </Button>
                  </div>

                  {selectedSimTariff?.peakHoursDesc && (
                    <div className="alop-callout alop-callout-info" style={{ marginBottom: 12 }}>
                      <span><strong>时段说明：</strong>{selectedSimTariff.peakHoursDesc}</span>
                    </div>
                  )}

                  {utilSimResult && (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(145px, 1fr))', gap: 10 }}>
                        <div style={{ padding: '10px 12px', borderRadius: 8, background: '#f8fafc', border: '1px solid var(--alop-border)' }}>
                          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>原始抄表用量（倍率 {Number(utilSimResult.meterMultiplier)}x）</div>
                          <div className="alop-mono" style={{ fontSize: 16, fontWeight: 700 }}>{Number(utilSimResult.rawUsage)} {utilSimResult.unitCode}</div>
                        </div>
                        <div style={{ padding: '10px 12px', borderRadius: 8, background: '#f8fafc', border: '1px solid var(--alop-border)' }}>
                          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>损耗加计（{Number(utilSimResult.lossFactorPct)}%）</div>
                          <div className="alop-mono" style={{ fontSize: 16, fontWeight: 700 }}>+{Number(utilSimResult.lossUsage)} {utilSimResult.unitCode}</div>
                        </div>
                        <div style={{ padding: '10px 12px', borderRadius: 8, background: '#f8fafc', border: '1px solid var(--alop-border)' }}>
                          <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>计费总用量</div>
                          <div className="alop-mono" style={{ fontSize: 16, fontWeight: 700 }}>{Number(utilSimResult.billableUsage)} {utilSimResult.unitCode}</div>
                        </div>
                        <div style={{ padding: '10px 12px', borderRadius: 8, background: '#f0fdfa', border: '1px solid #99f6e4' }}>
                          <div style={{ fontSize: 12, color: '#0f766e' }}>
                            最终应收 {utilSimResult.minChargeApplied ? '（触发保底）' : ''}
                          </div>
                          <div className="alop-mono" style={{ fontSize: 16, fontWeight: 700, color: '#115e59' }}>{fmtMoney(utilSimResult.totalAmount)}</div>
                        </div>
                      </div>
                      <Table<UtilityTraceItem>
                        rowKey={(r) => `${r.label}-${r.rangeDesc}`}
                        size="small"
                        columns={traceColumns}
                        dataSource={utilSimResult.traceItems}
                        pagination={false}
                      />
                    </div>
                  )}
                </div>
              </div>
            ),
          },
        ]}
      />

      {/* Create Rent Rule Modal */}
      <Modal
        title="新建租金定价规则"
        open={rentModalOpen}
        onCancel={() => setRentModalOpen(false)}
        onOk={() => void handleCreateRentRule()}
        confirmLoading={rentSaving}
        okText="保存规则"
        width={640}
      >
        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 12, marginTop: 8 }}>
          <div>
            <div style={{ fontSize: 12, marginBottom: 4 }}>规则编码 *</div>
            <Input value={rCode} onChange={(e) => setRCode(e.target.value)} placeholder="如 RENT-PARK-Q" />
          </div>
          <div>
            <div style={{ fontSize: 12, marginBottom: 4 }}>规则名称 *</div>
            <Input value={rName} onChange={(e) => setRName(e.target.value)} placeholder="如 产业园季付递增模板" />
          </div>
          <div>
            <div style={{ fontSize: 12, marginBottom: 4 }}>计租模式</div>
            <Select
              style={{ width: '100%' }}
              value={rMode}
              onChange={(v) => setRMode(v)}
              options={Object.entries(CHARGE_MODE_META).map(([value, m]) => ({ value, label: `${m.label} (${m.unit})` }))}
            />
          </div>
          <div>
            <div style={{ fontSize: 12, marginBottom: 4 }}>基准单价 ({CHARGE_MODE_META[rMode].unit})</div>
            <InputNumber style={{ width: '100%' }} min={0} precision={2} value={rUnitPrice} onChange={(v) => setRUnitPrice(Number(v ?? 0))} />
          </div>
          <div>
            <div style={{ fontSize: 12, marginBottom: 4 }}>付款周期</div>
            <Select
              style={{ width: '100%' }}
              value={rCycle}
              onChange={(v) => setRCycle(v)}
              options={Object.entries(CYCLE_META).map(([value, label]) => ({ value, label }))}
            />
          </div>
          <div>
            <div style={{ fontSize: 12, marginBottom: 4 }}>取整策略</div>
            <Select
              style={{ width: '100%' }}
              value={rRounding}
              onChange={(v) => setRRounding(v)}
              options={Object.entries(ROUNDING_LABEL).map(([value, label]) => ({ value, label }))}
            />
          </div>
          <div>
            <div style={{ fontSize: 12, marginBottom: 4 }}>首期免租天数</div>
            <InputNumber style={{ width: '100%' }} min={0} max={365} value={rFreeDays} onChange={(v) => setRFreeDays(Number(v ?? 0))} />
          </div>
          <div>
            <div style={{ fontSize: 12, marginBottom: 4 }}>年递增率 (%) / 周期 (月)</div>
            <Space.Compact style={{ width: '100%' }}>
              <InputNumber style={{ width: '55%' }} min={0} max={100} step={0.5} value={rEscRate} onChange={(v) => setREscRate(Number(v ?? 0))} addonAfter="%" />
              <InputNumber style={{ width: '45%' }} min={0} max={120} value={rEscInterval} onChange={(v) => setREscInterval(Number(v ?? 12))} addonAfter="月" />
            </Space.Compact>
          </div>
          <div>
            <div style={{ fontSize: 12, marginBottom: 4 }}>逾期日违约金 (%)</div>
            <InputNumber style={{ width: '100%' }} min={0} max={10} step={0.01} value={rLateFeeRate} onChange={(v) => setRLateFeeRate(Number(v ?? 0))} addonAfter="%/日" />
          </div>
          <div>
            <div style={{ fontSize: 12, marginBottom: 4 }}>逾期宽限天数</div>
            <InputNumber style={{ width: '100%' }} min={0} max={90} value={rGraceDays} onChange={(v) => setRGraceDays(Number(v ?? 0))} addonAfter="天" />
          </div>
          <div>
            <div style={{ fontSize: 12, marginBottom: 4 }}>生效日期</div>
            <Input type="date" value={rEffFrom} onChange={(e) => setREffFrom(e.target.value)} />
          </div>
          <div>
            <div style={{ fontSize: 12, marginBottom: 4 }}>备注说明</div>
            <Input value={rRemark} onChange={(e) => setRRemark(e.target.value)} placeholder="可选" />
          </div>
        </div>
      </Modal>

      {/* Create Utility Tariff Modal */}
      <Modal
        title="发布水电燃气收费方案"
        open={tariffModalOpen}
        onCancel={() => setTariffModalOpen(false)}
        onOk={() => void handleCreateTariff()}
        confirmLoading={tariffSaving}
        okText="发布方案"
        width={680}
      >
        <div style={{ display: 'flex', flexDirection: 'column', gap: 12, marginTop: 8 }}>
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 12 }}>
            <div>
              <div style={{ fontSize: 12, marginBottom: 4 }}>方案编码（同编码自动升版） *</div>
              <Input value={tCode} onChange={(e) => setTCode(e.target.value)} placeholder="如 ELEC-COM-TIER" />
            </div>
            <div>
              <div style={{ fontSize: 12, marginBottom: 4 }}>方案名称 *</div>
              <Input value={tName} onChange={(e) => setTName(e.target.value)} placeholder="如 园区阶梯电价方案" />
            </div>
            <div>
              <div style={{ fontSize: 12, marginBottom: 4 }}>能源类型</div>
              <Select
                style={{ width: '100%' }}
                value={tType}
                onChange={setTType}
                options={[
                  { value: 'ELECTRICITY', label: '电费 (kWh)' },
                  { value: 'WATER', label: '水费 (m³)' },
                  { value: 'GAS', label: '燃气 (m³)' },
                ]}
              />
            </div>
            <div>
              <div style={{ fontSize: 12, marginBottom: 4 }}>计价模式</div>
              <Select
                style={{ width: '100%' }}
                value={tMode}
                onChange={setTMode}
                options={[
                  { value: 'FLAT', label: '单一平价 (FLAT)' },
                  { value: 'TIERED', label: '阶梯累进 (TIERED)' },
                  { value: 'TIME_OF_USE', label: '峰平谷分时 (TIME_OF_USE)' },
                ]}
              />
            </div>
          </div>

          {tMode === 'FLAT' && (
            <div>
              <div style={{ fontSize: 12, marginBottom: 4 }}>固定单价 (元/{tType === 'ELECTRICITY' ? 'kWh' : 'm³'})</div>
              <InputNumber min={0} step={0.05} precision={4} value={tFlatPrice} onChange={(v) => setTFlatPrice(Number(v ?? 0))} style={{ width: 200 }} />
            </div>
          )}

          {tMode === 'TIERED' && (
            <div style={{ padding: 12, borderRadius: 8, background: '#f8fafc', border: '1px solid var(--alop-border)' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 8 }}>
                <strong style={{ fontSize: 13 }}>阶梯档位（末档留空表示无上限）</strong>
                <Button
                  size="small"
                  icon={<Plus size={12} />}
                  onClick={() =>
                    setTTiers((prev) => [
                      ...prev.slice(0, -1),
                      { key: String(Date.now()), upperBound: 300, unitPrice: 0.8 },
                      prev[prev.length - 1],
                    ])
                  }
                >
                  插入中间档
                </Button>
              </div>
              {tTiers.map((tier, idx) => (
                <Space key={tier.key} style={{ display: 'flex', marginBottom: 6 }} align="center">
                  <Tag style={{ width: 64, textAlign: 'center' }}>阶梯 {idx + 1}</Tag>
                  <span style={{ fontSize: 12 }}>上限</span>
                  <InputNumber
                    disabled={idx === tTiers.length - 1}
                    placeholder={idx === tTiers.length - 1 ? '无上限' : '上限值'}
                    min={1}
                    value={idx === tTiers.length - 1 ? null : tier.upperBound}
                    onChange={(v) =>
                      setTTiers((prev) => prev.map((it, i) => (i === idx ? { ...it, upperBound: v ?? null } : it)))
                    }
                    style={{ width: 110 }}
                  />
                  <span style={{ fontSize: 12 }}>单价</span>
                  <InputNumber
                    min={0}
                    step={0.05}
                    precision={4}
                    value={tier.unitPrice}
                    onChange={(v) =>
                      setTTiers((prev) => prev.map((it, i) => (i === idx ? { ...it, unitPrice: Number(v ?? 0) } : it)))
                    }
                    style={{ width: 110 }}
                  />
                  {tTiers.length > 2 && idx < tTiers.length - 1 && (
                    <Button
                      size="small"
                      danger
                      icon={<Trash size={12} />}
                      onClick={() => setTTiers((prev) => prev.filter((_, i) => i !== idx))}
                    />
                  )}
                </Space>
              ))}
            </div>
          )}

          {tMode === 'TIME_OF_USE' && (
            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 1fr', gap: 10 }}>
              <div>
                <div style={{ fontSize: 12, marginBottom: 4 }}>峰时段单价</div>
                <InputNumber style={{ width: '100%' }} min={0} step={0.05} value={tPeakPrice} onChange={(v) => setTPeakPrice(Number(v ?? 0))} />
              </div>
              <div>
                <div style={{ fontSize: 12, marginBottom: 4 }}>平时段单价</div>
                <InputNumber style={{ width: '100%' }} min={0} step={0.05} value={tFlatTouPrice} onChange={(v) => setTFlatTouPrice(Number(v ?? 0))} />
              </div>
              <div>
                <div style={{ fontSize: 12, marginBottom: 4 }}>谷时段单价</div>
                <InputNumber style={{ width: '100%' }} min={0} step={0.05} value={tValleyPrice} onChange={(v) => setTValleyPrice(Number(v ?? 0))} />
              </div>
              <div style={{ gridColumn: '1 / -1' }}>
                <div style={{ fontSize: 12, marginBottom: 4 }}>峰平谷时段说明</div>
                <Input value={tPeakDesc} onChange={(e) => setTPeakDesc(e.target.value)} />
              </div>
            </div>
          )}

          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 1fr 1fr', gap: 10 }}>
            <div>
              <div style={{ fontSize: 12, marginBottom: 4 }}>默认倍率</div>
              <InputNumber style={{ width: '100%' }} min={0.1} step={0.5} value={tMultiplier} onChange={(v) => setTMultiplier(Number(v ?? 1))} />
            </div>
            <div>
              <div style={{ fontSize: 12, marginBottom: 4 }}>损耗率 (%)</div>
              <InputNumber style={{ width: '100%' }} min={0} max={50} step={0.5} value={tLossPct} onChange={(v) => setTLossPct(Number(v ?? 0))} />
            </div>
            <div>
              <div style={{ fontSize: 12, marginBottom: 4 }}>分摊方式</div>
              <Select
                style={{ width: '100%' }}
                value={tAlloc}
                onChange={setTAlloc}
                options={Object.entries(ALLOC_LABEL).map(([value, label]) => ({ value, label }))}
              />
            </div>
            <div>
              <div style={{ fontSize: 12, marginBottom: 4 }}>保底费用 (¥)</div>
              <InputNumber style={{ width: '100%' }} min={0} precision={2} value={tMinCharge} onChange={(v) => setTMinCharge(Number(v ?? 0))} />
            </div>
          </div>

          <div>
            <div style={{ fontSize: 12, marginBottom: 4 }}>备注</div>
            <Input value={tRemark} onChange={(e) => setTRemark(e.target.value)} placeholder="可选说明" />
          </div>
        </div>
      </Modal>
    </div>
  );
};
