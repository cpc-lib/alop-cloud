import React, { useCallback, useEffect, useState } from 'react';
import { App as AntApp, Badge, Button, Drawer, Select, Space, Table, Tabs, Tag, Tooltip } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowsClockwise,
  CheckCircle,
  ClockCountdown,
  GitBranch,
  ShieldWarning,
  WarningOctagon,
} from '@phosphor-icons/react';
import {
  reconciliationApi,
  type SagaDiscrepancyItem,
  type SagaDiscrepancyReport,
  type UnreconciledRefundReservationItem,
} from '@/api/finance';
import { PermissionGuard } from '@/permissions/PermissionProvider';

interface SagaDiscrepancyPanelProps {
  refreshSignal?: number;
  onExceptionsRecorded?: () => Promise<void> | void;
}

const STALE_THRESHOLD_OPTIONS = [
  { value: 5, label: '滞留阈值：5 分钟' },
  { value: 15, label: '滞留阈值：15 分钟（默认）' },
  { value: 30, label: '滞留阈值：30 分钟' },
  { value: 60, label: '滞留阈值：1 小时' },
  { value: 1440, label: '滞留阈值：24 小时' },
];

const SAGA_STATUS_META: Record<string, { label: string; color: string }> = {
  RUNNING: { label: '执行中', color: 'processing' },
  RETRY_WAIT: { label: '待重试', color: 'gold' },
  COMPENSATING: { label: '逆序补偿中', color: 'orange' },
  MANUAL_INTERVENTION: { label: '人工介入停车', color: 'red' },
  COMPLETED: { label: '已完成', color: 'green' },
  COMPENSATED: { label: '已补偿', color: 'cyan' },
};

const DISCREPANCY_KIND_META: Record<string, { label: string; color: string }> = {
  MANUAL_INTERVENTION: { label: '人工介入停车', color: 'red' },
  LEASE_EXPIRED_STALLED: { label: '租约过期停滞', color: 'volcano' },
  RETRY_OVERDUE: { label: '重试逾期未执行', color: 'gold' },
  STEP_UNKNOWN: { label: '步骤真态未知 (UNKNOWN)', color: 'magenta' },
  STEP_FAILED: { label: '步骤失败', color: 'orange' },
  REFUND_RESERVATION_MISSING_SAGA: { label: '缺失对账 Saga', color: 'red' },
  REFUND_RESERVATION_SAGA_PARKED: { label: '关联 Saga 已停车', color: 'red' },
  REFUND_RESERVATION_SAGA_STALLED: { label: '关联 Saga 停滞中', color: 'volcano' },
};

const SAGA_TYPE_LABEL: Record<string, string> = {
  'finance.refund.reconcile': '退款预留对账',
  'payment.refund_reservation': '支付退款预留',
  'invoice.quota_issue': '发票额度预占签发',
  'agreement.sign': '合同签署',
  'agreement.resource_transfer': '合同资源转移',
  'billing.bill_lifecycle': '账单签发流转',
  'ap.payout_execution': 'AP 出款执行',
};

const formatDateTime = (raw: string | null | undefined): string => {
  if (!raw) return '—';
  return raw.replace('T', ' ').slice(0, 19);
};

