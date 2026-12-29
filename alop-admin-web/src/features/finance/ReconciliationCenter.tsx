import React, { useCallback, useEffect, useState } from 'react';
import { App as AntApp, Button, Drawer, Select, Space, Table, Tag, Input } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { ArrowsClockwise, CloudArrowDown, PlayCircle, Scales, ShieldCheck, WarningCircle } from '@phosphor-icons/react';
import {
  reconciliationApi,
  withdrawAdminApi,
  type ReconciliationBatch,
  type ReconciliationException,
  type ReconciliationItem,
  type ReconciliationOverview,
} from '@/api/finance';
import { SagaDiscrepancyPanel } from '@/features/finance/SagaDiscrepancyPanel';
import { PermissionGuard } from '@/permissions/PermissionProvider';

const RESOLUTION_OPTIONS = [
  { value: 'RECHECK_CHANNEL', label: '重查渠道真态' },
  { value: 'PENDING_NEXT_DAY', label: '标记跨日复核' },
  { value: 'ADJUSTMENT_REQUESTED', label: '发起补单/调整申请' },
  { value: 'REFUND_INITIATED', label: '发起原路退款' },
  { value: 'MANUAL_CLOSED', label: '结案归档' },
];

const SEVERITY_COLOR: Record<string, string> = {
  CRITICAL: 'red',
  HIGH: 'volcano',
  MEDIUM: 'gold',
  LOW: 'blue',
};

const RESULT_COLOR: Record<string, string> = {
  MATCHED: 'green',
  AMOUNT_MISMATCH: 'red',
  CHANNEL_ONLY: 'volcano',
  LOCAL_ONLY: 'orange',
  PENDING_NEXT_DAY: 'blue',
  SAGA_MANUAL_INTERVENTION: 'red',
  SAGA_LEASE_EXPIRED_STALLED: 'volcano',
  SAGA_REFUND_RESERVATION_UNRECONCILED: 'red',
};

const parsePayload = (raw: string | null): Record<string, string> => {
  if (!raw) return {};
  try {
    return JSON.parse(raw) as Record<string, string>;
  } catch {
    return { raw };
  }
};

