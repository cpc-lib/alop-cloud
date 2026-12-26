import React, { useCallback, useEffect, useState } from 'react';
import { App as AntApp, Button, Input, Select, Space, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { ArrowsClockwise, HandCoins, PaperPlaneTilt } from '@phosphor-icons/react';
import { workOrderBillingDispatchApi, type WorkOrderPoolItem } from '@/api/operations';
import { PermissionGuard } from '@/permissions/PermissionProvider';

export const WorkOrderBillingDispatchPanel: React.FC = () => {
  const { message } = AntApp.useApp();
  const [workOrderId, setWorkOrderId] = useState('601');
  const [chargeMode, setChargeMode] = useState<'FREE' | 'PAID'>('PAID');
  const [payerType, setPayerType] = useState<'TENANT' | 'OWNER' | 'PLATFORM'>('TENANT');
  const [materialFee, setMaterialFee] = useState('150');
  const [laborFee, setLaborFee] = useState('120');
  const [vendorSettleAmount, setVendorSettleAmount] = useState('100');
  const [reason, setReason] = useState('人为损坏门锁，需报价确认后转账单');

  const [dispatchMode, setDispatchMode] = useState<'DIRECT' | 'POOL'>('POOL');
  const [assigneeType, setAssigneeType] = useState<'INTERNAL_STAFF' | 'VENDOR_COMPANY' | 'EXTERNAL_FREELANCER'>('EXTERNAL_FREELANCER');
  const [assigneeId, setAssigneeId] = useState('9001');

  const [pool, setPool] = useState<WorkOrderPoolItem[]>([]);
  const [loading, setLoading] = useState(false);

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
  }, [loadPool]);

  const handleSaveCharge = async () => {
    setLoading(true);
    try {
      const res = await workOrderBillingDispatchApi.upsertCharge(Number(workOrderId), {
        chargeMode,
        payerType,
        responsibilityReason: reason,
        materialFee: Number(materialFee || 0),
        laborFee: Number(laborFee || 0),
        vendorSettleAmount: Number(vendorSettleAmount || 0),
        currency: 'CNY',
      });
      message.success(`工单费用已保存：${res.chargeMode} / ${res.paymentStatus} / ¥${Number(res.totalAmount).toFixed(2)}`);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '保存工单计费失败');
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
        assigneeId: Number(assigneeId || 9001),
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
      width: 170,
      render: (v: string) => <Tag color={v === 'INTERNAL_STAFF' ? 'blue' : 'purple'}>{v}</Tag>,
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

  return (
    <div className="alop-panel" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <div className="alop-panel-head">
        <div>
          <h2 className="alop-page-h2" style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <HandCoins size={18} weight="duotone" />
            报修计费模式（免费 / 付费）与外部接单抢单池
          </h2>
          <p className="alop-panel-subtitle">
            收付彻底分离：付费工单经用户确认后走 Billing/Payment/Finance，外部师傅工费统一走 AP 结算；抢单池脱敏展示，乐观锁 CAS 防并发抢单。
          </p>
        </div>
        <Button size="small" icon={<ArrowsClockwise size={14} />} loading={loading} onClick={() => void loadPool()}>
          刷新抢单池
        </Button>
      </div>

      <div className="alop-two-col">
        {/* Charge Determination */}
        <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          <div style={{ fontSize: 13, fontWeight: 600 }}>费用判定与报价</div>
          <Space wrap>
            <Input size="small" addonBefore="工单ID" value={workOrderId} onChange={(e) => setWorkOrderId(e.target.value)} style={{ width: 150 }} />
            <Select
              size="small"
              value={chargeMode}
              onChange={setChargeMode}
              style={{ width: 130 }}
              options={[
                { value: 'FREE', label: '免费（无需付款）' },
                { value: 'PAID', label: '付费（需确认报价）' },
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
          <div>
            <PermissionGuard code="asset:edit">
              <Button size="small" type="primary" loading={loading} onClick={() => void handleSaveCharge()}>
                保存费用判定
              </Button>
            </PermissionGuard>
          </div>
        </div>

        {/* External Dispatch */}
        <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          <div style={{ fontSize: 13, fontWeight: 600 }}>派单 / 发布外部抢单池</div>
          <Space wrap>
            <Select
              size="small"
              value={dispatchMode}
              onChange={setDispatchMode}
              style={{ width: 130 }}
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
    </div>
  );
};