export const SagaDiscrepancyPanel: React.FC<SagaDiscrepancyPanelProps> = ({
  refreshSignal = 0,
  onExceptionsRecorded,
}) => {
  const { message } = AntApp.useApp();
  const [staleMinutes, setStaleMinutes] = useState<number>(15);
  const [report, setReport] = useState<SagaDiscrepancyReport | null>(null);
  const [loading, setLoading] = useState(false);
  const [checking, setChecking] = useState(false);
  const [activeTab, setActiveTab] = useState<string>('sagas');
  const [inspectItem, setInspectItem] = useState<SagaDiscrepancyItem | null>(null);

  const loadReport = useCallback(async () => {
    setLoading(true);
    try {
      const data = await reconciliationApi.getSagaDiscrepancies({
        staleThresholdMinutes: staleMinutes,
        limit: 100,
      });
      setReport(data);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '加载 Saga 差异报表失败');
      setReport(null);
    } finally {
      setLoading(false);
    }
  }, [message, staleMinutes]);

  useEffect(() => {
    void loadReport();
  }, [loadReport, refreshSignal]);

  const handleRunCheck = async () => {
    setChecking(true);
    try {
      const res = await reconciliationApi.checkSagaDiscrepancies({
        staleThresholdMinutes: staleMinutes,
        limit: 100,
      });
      setReport(res);
      if (res.recordedExceptionNos.length === 0 && res.healthy) {
        message.success('Saga 巡检完成：所有事务与退款预留状态健康，零差异');
      } else {
        message.warning(
          `Saga 巡检发现异常并幂等落库 ${res.recordedExceptionNos.length} 条对账异常（CRITICAL 异常将自动阻塞合同关闭）`
        );
      }
      if (onExceptionsRecorded) {
        await onExceptionsRecorded();
      }
    } catch (err) {
      message.error(err instanceof Error ? err.message : '执行 Saga 差异巡检失败');
    } finally {
      setChecking(false);
    }
  };

  const sagaColumns: ColumnsType<SagaDiscrepancyItem> = [
    {
      title: 'Saga ID',
      dataIndex: 'sagaId',
      key: 'sagaId',
      width: 110,
      render: (val: number) => <span className="alop-mono" style={{ whiteSpace: 'nowrap' }}>#{val}</span>,
    },
    {
      title: 'Saga 类型',
      dataIndex: 'sagaType',
      key: 'sagaType',
      width: 210,
      render: (val: string) => (
        <Tooltip title={val}>
          <div style={{ whiteSpace: 'nowrap' }}>
            <span style={{ fontWeight: 500 }}>{SAGA_TYPE_LABEL[val] || val}</span>
            {SAGA_TYPE_LABEL[val] && (
              <div className="alop-mono" style={{ fontSize: 11, color: '#64748b' }}>
                {val}
              </div>
            )}
          </div>
        </Tooltip>
      ),
    },
    {
      title: '业务键 (sagaKey)',
      dataIndex: 'sagaKey',
      key: 'sagaKey',
      width: 200,
      render: (val: string) => <span className="alop-mono" style={{ whiteSpace: 'nowrap' }}>{val}</span>,
    },
    {
      title: '差异分类',
      dataIndex: 'discrepancyKind',
      key: 'discrepancyKind',
      width: 175,
      render: (val: string) => {
        const meta = DISCREPANCY_KIND_META[val] || { label: val, color: 'default' };
        return <Tag color={meta.color}>{meta.label}</Tag>;
      },
    },
    {
      title: '实例状态',
      dataIndex: 'status',
      key: 'status',
      width: 120,
      render: (val: string) => {
        const meta = SAGA_STATUS_META[val] || { label: val, color: 'default' };
        return <Tag color={meta.color}>{meta.label}</Tag>;
      },
    },
    {
      title: '异常步骤',
      key: 'failedStep',
      width: 200,
      render: (_, row) =>
        row.failedStepName ? (
          <Space size={4} style={{ whiteSpace: 'nowrap' }}>
            <span className="alop-mono" style={{ fontSize: 12 }}>{row.failedStepName}</span>
            {row.failedStepStatus && (
              <Tag color={row.failedStepStatus === 'UNKNOWN' ? 'magenta' : 'red'}>
                {row.failedStepStatus}
              </Tag>
            )}
          </Space>
        ) : (
          <span style={{ color: '#94a3b8' }}>—</span>
        ),
    },
    {
      title: '重试',
      dataIndex: 'attemptCount',
      key: 'attemptCount',
      width: 68,
      align: 'right',
    },
    {
      title: '最近错误',
      dataIndex: 'lastError',
      key: 'lastError',
      width: 240,
      ellipsis: true,
      render: (val: string | null, row) => {
        const text = val || row.failedStepError;
        return text ? (
          <Tooltip title={text}>
            <span>{text}</span>
          </Tooltip>
        ) : (
          <span style={{ color: '#94a3b8' }}>—</span>
        );
      },
    },
    {
      title: '租约 / 重试时间',
      key: 'timing',
      width: 165,
      render: (_, row) => (
        <span className="alop-mono" style={{ fontSize: 12, whiteSpace: 'nowrap' }}>
          {formatDateTime(row.leaseUntil || row.nextRetryAt || row.updatedAt)}
        </span>
      ),
    },
    {
      title: '操作',
      key: 'actions',
      width: 90,
      fixed: 'right',
      render: (_, row) => (
        <Button size="small" type="link" onClick={() => setInspectItem(row)}>
          诊断详情
        </Button>
      ),
    },
  ];

  const refundColumns: ColumnsType<UnreconciledRefundReservationItem> = [
    {
      title: '预留单号',
      dataIndex: 'reservationNo',
      key: 'reservationNo',
      width: 180,
      render: (val: string) => <span className="alop-mono" style={{ whiteSpace: 'nowrap' }}>{val}</span>,
    },
    {
      title: '退款请求号 (refundRequestId)',
      dataIndex: 'refundRequestId',
      key: 'refundRequestId',
      width: 220,
      render: (val: string) => <span className="alop-mono" style={{ whiteSpace: 'nowrap' }}>{val}</span>,
    },
    {
      title: '预留金额',
      dataIndex: 'reservedAmount',
      key: 'reservedAmount',
      width: 120,
      align: 'right',
      render: (val: number | null, row) =>
        val != null ? (
          <span className="alop-mono" style={{ fontWeight: 600, whiteSpace: 'nowrap' }}>
            {row.currency === 'CNY' || !row.currency ? '¥' : `${row.currency} `}
            {Number(val).toFixed(2)}
          </span>
        ) : (
          '—'
        ),
    },
    {
      title: '交叉核对结论',
      dataIndex: 'discrepancyKind',
      key: 'discrepancyKind',
      width: 165,
      render: (val: string) => {
        const meta = DISCREPANCY_KIND_META[val] || { label: val, color: 'red' };
        return <Tag color={meta.color}>{meta.label}</Tag>;
      },
    },
    {
      title: '关联 Saga',
      key: 'sagaStatus',
      width: 170,
      render: (_, row) => {
        if (row.sagaId == null) {
          return <Tag color="red">无 Saga 记录</Tag>;
        }
        const meta = SAGA_STATUS_META[row.sagaStatus || ''] || {
          label: row.sagaStatus || '未知',
          color: 'default',
        };
        return (
          <Space size={4} style={{ whiteSpace: 'nowrap' }}>
            <span className="alop-mono" style={{ fontSize: 12 }}>#{row.sagaId}</span>
            <Tag color={meta.color}>{meta.label}</Tag>
          </Space>
        );
      },
    },
    {
      title: '预留创建时间',
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 165,
      render: (val: string | null) => (
        <span className="alop-mono" style={{ fontSize: 12, whiteSpace: 'nowrap' }}>
          {formatDateTime(val)}
        </span>
      ),
    },
    {
      title: 'Saga 报错信息',
      dataIndex: 'sagaLastError',
      key: 'sagaLastError',
      ellipsis: true,
      render: (val: string | null) =>
        val ? (
          <Tooltip title={val}>
            <span>{val}</span>
          </Tooltip>
        ) : (
          <span style={{ color: '#94a3b8' }}>—</span>
        ),
    },
  ];

  const manualCount = report?.manualInterventionCount ?? 0;
  const leaseExpiredCount = report?.leaseExpiredCount ?? 0;
  const unknownStepCount = report?.unknownStepCount ?? 0;
  const retryWaitCount = report?.retryWaitCount ?? 0;
  const unreconciledRefundCount = report?.unreconciledRefundReservationCount ?? 0;
  const isHealthy = report ? report.healthy : true;

  return (
    <div
      style={{
        display: 'flex',
        flexDirection: 'column',
        gap: 14,
        padding: 16,
        borderRadius: 10,
        border: `1px solid ${isHealthy ? '#e2e8f0' : '#ffa39e'}`,
        background: '#ffffff',
      }}
    >
      {/* Header */}
      <div
        style={{
          display: 'flex',
          flexWrap: 'wrap',
          justifyContent: 'space-between',
          alignItems: 'flex-start',
          gap: 12,
        }}
      >
        <div>
          <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
            <GitBranch size={17} weight="duotone" color="#0f766e" />
            <span style={{ fontSize: 15, fontWeight: 700, color: '#0f172a' }}>
              Saga 分布式事务差异报表
            </span>
            {report && (
              <Tag
                icon={isHealthy ? <CheckCircle size={12} /> : <WarningOctagon size={12} />}
                color={isHealthy ? 'green' : 'red'}
              >
                {isHealthy ? '健康 · 零异常' : '存在 Saga 差异'}
              </Tag>
            )}
            {report?.evaluatedAt && (
              <span className="alop-mono" style={{ fontSize: 11, color: '#94a3b8' }}>
                评估时间：{formatDateTime(report.evaluatedAt)} UTC
              </span>
            )}
          </div>
          <div style={{ fontSize: 12, color: '#64748b', marginTop: 4 }}>
            巡检 <code>saga_instance</code> / <code>saga_step</code> 人工停车、租约超时与 <code>UNKNOWN</code> 未决步骤，并交叉核对超期 <code>RESERVED</code> 退款预留；资金 <code>UNKNOWN</code> 严禁盲重试。
          </div>
        </div>

        <Space wrap>
          <Select
            size="small"
            value={staleMinutes}
            onChange={(v) => setStaleMinutes(v)}
            style={{ width: 176 }}
            options={STALE_THRESHOLD_OPTIONS}
          />
          <PermissionGuard code="reconciliation:handle">
            <Button
              size="small"
              type="primary"
              danger={!isHealthy}
              icon={<ShieldWarning size={14} />}
              loading={checking}
              onClick={() => void handleRunCheck()}
            >
              执行 Saga 巡检落库
            </Button>
          </PermissionGuard>
          <Button
            size="small"
            icon={<ArrowsClockwise size={14} />}
            loading={loading}
            onClick={() => void loadReport()}
          >
            刷新报表
          </Button>
        </Space>
      </div>

      {/* 5-Card KPI Strip */}
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fit, minmax(150px, 1fr))',
          gap: 10,
        }}
      >
        <div
          style={{
            padding: 12,
            borderRadius: 8,
            background: manualCount > 0 ? '#fff1f0' : '#f8fafc',
            border: `1px solid ${manualCount > 0 ? '#ffa39e' : '#e2e8f0'}`,
          }}
        >
          <div style={{ fontSize: 12, color: '#64748b' }}>人工介入停车</div>
          <div
            className="alop-mono"
            style={{
              marginTop: 4,
              fontSize: 20,
              fontWeight: 700,
              color: manualCount > 0 ? '#cf1322' : '#0f172a',
            }}
          >
            {manualCount}
          </div>
          <div style={{ fontSize: 11, color: '#94a3b8' }}>MANUAL_INTERVENTION</div>
        </div>

        <div
          style={{
            padding: 12,
            borderRadius: 8,
            background: leaseExpiredCount > 0 ? '#fff7e6' : '#f8fafc',
            border: `1px solid ${leaseExpiredCount > 0 ? '#ffd591' : '#e2e8f0'}`,
          }}
        >
          <div style={{ fontSize: 12, color: '#64748b' }}>租约过期停滞</div>
          <div
            className="alop-mono"
            style={{
              marginTop: 4,
              fontSize: 20,
              fontWeight: 700,
              color: leaseExpiredCount > 0 ? '#d46b08' : '#0f172a',
            }}
          >
            {leaseExpiredCount}
          </div>
          <div style={{ fontSize: 11, color: '#94a3b8' }}>RUNNING/COMPENSATING 超时</div>
        </div>

        <div
          style={{
            padding: 12,
            borderRadius: 8,
            background: unknownStepCount > 0 ? '#fff0f6' : '#f8fafc',
            border: `1px solid ${unknownStepCount > 0 ? '#ffadd2' : '#e2e8f0'}`,
          }}
        >
          <div style={{ fontSize: 12, color: '#64748b' }}>UNKNOWN 未决步骤</div>
          <div
            className="alop-mono"
            style={{
              marginTop: 4,
              fontSize: 20,
              fontWeight: 700,
              color: unknownStepCount > 0 ? '#c41d7f' : '#0f172a',
            }}
          >
            {unknownStepCount}
          </div>
          <div style={{ fontSize: 11, color: '#94a3b8' }}>严禁盲重试，须查上游真态</div>
        </div>

        <div
          style={{
            padding: 12,
            borderRadius: 8,
            background: '#f8fafc',
            border: '1px solid #e2e8f0',
          }}
        >
          <div style={{ fontSize: 12, color: '#64748b', display: 'flex', alignItems: 'center', gap: 4 }}>
            <ClockCountdown size={13} />
            待重试队列
          </div>
          <div
            className="alop-mono"
            style={{
              marginTop: 4,
              fontSize: 20,
              fontWeight: 700,
              color: retryWaitCount > 0 ? '#d48806' : '#0f172a',
            }}
          >
            {retryWaitCount}
          </div>
          <div style={{ fontSize: 11, color: '#94a3b8' }}>RETRY_WAIT 待退避重驱动</div>
        </div>

        <div
          style={{
            padding: 12,
            borderRadius: 8,
            background: unreconciledRefundCount > 0 ? '#fff1f0' : '#f8fafc',
            border: `1px solid ${unreconciledRefundCount > 0 ? '#ffa39e' : '#e2e8f0'}`,
          }}
        >
          <div style={{ fontSize: 12, color: '#64748b' }}>超期未核对退款预留</div>
          <div
            className="alop-mono"
            style={{
              marginTop: 4,
              fontSize: 20,
              fontWeight: 700,
              color: unreconciledRefundCount > 0 ? '#cf1322' : '#0f172a',
            }}
          >
            {unreconciledRefundCount}
          </div>
          <div style={{ fontSize: 11, color: '#94a3b8' }}>RESERVED &gt; {staleMinutes} 分钟</div>
        </div>
      </div>

      {/* Status Distribution Chips */}
      {report && report.statusBreakdown.length > 0 && (
        <div
          style={{
            display: 'flex',
            flexWrap: 'wrap',
            alignItems: 'center',
            gap: 8,
            padding: '8px 12px',
            borderRadius: 8,
            background: '#f8fafc',
            border: '1px solid #e2e8f0',
            fontSize: 12,
          }}
        >
          <span style={{ color: '#475569', fontWeight: 600 }}>实例分布：</span>
          {report.statusBreakdown.map((b) => {
            const meta = SAGA_STATUS_META[b.status] || { label: b.status, color: 'default' };
            return (
              <Tag key={`${b.sagaType}-${b.status}`} color={meta.color} style={{ margin: 0 }}>
                {SAGA_TYPE_LABEL[b.sagaType] || b.sagaType} · {meta.label}：{b.count}
              </Tag>
            );
          })}
        </div>
      )}

      {/* Recorded Exception Notice */}
      {report && report.recordedExceptionNos.length > 0 && (
        <div
          style={{
            padding: '8px 12px',
            borderRadius: 8,
            background: '#fff1f0',
            border: '1px solid #ffa39e',
            fontSize: 12,
            color: '#a8071a',
          }}
        >
          本次巡检已幂等写入 <strong>{report.recordedExceptionNos.length}</strong> 条对账异常：
          <span className="alop-mono" style={{ marginLeft: 6 }}>
            {report.recordedExceptionNos.join(', ')}
          </span>
        </div>
      )}

      {/* Discrepancy Tables */}
      <Tabs
        size="small"
        activeKey={activeTab}
        onChange={setActiveTab}
        items={[
          {
            key: 'sagas',
            label: (
              <Space size={6}>
                <span>Saga 异常明细</span>
                <Badge
                  count={report?.sagaDiscrepancies.length ?? 0}
                  showZero
                  color={(report?.sagaDiscrepancies.length ?? 0) > 0 ? '#cf1322' : '#94a3b8'}
                />
              </Space>
            ),
            children: (
              <Table
                size="small"
                rowKey="sagaId"
                columns={sagaColumns}
                dataSource={report?.sagaDiscrepancies ?? []}
                loading={loading}
                pagination={{ pageSize: 5 }}
                scroll={{ x: 'max-content' }}
                locale={{ emptyText: '当前租户无 Saga 异常记录' }}
              />
            ),
          },
          {
            key: 'refunds',
            label: (
              <Space size={6}>
                <span>超期退款预留交叉核对</span>
                <Badge
                  count={report?.unreconciledRefundReservations.length ?? 0}
                  showZero
                  color={
                    (report?.unreconciledRefundReservations.length ?? 0) > 0 ? '#cf1322' : '#94a3b8'
                  }
                />
              </Space>
            ),
            children: (
              <Table
                size="small"
                rowKey="reservationId"
                columns={refundColumns}
                dataSource={report?.unreconciledRefundReservations ?? []}
                loading={loading}
                pagination={{ pageSize: 5 }}
                scroll={{ x: 'max-content' }}
                locale={{ emptyText: `无超过 ${staleMinutes} 分钟未核对的 RESERVED 退款预留` }}
              />
            ),
          },
        ]}
      />

      {/* Diagnostic Drawer */}
      <Drawer
        title={inspectItem ? `Saga 诊断详情 · #${inspectItem.sagaId}` : 'Saga 诊断详情'}
        width={520}
        open={inspectItem !== null}
        onClose={() => setInspectItem(null)}
      >
        {inspectItem && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 14, fontSize: 13 }}>
            <Space wrap>
              <Tag color={DISCREPANCY_KIND_META[inspectItem.discrepancyKind]?.color || 'default'}>
                {DISCREPANCY_KIND_META[inspectItem.discrepancyKind]?.label || inspectItem.discrepancyKind}
              </Tag>
              <Tag color={SAGA_STATUS_META[inspectItem.status]?.color || 'default'}>
                {SAGA_STATUS_META[inspectItem.status]?.label || inspectItem.status}
              </Tag>
            </Space>

            <div
              style={{
                padding: 12,
                borderRadius: 8,
                background: '#f8fafc',
                border: '1px solid #e2e8f0',
                display: 'grid',
                gridTemplateColumns: '110px 1fr',
                rowGap: 8,
                columnGap: 10,
              }}
            >
              <span style={{ color: '#64748b' }}>Saga 类型</span>
              <span className="alop-mono">{inspectItem.sagaType}</span>
              <span style={{ color: '#64748b' }}>业务键</span>
              <span className="alop-mono">{inspectItem.sagaKey}</span>
              <span style={{ color: '#64748b' }}>重试次数</span>
              <span className="alop-mono">{inspectItem.attemptCount}</span>
              <span style={{ color: '#64748b' }}>异常步骤</span>
              <span className="alop-mono">
                {inspectItem.failedStepName
                  ? `${inspectItem.failedStepName} (${inspectItem.failedStepStatus || '—'})`
                  : '—'}
              </span>
              <span style={{ color: '#64748b' }}>租约截止</span>
              <span className="alop-mono">{formatDateTime(inspectItem.leaseUntil)}</span>
              <span style={{ color: '#64748b' }}>下次重试</span>
              <span className="alop-mono">{formatDateTime(inspectItem.nextRetryAt)}</span>
              <span style={{ color: '#64748b' }}>最近更新</span>
              <span className="alop-mono">{formatDateTime(inspectItem.updatedAt)}</span>
            </div>

            <div>
              <div style={{ fontWeight: 600, marginBottom: 6 }}>最近错误信息</div>
              <div
                className="alop-mono"
                style={{
                  padding: 10,
                  borderRadius: 6,
                  background: '#fff1f0',
                  border: '1px solid #ffa39e',
                  color: '#a8071a',
                  wordBreak: 'break-word',
                  fontSize: 12,
                }}
              >
                {inspectItem.lastError || inspectItem.failedStepError || '无错误详情'}
              </div>
            </div>

            <div
              style={{
                padding: 12,
                borderRadius: 8,
                background: '#fffbe6',
                border: '1px solid #ffe58f',
                fontSize: 12,
                color: '#874d00',
                lineHeight: 1.6,
              }}
            >
              <strong>处置指引：</strong>
              {inspectItem.status === 'MANUAL_INTERVENTION' ||
              inspectItem.failedStepStatus === 'UNKNOWN' ? (
                <>
                  当前 Saga 处于人工介入停车 / UNKNOWN 状态，系统已自动停止盲重试。请先通过上游通道（如支付网关对账单或 <code>reconcileUnknown</code> 接口）确认真实终态，再在上方「对账差异异常池」完成合规处置并留痕。
                </>
              ) : (
                <>
                  当前 Saga 处于租约超时或重试逾期状态，请检查目标服务的 <code>alop.saga.recovery.enabled=true</code> 恢复调度健康状态及下游依赖连通性；必要时点击「执行 Saga 巡检落库」将其转入异常池追踪。
                </>
              )}
            </div>
          </div>
        )}
      </Drawer>
    </div>
  );
};