export const ReconciliationCenter: React.FC = () => {
  const { message } = AntApp.useApp();
  const [channel, setChannel] = useState('WECHAT');
  const [statementDate, setStatementDate] = useState(() => {
    const d = new Date();
    d.setDate(d.getDate() - 1);
    return d.toISOString().slice(0, 10);
  });
  const [overview, setOverview] = useState<ReconciliationOverview | null>(null);
  const [batches, setBatches] = useState<ReconciliationBatch[]>([]);
  const [exceptions, setExceptions] = useState<ReconciliationException[]>([]);
  const [loading, setLoading] = useState(false);

  const [itemsDrawerOpen, setItemsDrawerOpen] = useState(false);
  const [selectedBatch, setSelectedBatch] = useState<ReconciliationBatch | null>(null);
  const [batchItems, setBatchItems] = useState<ReconciliationItem[]>([]);

  const [resolveDrawerOpen, setResolveDrawerOpen] = useState(false);
  const [selectedEx, setSelectedEx] = useState<ReconciliationException | null>(null);
  const [resolutionType, setResolutionType] = useState('RECHECK_CHANNEL');
  const [resolutionReason, setResolutionReason] = useState('');
  const [resolving, setResolving] = useState(false);
  const [fiveLayerResult, setFiveLayerResult] = useState<{
    balanced: boolean;
    l3CollectionAllocationMismatches: number;
    l4InvoiceQuotaMismatches: number;
    l5LedgerImbalances: number;
  } | null>(null);
  const [payoutResult, setPayoutResult] = useState<{
    balanced: boolean;
    matchedCount: number;
    mismatchCount: number;
    channelOnlyCount: number;
    localOnlyCount: number;
    unknownStaleCount: number;
  } | null>(null);
  const [pullDrawerOpen, setPullDrawerOpen] = useState(false);
  const [pullMerchantId, setPullMerchantId] = useState('1600001001');
  const [pullCredentialRef, setPullCredentialRef] = useState('secret://tenant/100/wechat');
  const [pulling, setPulling] = useState(false);
  const [sagaRefreshSignal, setSagaRefreshSignal] = useState(0);

  const loadAll = useCallback(async () => {
    setLoading(true);
    try {
      const [ov, bs, exs] = await Promise.all([
        reconciliationApi.getOverview(),
        reconciliationApi.listBatches(),
        reconciliationApi.listExceptions(),
      ]);
      setOverview(ov);
      setBatches(bs.items || []);
      setExceptions(exs.items || []);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '加载对账中心数据失败');
      setOverview(null);
      setBatches([]);
      setExceptions([]);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  const handleExecute = async () => {
    setLoading(true);
    try {
      const batch = await reconciliationApi.executeBatch(channel, statementDate);
      message.success(`批次 ${batch.batchNo} 执行完成：${batch.status}`);
      await loadAll();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '执行对账批次失败');
    } finally {
      setLoading(false);
    }
  };

  const handleFiveLayerCheck = async () => {
    setLoading(true);
    try {
      const res = await reconciliationApi.runFiveLayerCheck(statementDate);
      setFiveLayerResult(res);
      if (res.balanced) {
        message.success('L3/L4/L5 五层校验全部平衡');
      } else {
        message.warning(`发现 ${res.totalExceptionsRecorded} 条 L3/L4/L5 差异，已写入异常池并阻塞合同关闭`);
      }
      await loadAll();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '五层校验失败');
    } finally {
      setLoading(false);
    }
  };

  const handlePayoutCheck = async () => {
    setLoading(true);
    try {
      const wdRes = await withdrawAdminApi.list().catch(() => ({ items: [] }));
      const snapshots = (wdRes.items || []).map((w) => ({
        withdrawNo: w.withdrawNo,
        channel: w.channel,
        amount: Number(w.amount),
        status: w.status,
        providerBillNo: w.providerBillNo,
      }));
      const res = await reconciliationApi.checkPayouts({
        channel,
        statementDate,
        localPayouts: snapshots,
      });
      setPayoutResult(res);
      if (res.balanced) {
        message.success('出款单 T+1 对账全部平衡');
      } else {
        message.warning(`出款单对账发现 ${res.exceptionNos.length} 条异常，已落入异常池`);
      }
      await loadAll();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '出款单对账失败');
    } finally {
      setLoading(false);
    }
  };

  const handlePullStatement = async () => {
    if (!pullMerchantId.trim()) {
      message.warning('请填写商户号 merchantId');
      return;
    }
    setPulling(true);
    try {
      const res = await reconciliationApi.pullStatement({
        channel,
        merchantMode: 'TENANT_DIRECT',
        merchantId: pullMerchantId.trim(),
        credentialRef: pullCredentialRef.trim(),
        statementDate,
      });
      message.success(`官方账单拉取归档成功（新增 ${res.importedCount} 条，RustFS Key: ${res.archiveObjectKey || '未启用归档'}）`);
      setPullDrawerOpen(false);
      await loadAll();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '官方账单拉取失败（未配置证书时 fail-closed 503）');
    } finally {
      setPulling(false);
    }
  };

  const openBatchItems = async (batch: ReconciliationBatch) => {
    setSelectedBatch(batch);
    setItemsDrawerOpen(true);
    try {
      const res = await reconciliationApi.listBatchItems(batch.id);
      setBatchItems(res.items || []);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '加载对账明细失败');
      setBatchItems([]);
    }
  };

  const openResolve = (ex: ReconciliationException) => {
    setSelectedEx(ex);
    setResolutionType(ex.exceptionType === 'PENDING_NEXT_DAY' ? 'PENDING_NEXT_DAY' : 'RECHECK_CHANNEL');
    setResolutionReason('');
    setResolveDrawerOpen(true);
  };

  const submitResolve = async () => {
    if (!selectedEx) return;
    if (!resolutionReason.trim()) {
      message.warning('请填写处置备注以留存审计链');
      return;
    }
    setResolving(true);
    try {
      await reconciliationApi.resolveException(selectedEx.id, resolutionType, resolutionReason.trim());
      message.success('差异已处置并留痕');
      setResolveDrawerOpen(false);
      await loadAll();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '处置失败');
    } finally {
      setResolving(false);
    }
  };

  const batchColumns: ColumnsType<ReconciliationBatch> = [
    {
      title: '批次号',
      dataIndex: 'batchNo',
      key: 'batchNo',
      width: 260,
      render: (val: string) => <span className="alop-mono" style={{ whiteSpace: 'nowrap' }}>{val}</span>,
    },
    { title: '渠道', dataIndex: 'channel', key: 'channel', width: 100 },
    { title: '账单日', dataIndex: 'statementDate', key: 'statementDate', width: 120 },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 110,
      render: (status: string) => (
        <Tag color={status === 'MATCHED' ? 'green' : status === 'EXCEPTION' ? 'red' : 'blue'}>{status}</Tag>
      ),
    },
    { title: '渠道笔数', dataIndex: 'totalChannelCount', key: 'totalChannelCount', width: 90 },
    { title: '本地笔数', dataIndex: 'totalLocalCount', key: 'totalLocalCount', width: 90 },
    { title: '匹配笔数', dataIndex: 'matchedCount', key: 'matchedCount', width: 90 },
    {
      title: '异常笔数',
      dataIndex: 'exceptionCount',
      key: 'exceptionCount',
      width: 90,
      render: (count: number) => (
        <span style={{ color: count > 0 ? '#cf1322' : undefined, fontWeight: count > 0 ? 600 : 400 }}>
          {count}
        </span>
      ),
    },
    {
      title: '操作',
      key: 'actions',
      width: 110,
      render: (_, row) => (
        <Button size="small" type="link" onClick={() => void openBatchItems(row)}>
          查看明细
        </Button>
      ),
    },
  ];

  const exceptionColumns: ColumnsType<ReconciliationException> = [
    { title: '异常编号', dataIndex: 'exceptionNo', key: 'exceptionNo', width: 210 },
    {
      title: '差异类型',
      dataIndex: 'exceptionType',
      key: 'exceptionType',
      width: 150,
      render: (val: string) => <Tag color={RESULT_COLOR[val] || 'default'}>{val}</Tag>,
    },
    {
      title: '等级',
      dataIndex: 'severity',
      key: 'severity',
      width: 100,
      render: (val: string) => <Tag color={SEVERITY_COLOR[val] || 'default'}>{val}</Tag>,
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 100,
      render: (val: string) => <Tag color={val === 'OPEN' ? 'red' : 'green'}>{val}</Tag>,
    },
    {
      title: '处置备注',
      dataIndex: 'resolutionReason',
      key: 'resolutionReason',
      ellipsis: true,
      render: (val: string | null) => val || '—',
    },
    {
      title: '操作',
      key: 'actions',
      width: 110,
      render: (_, row) =>
        row.status === 'OPEN' ? (
          <PermissionGuard code="reconciliation:handle">
            <Button size="small" type="link" onClick={() => openResolve(row)}>
              对比与处置
            </Button>
          </PermissionGuard>
        ) : (
          <span style={{ color: '#8c8c8c', fontSize: 12 }}>{row.resolutionType}</span>
        ),
    },
  ];

  const itemColumns: ColumnsType<ReconciliationItem> = [
    { title: '渠道流水号', dataIndex: 'channelTradeNo', key: 'channelTradeNo', width: 170, render: (v) => v || '—' },
    { title: '本地收款单号', dataIndex: 'paymentNo', key: 'paymentNo', width: 160, render: (v) => v || '—' },
    { title: '渠道金额', dataIndex: 'channelAmount', key: 'channelAmount', width: 110, render: (v) => (v != null ? `¥${Number(v).toFixed(2)}` : '—') },
    { title: '本地金额', dataIndex: 'localAmount', key: 'localAmount', width: 110, render: (v) => (v != null ? `¥${Number(v).toFixed(2)}` : '—') },
    {
      title: '差额',
      dataIndex: 'diffAmount',
      key: 'diffAmount',
      width: 110,
      render: (v: number | null) =>
        v == null ? '—' : (
          <span style={{ color: Math.abs(v) >= 0.01 ? '#cf1322' : '#389e0d', fontWeight: Math.abs(v) >= 0.01 ? 700 : 400 }}>
            {v >= 0 ? `+${v.toFixed(2)}` : v.toFixed(2)}
          </span>
        ),
    },
    {
      title: '结果',
      dataIndex: 'resultType',
      key: 'resultType',
      width: 140,
      render: (v: string) => <Tag color={RESULT_COLOR[v] || 'default'}>{v}</Tag>,
    },
  ];

  const channelMap = parsePayload(selectedEx?.channelPayload ?? null);
  const localMap = parsePayload(selectedEx?.localPayload ?? null);

  return (
    <div className="alop-panel" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <div className="alop-panel-head">
        <div>
          <h2 className="alop-page-h2" style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <Scales size={18} weight="duotone" />
            对账中心（L1/L2 零容差）
          </h2>
          <p className="alop-panel-subtitle">
            人民币零容差（|渠道金额 - 本地金额| ≥ ¥0.01 即判不平），23:55–00:05 标记跨日复核，严禁直接 SQL 修改历史金额。
          </p>
        </div>
        <Space wrap>
          <Select
            size="small"
            value={channel}
            onChange={setChannel}
            style={{ width: 116 }}
            options={[
              { value: 'WECHAT', label: '微信支付' },
              { value: 'ALIPAY', label: '支付宝' },
              { value: 'BANK', label: '银行转账' },
            ]}
          />
          <input
            type="date"
            value={statementDate}
            onChange={(e) => setStatementDate(e.target.value)}
            style={{ height: 24, padding: '0 8px', border: '1px solid #d9d9d9', borderRadius: 4, fontSize: 12 }}
          />
          <PermissionGuard code="reconciliation:handle">
            <Button
              size="small"
              type="primary"
              icon={<PlayCircle size={14} />}
              loading={loading}
              onClick={() => void handleExecute()}
            >
              执行对账
            </Button>
            <Button
              size="small"
              icon={<ShieldCheck size={14} />}
              loading={loading}
              onClick={() => void handleFiveLayerCheck()}
            >
              L3/L4/L5 五层校验
            </Button>
            <Button
              size="small"
              loading={loading}
              onClick={() => void handlePayoutCheck()}
            >
              出款单 T+1 对账
            </Button>
            <Button
              size="small"
              icon={<CloudArrowDown size={14} />}
              onClick={() => setPullDrawerOpen(true)}
            >
              拉取官方账单
            </Button>
          </PermissionGuard>
          <Button
            size="small"
            icon={<ArrowsClockwise size={14} />}
            loading={loading}
            onClick={() => {
              setSagaRefreshSignal((n) => n + 1);
              void loadAll();
            }}
          >
            刷新
          </Button>
        </Space>
      </div>

      {fiveLayerResult && (
        <div
          style={{
            padding: '10px 14px',
            borderRadius: 8,
            background: fiveLayerResult.balanced ? '#f6ffed' : '#fff1f0',
            border: `1px solid ${fiveLayerResult.balanced ? '#b7eb8f' : '#ffa39e'}`,
            display: 'flex',
            gap: 16,
            fontSize: 12,
          }}
        >
          <strong style={{ color: fiveLayerResult.balanced ? '#389e0d' : '#cf1322' }}>
            {fiveLayerResult.balanced ? '五层核对平衡' : '五层核对存在 CRITICAL 异常'}
          </strong>
          <span>L3 收款↔核销差异：{fiveLayerResult.l3CollectionAllocationMismatches}</span>
          <span>L4 核销↔诺诺额度差异：{fiveLayerResult.l4InvoiceQuotaMismatches}</span>
          <span>L5 双分录不平：{fiveLayerResult.l5LedgerImbalances}</span>
        </div>
      )}

      {payoutResult && (
        <div
          style={{
            padding: '10px 14px',
            borderRadius: 8,
            background: payoutResult.balanced ? '#f6ffed' : '#fff7e6',
            border: `1px solid ${payoutResult.balanced ? '#b7eb8f' : '#ffd591'}`,
            display: 'flex',
            flexWrap: 'wrap',
            gap: 16,
            fontSize: 12,
          }}
        >
          <strong style={{ color: payoutResult.balanced ? '#389e0d' : '#d46b08' }}>
            {payoutResult.balanced ? '出款单 T+1 对账平衡' : '出款单 T+1 存在差异/滞留'}
          </strong>
          <span>匹配：{payoutResult.matchedCount}</span>
          <span>金额不符：{payoutResult.mismatchCount}</span>
          <span>渠道多：{payoutResult.channelOnlyCount}</span>
          <span>本地多：{payoutResult.localOnlyCount}</span>
          <span>UNKNOWN 滞留：{payoutResult.unknownStaleCount}</span>
        </div>
      )}

      {/* KPI Strip */}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4, minmax(0, 1fr))', gap: 12 }}>
        <div style={{ padding: 12, borderRadius: 8, background: '#f8fafc', border: '1px solid #e2e8f0' }}>
          <div style={{ fontSize: 12, color: '#64748b' }}>最近批次状态</div>
          <div style={{ marginTop: 4, fontSize: 18, fontWeight: 700 }}>
            {overview?.latestBatchStatus || 'PENDING'}
          </div>
          <div style={{ fontSize: 11, color: '#94a3b8' }}>{overview?.latestStatementDate || '暂无批次'}</div>
        </div>
        <div style={{ padding: 12, borderRadius: 8, background: '#f8fafc', border: '1px solid #e2e8f0' }}>
          <div style={{ fontSize: 12, color: '#64748b' }}>匹配率</div>
          <div style={{ marginTop: 4, fontSize: 18, fontWeight: 700, color: '#0f766e' }}>
            {overview?.matchRatePercent != null ? `${overview.matchRatePercent.toFixed(2)}%` : '—'}
          </div>
          <div style={{ fontSize: 11, color: '#94a3b8' }}>匹配 {overview?.matchedCount ?? 0} 笔</div>
        </div>
        <div style={{ padding: 12, borderRadius: 8, background: '#f8fafc', border: '1px solid #e2e8f0' }}>
          <div style={{ fontSize: 12, color: '#64748b' }}>待处理异常</div>
          <div style={{ marginTop: 4, fontSize: 18, fontWeight: 700 }}>
            {overview?.openExceptionCount ?? 0}
          </div>
          <div style={{ fontSize: 11, color: '#94a3b8' }}>OPEN 状态总数</div>
        </div>
        <div
          style={{
            padding: 12,
            borderRadius: 8,
            background: (overview?.criticalExceptionCount ?? 0) > 0 ? '#fff1f0' : '#f8fafc',
            border: `1px solid ${(overview?.criticalExceptionCount ?? 0) > 0 ? '#ffa39e' : '#e2e8f0'}`,
          }}
        >
          <div style={{ fontSize: 12, color: '#64748b', display: 'flex', alignItems: 'center', gap: 4 }}>
            <WarningCircle size={13} color={(overview?.criticalExceptionCount ?? 0) > 0 ? '#cf1322' : '#64748b'} />
            CRITICAL 金额不符
          </div>
          <div
            style={{
              marginTop: 4,
              fontSize: 18,
              fontWeight: 700,
              color: (overview?.criticalExceptionCount ?? 0) > 0 ? '#cf1322' : '#0f172a',
            }}
          >
            {overview?.criticalExceptionCount ?? 0}
          </div>
          <div style={{ fontSize: 11, color: '#94a3b8' }}>阻塞关联业务关闭</div>
        </div>
      </div>

      {/* Batch Table */}
      <div>
        <div style={{ fontSize: 13, fontWeight: 600, marginBottom: 8 }}>对账批次台账</div>
        <Table
          size="small"
          rowKey="id"
          columns={batchColumns}
          dataSource={batches}
          loading={loading}
          pagination={{ pageSize: 5 }}
          scroll={{ x: 'max-content' }}
        />
      </div>

      {/* Exception Table */}
      <div>
        <div style={{ fontSize: 13, fontWeight: 600, marginBottom: 8 }}>对账差异异常池</div>
        <Table
          size="small"
          rowKey="id"
          columns={exceptionColumns}
          dataSource={exceptions}
          loading={loading}
          pagination={{ pageSize: 5 }}
          scroll={{ x: 820 }}
        />
      </div>

      {/* Saga Discrepancy Report Panel */}
      <SagaDiscrepancyPanel
        refreshSignal={sagaRefreshSignal}
        onExceptionsRecorded={loadAll}
      />

      {/* Batch Items Drawer */}
      <Drawer
        title={selectedBatch ? `批次明细 · ${selectedBatch.batchNo}` : '批次明细'}
        width={820}
        open={itemsDrawerOpen}
        onClose={() => setItemsDrawerOpen(false)}
      >
        <Table size="small" rowKey="id" columns={itemColumns} dataSource={batchItems} pagination={{ pageSize: 15 }} />
      </Drawer>

      {/* Exception Side-by-Side Comparison & Resolve Drawer */}
      <Drawer
        title={selectedEx ? `差异对比与处置 · ${selectedEx.exceptionNo}` : '差异对比与处置'}
        width={560}
        open={resolveDrawerOpen}
        onClose={() => setResolveDrawerOpen(false)}
      >
        {selectedEx && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
            <Space>
              <Tag color={RESULT_COLOR[selectedEx.exceptionType] || 'default'}>{selectedEx.exceptionType}</Tag>
              <Tag color={SEVERITY_COLOR[selectedEx.severity] || 'default'}>{selectedEx.severity}</Tag>
            </Space>

            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 12 }}>
              <div style={{ padding: 12, borderRadius: 8, border: '1px solid #e2e8f0', background: '#f8fafc' }}>
                <div style={{ fontWeight: 600, fontSize: 12, marginBottom: 6 }}>渠道记录</div>
                {Object.keys(channelMap).length === 0 ? (
                  <div style={{ color: '#94a3b8', fontSize: 12 }}>无渠道记录（LOCAL_ONLY）</div>
                ) : (
                  Object.entries(channelMap).map(([k, v]) => (
                    <div key={k} style={{ fontSize: 12, marginBottom: 4 }}>
                      <span style={{ color: '#64748b' }}>{k}：</span>
                      <span style={{ fontWeight: k === 'amount' ? 700 : 400 }}>{v || '—'}</span>
                    </div>
                  ))
                )}
              </div>

              <div style={{ padding: 12, borderRadius: 8, border: '1px solid #e2e8f0', background: '#f8fafc' }}>
                <div style={{ fontWeight: 600, fontSize: 12, marginBottom: 6 }}>本地记录</div>
                {Object.keys(localMap).length === 0 ? (
                  <div style={{ color: '#94a3b8', fontSize: 12 }}>无本地记录（CHANNEL_ONLY）</div>
                ) : (
                  Object.entries(localMap).map(([k, v]) => (
                    <div key={k} style={{ fontSize: 12, marginBottom: 4 }}>
                      <span style={{ color: '#64748b' }}>{k}：</span>
                      <span style={{ fontWeight: k === 'amount' ? 700 : 400 }}>{v || '—'}</span>
                    </div>
                  ))
                )}
              </div>
            </div>

            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              <label style={{ fontSize: 12, fontWeight: 600 }}>合规处置动作</label>
              <Select value={resolutionType} onChange={setResolutionType} options={RESOLUTION_OPTIONS} />
            </div>

            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              <label style={{ fontSize: 12, fontWeight: 600 }}>处置备注（必填留痕）</label>
              <Input.TextArea
                rows={4}
                value={resolutionReason}
                onChange={(e) => setResolutionReason(e.target.value)}
                placeholder="例如：已通过 PaymentProviderQueryPort 核实渠道实收差额 ¥0.01，已发起独立调整单..."
              />
            </div>

            <Space style={{ justifyContent: 'flex-end' }}>
              <Button onClick={() => setResolveDrawerOpen(false)}>取消</Button>
              <Button type="primary" loading={resolving} onClick={() => void submitResolve()}>
                确认处置并留痕
              </Button>
            </Space>
          </div>
        )}
      </Drawer>
      {/* Official Statement Pull Drawer */}
      <Drawer
        title={`拉取官方对账单 · ${channel} (${statementDate})`}
        width={440}
        open={pullDrawerOpen}
        onClose={() => setPullDrawerOpen(false)}
      >
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <div style={{ fontSize: 12, color: '#64748b', lineHeight: 1.5 }}>
            按 <strong>TENANT_DIRECT</strong> 商户 <code>credential_ref</code> 隔离拉取官方 CSV 并附带 SHA-256 哈希归档至 RustFS。若尚未接入真实商户证书，后端将 fail-closed 返回 503。
          </div>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
            <label style={{ fontSize: 12, fontWeight: 600 }}>租户商户号（merchantId）</label>
            <Input value={pullMerchantId} onChange={(e) => setPullMerchantId(e.target.value)} />
          </div>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
            <label style={{ fontSize: 12, fontWeight: 600 }}>SecretManager 凭据引用（credential_ref）</label>
            <Input value={pullCredentialRef} onChange={(e) => setPullCredentialRef(e.target.value)} />
          </div>
          <Space style={{ justifyContent: 'flex-end' }}>
            <Button onClick={() => setPullDrawerOpen(false)}>取消</Button>
            <Button type="primary" loading={pulling} onClick={() => void handlePullStatement()}>
              拉取并归档至 RustFS
            </Button>
          </Space>
        </div>
      </Drawer>
    </div>
  );
};
