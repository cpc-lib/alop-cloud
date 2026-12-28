import React, { useCallback, useEffect, useState } from 'react';
import { Alert, App as AntApp, Button, Input, Select, Space, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { ArrowsClockwise, ArrowSquareOut, CheckCircle, CreditCard, HandCoins, MapPin, PaperPlaneTilt, Receipt } from '@phosphor-icons/react';
import { getWorkflowInstance, startWorkflowInstance, type WorkflowInstanceView } from '@/api/approval';
import { workOrderBillingDispatchApi, type WorkOrderCharge, type WorkOrderPoolItem } from '@/api/operations';
import type { TabKey } from '@/config/navigation';
import { PermissionGuard } from '@/permissions/PermissionProvider';
import { useLeasingFlowStore } from '@/stores/leasingFlowStore';

const ASSIGNEE_TYPE_LABEL: Record<string, string> = {
  EXTERNAL_FREELANCER: '外部接单师傅',
  VENDOR_COMPANY: '合作维修公司',
  INTERNAL_STAFF: '内部物业人员',
};

const PAYMENT_STATUS_META: Record<string, { label: string; color: string }> = {
  NOT_REQUIRED: { label: '无需付款', color: 'default' },
  PENDING_QUOTE: { label: '待报价', color: 'default' },
  QUOTED: { label: '待租客确认报价', color: 'processing' },
  QUOTE_REJECTED: { label: '租客已拒签·待重新核价', color: 'error' },
  UNPAID: { label: '待支付', color: 'warning' },
  BILLED: { label: '已确认报价·待支付', color: 'cyan' },
  PAID: { label: '已支付', color: 'success' },
  WAIVED: { label: '已减免', color: 'default' },
};

const APPROVAL_STATUS_META: Record<string, { label: string; color: string }> = {
  RUNNING: { label: '内部复核中', color: 'processing' },
  APPROVED: { label: '内部已复核通过', color: 'success' },
  REJECTED: { label: '内部复核已驳回', color: 'error' },
};

const DEMO_WORK_ORDERS = [
  { id: '985001', label: '#985001 龙头漏水（付费报价）' },
  { id: '985002', label: '#985002 阳台推拉门（免费维保）' },
  { id: '985003', label: '#985003 空调保养（已完工）' },
];

interface WorkOrderBillingDispatchPanelProps {
  onNavigateTab?: (tab: TabKey) => void;
}

export const WorkOrderBillingDispatchPanel: React.FC<WorkOrderBillingDispatchPanelProps> = ({ onNavigateTab }) => {
  const { message } = AntApp.useApp();
  const { setBillingJump, setApPayableJump } = useLeasingFlowStore();
  const [workOrderId, setWorkOrderId] = useState('985001');
  const [chargeMode, setChargeMode] = useState<'FREE' | 'PAID'>('PAID');
  const [payerType, setPayerType] = useState<'TENANT' | 'OWNER' | 'PLATFORM'>('TENANT');
  const [materialFee, setMaterialFee] = useState('120');
  const [laborFee, setLaborFee] = useState('180');
  const [vendorSettleAmount, setVendorSettleAmount] = useState('150');
  const [reason, setReason] = useState('租客日常使用损耗（陶瓷阀芯+软管更换）');
  const [currentCharge, setCurrentCharge] = useState<WorkOrderCharge | null>(null);
  const [quoteApproval, setQuoteApproval] = useState<WorkflowInstanceView | null>(null);

  const [dispatchMode, setDispatchMode] = useState<'DIRECT' | 'POOL'>('POOL');
  const [assigneeType, setAssigneeType] = useState<'INTERNAL_STAFF' | 'VENDOR_COMPANY' | 'EXTERNAL_FREELANCER'>('EXTERNAL_FREELANCER');
  const [assigneeId, setAssigneeId] = useState('2001');

  const [pool, setPool] = useState<WorkOrderPoolItem[]>([]);
  const [loading, setLoading] = useState(false);

  const [orderLat, setOrderLat] = useState('31.2240');
  const [orderLng, setOrderLng] = useState('121.4450');
  const [maxRadius, setMaxRadius] = useState('5000');
  const [recs, setRecs] = useState<
    Array<{ technicianId: number; displayName: string; distanceMeters: number; activeOrders: number; rating: number; score: number }>
  >([]);

  const loadWorkOrderCharge = useCallback(async (targetId: string) => {
    const idNum = Number(targetId);
    if (!Number.isFinite(idNum) || idNum <= 0) return;
    const [chargeRes, wfRes] = await Promise.allSettled([
      workOrderBillingDispatchApi.getCharge(idNum),
      getWorkflowInstance('WORK_ORDER_CHARGE', idNum),
    ]);
    if (chargeRes.status === 'fulfilled' && chargeRes.value) {
      const c = chargeRes.value;
      setCurrentCharge(c);
      setChargeMode(c.chargeMode === 'FREE' ? 'FREE' : 'PAID');
      setPayerType(
        c.payerType === 'OWNER' || c.payerType === 'PLATFORM' ? c.payerType : 'TENANT',
      );
      setMaterialFee(String(c.materialFee ?? 0));
      setLaborFee(String(c.laborFee ?? 0));
      setVendorSettleAmount(String(c.vendorSettleAmount ?? 0));
      setReason(c.responsibilityReason || '');
    } else {
      setCurrentCharge(null);
    }
    if (wfRes.status === 'fulfilled' && wfRes.value) {
      setQuoteApproval(wfRes.value);
    } else {
      setQuoteApproval(null);
    }
  }, []);

  const handleRecommend = async () => {
    setLoading(true);
    try {
      const res = await workOrderBillingDispatchApi.recommendTechnicians({
        orderLat: Number(orderLat),
        orderLng: Number(orderLng),
        maxDistanceMeters: Number(maxRadius || 5000),
        limit: 5,
        candidates: [
          { technicianId: 1005, displayName: '赵师傅（静安片区）', latitude: 31.2245, longitude: 121.4455, activeOrders: 0, rating: 4.9 },
          { technicianId: 2001, displayName: '李师傅（徐汇片区）', latitude: 31.2020, longitude: 121.4380, activeOrders: 1, rating: 4.8 },
          { technicianId: 2002, displayName: '陈师傅（浦东片区）', latitude: 31.2380, longitude: 121.5050, activeOrders: 2, rating: 4.6 },
        ],
      });
      setRecs(res.items || []);
      message.success(`已按 GCJ-02 距离推荐 ${(res.items || []).length} 位师傅`);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '距离推荐失败');
    } finally {
      setLoading(false);
    }
  };

  const loadPool = useCallback(async () => {
    setLoading(true);
    try {
      const res = await workOrderBillingDispatchApi.listPool();
      setPool(res.items || []);
    } catch {
      // Pure frontend preview mode
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadPool();
    void loadWorkOrderCharge('985001');
  }, [loadPool, loadWorkOrderCharge]);

  const handleSaveCharge = async () => {
    setLoading(true);
    try {
      const res = await workOrderBillingDispatchApi.upsertCharge(Number(workOrderId), {
        version: currentCharge?.workOrderId === Number(workOrderId) ? currentCharge.version : undefined,
        chargeMode,
        payerType,
        responsibilityReason: reason,
        materialFee: Number(materialFee || 0),
        laborFee: Number(laborFee || 0),
        vendorSettleAmount: Number(vendorSettleAmount || 0),
        currency: 'CNY',
      });
      setCurrentCharge(res);
      const stMeta = PAYMENT_STATUS_META[res.paymentStatus]?.label || res.paymentStatus;
      message.success(`工单费用已保存：${res.chargeMode === 'FREE' ? '免费' : '付费'} / ${stMeta} / ¥${Number(res.totalAmount).toFixed(2)}`);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '保存工单计费失败');
    } finally {
      setLoading(false);
    }
  };

  const handleSubmitQuoteApproval = async () => {
    const idNum = Number(workOrderId);
    if (!Number.isFinite(idNum) || idNum <= 0) return;
    setLoading(true);
    try {
      const total = Number(materialFee || 0) + Number(laborFee || 0);
      const res = await startWorkflowInstance({
        processKey: 'work-order-quote-approval',
        processVersion: 1,
        businessType: 'WORK_ORDER_CHARGE',
        businessId: idNum,
        amountLevel: total >= 1000 ? 'HIGH' : 'NORMAL',
      });
      setQuoteApproval(res.instance);
      message.success(`已发起报价内部复核（实例 ${res.instance.instanceId}），请前往「审批待办中心」复核放行`);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '发起报价内部复核失败');
    } finally {
      setLoading(false);
    }
  };

  const handleDispatch = async () => {
    setLoading(true);
    try {
      await workOrderBillingDispatchApi.createDispatch(Number(workOrderId), {
        dispatchMode,
        assigneeType,
        assigneeId: dispatchMode === 'DIRECT' ? Number(assigneeId) : undefined,
        warrantyDays: 30,
      });
      message.success(dispatchMode === 'POOL' ? '已发布至抢单池（脱敏展示）' : '已定向派单');
      await loadPool();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '派单失败');
    } finally {
      setLoading(false);
    }
  };

  const handleClaim = async (item: WorkOrderPoolItem) => {
    setLoading(true);
    try {
      await workOrderBillingDispatchApi.claimPool(item.dispatchId, {
        version: item.version,
        assigneeType,
        assigneeId: Number(assigneeId || 2001),
      });
      message.success(`抢单成功（工单 #${item.workOrderId}）`);
      await loadPool();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '抢单失败（可能已被其他师傅接走）');
    } finally {
      setLoading(false);
    }
  };

  const poolColumns: ColumnsType<WorkOrderPoolItem> = [
    { title: '派单ID', dataIndex: 'dispatchId', key: 'dispatchId', width: 120 },
    { title: '工单ID', dataIndex: 'workOrderId', key: 'workOrderId', width: 100 },
    {
      title: '承接类型',
      dataIndex: 'assigneeType',
      key: 'assigneeType',
      width: 150,
      render: (v: string) => (
        <Tag color={v === 'INTERNAL_STAFF' ? 'blue' : 'purple'}>
          {ASSIGNEE_TYPE_LABEL[v] || v}
        </Tag>
      ),
    },
    { title: '质保期', dataIndex: 'warrantyDays', key: 'warrantyDays', width: 90, render: (v: number) => `${v} 天` },
    { title: '版本', dataIndex: 'version', key: 'version', width: 70 },
    {
      title: '操作',
      key: 'action',
      width: 110,
      render: (_, row) => (
        <PermissionGuard code="asset:edit">
          <Button size="small" type="link" onClick={() => void handleClaim(row)}>
            乐观锁抢单
          </Button>
        </PermissionGuard>
      ),
    },
  ];

  const chargeStatusMeta = currentCharge
    ? PAYMENT_STATUS_META[currentCharge.paymentStatus] || { label: currentCharge.paymentStatus, color: 'default' }
    : null;
  const approvalMeta = quoteApproval
    ? APPROVAL_STATUS_META[quoteApproval.status] || { label: quoteApproval.status, color: 'default' }
    : null;

  return (
    <div className="alop-panel" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <div className="alop-panel-head">
        <div>
          <h2 className="alop-page-h2" style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <HandCoins size={18} weight="duotone" />
            报修计费模式（免费 / 付费）、报价复核门禁与外部抢单池
          </h2>
          <p className="alop-panel-subtitle">
            收付彻底分离：付费报价须经「工作流内部复核」通过后才开放租客端确认（支持租客拒签重报与完工 5 星验收）；外部师傅工费统一走 AP 结算。
          </p>
        </div>
        <Button size="small" icon={<ArrowsClockwise size={14} />} loading={loading} onClick={() => void loadPool()}>
          刷新抢单池
        </Button>
      </div>

      {/* Quick Demo Work Order Chips */}
      <Space wrap size={6}>
        <span style={{ fontSize: 12, color: 'var(--alop-text-muted)' }}>快捷工单：</span>
        {DEMO_WORK_ORDERS.map((w) => (
          <Tag
            key={w.id}
            color={workOrderId === w.id ? 'teal' : 'default'}
            style={{ cursor: 'pointer' }}
            onClick={() => {
              setWorkOrderId(w.id);
              void loadWorkOrderCharge(w.id);
            }}
          >
            {w.label}
          </Tag>
        ))}
      </Space>

      <div className="alop-two-col">
        {/* Charge Determination & Internal Quote Review Gate */}
        <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: 8 }}>
            <span style={{ fontSize: 13, fontWeight: 600 }}>费用判定、报价与内部复核</span>
            <Space size={6} wrap>
              {chargeStatusMeta && <Tag color={chargeStatusMeta.color}>{chargeStatusMeta.label}</Tag>}
              {approvalMeta ? (
                <Tag color={approvalMeta.color}>{approvalMeta.label}</Tag>
              ) : (
                chargeMode === 'PAID' && <Tag color="warning">未提交内部复核</Tag>
              )}
              {currentCharge?.billId && (
                <Tag color="teal">已关联账单 #{currentCharge.billId}</Tag>
              )}
              {currentCharge?.apPayableId && (
                <Tag color="purple">已生成应付单 #{currentCharge.apPayableId}</Tag>
              )}
            </Space>
          </div>
          {currentCharge?.paymentStatus === 'QUOTE_REJECTED' && (
            <Alert
              type="warning"
              showIcon
              message="租客已拒绝此前报价，请核对下方原因并调整报价后重新保存。"
            />
          )}
          {(currentCharge?.billId || currentCharge?.apPayableId) && (
            <div
              style={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                flexWrap: 'wrap',
                gap: 8,
                padding: '8px 10px',
                borderRadius: 8,
                background: 'var(--alop-surface-subtle, rgba(15, 118, 110, 0.06))',
                border: '1px solid var(--alop-border)',
              }}
            >
              <span style={{ fontSize: 12, fontWeight: 600 }}>回写单据一键跳转：</span>
              <Space size={6} wrap>
                {currentCharge.billId && (
                  <>
                    <Button
                      size="small"
                      type="primary"
                      ghost
                      icon={<Receipt size={13} />}
                      onClick={() => {
                        setBillingJump(
                          String(currentCharge.billId),
                          String(currentCharge.totalAmount ?? 0),
                          `维修工单 #${workOrderId}`,
                        );
                        onNavigateTab?.('finance');
                      }}
                    >
                      账单 #{currentCharge.billId} · 核销台账
                    </Button>
                    <Button
                      size="small"
                      type="primary"
                      icon={<CreditCard size={13} />}
                      onClick={() => {
                        setBillingJump(
                          String(currentCharge.billId),
                          String(currentCharge.totalAmount ?? 0),
                          `维修工单 #${workOrderId}`,
                        );
                        onNavigateTab?.('payment');
                      }}
                    >
                      一键收银台收款 ¥{Number(currentCharge.totalAmount ?? 0).toFixed(2)}
                    </Button>
                  </>
                )}
                {currentCharge.apPayableId && (
                  <Button
                    size="small"
                    icon={<ArrowSquareOut size={13} />}
                    onClick={() => {
                      setApPayableJump(String(currentCharge.apPayableId), `维修工单 #${workOrderId}`);
                      onNavigateTab?.('ap');
                    }}
                  >
                    AP 应付单 #{currentCharge.apPayableId}
                  </Button>
                )}
              </Space>
            </div>
          )}
          <Space wrap>
            <Input
              size="small"
              addonBefore="工单ID"
              value={workOrderId}
              onChange={(e) => setWorkOrderId(e.target.value)}
              style={{ width: 150 }}
            />
            <Button size="small" onClick={() => void loadWorkOrderCharge(workOrderId)}>
              读取报价
            </Button>
            <Select
              size="small"
              value={chargeMode}
              onChange={setChargeMode}
              style={{ width: 178 }}
              options={[
                { value: 'FREE', label: '免费（无需付款）' },
                { value: 'PAID', label: '付费（需复核）' },
              ]}
            />
            <Select
              size="small"
              value={payerType}
              onChange={setPayerType}
              style={{ width: 110 }}
              options={[
                { value: 'TENANT', label: '租户承担' },
                { value: 'OWNER', label: '业主承担' },
                { value: 'PLATFORM', label: '平台承担' },
              ]}
            />
          </Space>
          <Space wrap>
            <Input size="small" addonBefore="材料费" value={materialFee} onChange={(e) => setMaterialFee(e.target.value)} style={{ width: 130 }} />
            <Input size="small" addonBefore="人工费" value={laborFee} onChange={(e) => setLaborFee(e.target.value)} style={{ width: 130 }} />
            <Input size="small" addonBefore="外部结算" value={vendorSettleAmount} onChange={(e) => setVendorSettleAmount(e.target.value)} style={{ width: 145 }} />
          </Space>
          <Input size="small" value={reason} onChange={(e) => setReason(e.target.value)} placeholder="判定原因（质保期/自然损耗/人为损坏）" />
          <Space wrap>
            <PermissionGuard code="asset:edit">
              <Button size="small" type="primary" loading={loading} onClick={() => void handleSaveCharge()}>
                保存费用判定
              </Button>
            </PermissionGuard>
            {chargeMode === 'PAID' && quoteApproval?.status !== 'APPROVED' && (
              <PermissionGuard code="asset:edit">
                <Button
                  size="small"
                  icon={<CheckCircle size={14} />}
                  loading={loading}
                  onClick={() => void handleSubmitQuoteApproval()}
                >
                  提交报价内部复核
                </Button>
              </PermissionGuard>
            )}
          </Space>
        </div>

        {/* External Dispatch */}
        <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          <div style={{ fontSize: 13, fontWeight: 600 }}>派单 / 发布外部抢单池</div>
          <Space wrap>
            <Select
              size="small"
              value={dispatchMode}
              onChange={setDispatchMode}
              style={{ width: 156 }}
              options={[
                { value: 'POOL', label: '抢单池（脱敏）' },
                { value: 'DIRECT', label: '定向派单' },
              ]}
            />
            <Select
              size="small"
              value={assigneeType}
              onChange={setAssigneeType}
              style={{ width: 170 }}
              options={[
                { value: 'EXTERNAL_FREELANCER', label: '外部接单师傅' },
                { value: 'VENDOR_COMPANY', label: '合作维修公司' },
                { value: 'INTERNAL_STAFF', label: '内部物业人员' },
              ]}
            />
          </Space>
          <Input
            size="small"
            addonBefore="接单人ID"
            value={assigneeId}
            onChange={(e) => setAssigneeId(e.target.value)}
            style={{ width: 200 }}
          />
          <div>
            <PermissionGuard code="asset:edit">
              <Button
                size="small"
                icon={<PaperPlaneTilt size={14} />}
                loading={loading}
                onClick={() => void handleDispatch()}
              >
                {dispatchMode === 'POOL' ? '发布至抢单池' : '执行定向派单'}
              </Button>
            </PermissionGuard>
          </div>
        </div>
      </div>

      <div>
        <div style={{ fontSize: 13, fontWeight: 600, marginBottom: 8 }}>待接单抢单池（脱敏摘要）</div>
        <Table size="small" rowKey="dispatchId" columns={poolColumns} dataSource={pool} loading={loading} pagination={{ pageSize: 5 }} />
      </div>

      <div style={{ border: '1px solid var(--alop-border)', borderRadius: 8, padding: 12 }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8, marginBottom: 8 }}>
          <Space size={6} style={{ fontSize: 13, fontWeight: 600 }}>
            <MapPin size={15} />
            <span>附近师傅距离推荐（GCJ-02）</span>
          </Space>
          <Space size={6}>
            <Input size="small" addonBefore="纬度" value={orderLat} onChange={(e) => setOrderLat(e.target.value)} style={{ width: 130 }} />
            <Input size="small" addonBefore="经度" value={orderLng} onChange={(e) => setOrderLng(e.target.value)} style={{ width: 130 }} />
            <Input size="small" addonBefore="半径m" value={maxRadius} onChange={(e) => setMaxRadius(e.target.value)} style={{ width: 120 }} />
            <PermissionGuard code="asset:edit">
              <Button size="small" type="primary" loading={loading} onClick={() => void handleRecommend()}>
                推荐附近师傅
              </Button>
            </PermissionGuard>
          </Space>
        </div>
        {recs.length > 0 && (
          <Table
            size="small"
            rowKey="technicianId"
            pagination={false}
            dataSource={recs}
            columns={[
              { title: '师傅', dataIndex: 'displayName' },
              { title: '直线距离', dataIndex: 'distanceMeters', render: (v: number) => `${v} m` },
              { title: '在办工单', dataIndex: 'activeOrders' },
              { title: '评分', dataIndex: 'rating' },
              { title: '综合分(低优先)', dataIndex: 'score' },
              {
                title: '操作',
                key: 'pick',
                render: (_, row) => (
                  <Button
                    size="small"
                    type="link"
                    onClick={() => {
                      setDispatchMode('DIRECT');
                      setAssigneeType('EXTERNAL_FREELANCER');
                      setAssigneeId(String(row.technicianId));
                      message.success(`已选中 ${row.displayName}（#${row.technicianId}）`);
                    }}
                  >
                    选中派单
                  </Button>
                ),
              },
            ]}
          />
        )}
      </div>
    </div>
  );
};
