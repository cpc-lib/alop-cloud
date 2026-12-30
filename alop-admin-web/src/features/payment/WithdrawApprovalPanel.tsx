import React, { useCallback, useEffect, useState } from 'react';
import { Alert, App as AntApp, Button, Input, Modal, Popconfirm, Select, Space, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { ArrowsClockwise, Bank, MagnifyingGlass, PaperPlaneTilt, Receipt, WarningCircle } from '@phosphor-icons/react';
import { withdrawAdminApi, type WithdrawAdminItem } from '@/api/finance';
import { PermissionGuard } from '@/permissions/PermissionProvider';

const STATUS_COLOR: Record<string, string> = {
  FROZEN: 'blue',
  PENDING_REVIEW: 'gold',
  SUBMITTED: 'cyan',
  WAIT_USER_CONFIRM: 'purple',
  UNKNOWN: 'volcano',
  SUCCEEDED: 'green',
  FAILED: 'red',
};

const STATUS_LABEL: Record<string, string> = {
  FROZEN: '额度已冻结',
  PENDING_REVIEW: '待双人复核',
  SUBMITTED: '通道处理中',
  WAIT_USER_CONFIRM: '待用户确认收款',
  UNKNOWN: '查单中 · 严禁重发',
  SUCCEEDED: '已到账',
  FAILED: '已失败',
};

const SOURCE_LABEL: Record<string, string> = {
  DEPOSIT_REFUND: '退押金',
  OVERPAYMENT_REFUND: '多收款退回',
  TECHNICIAN_COMMISSION: '外部师傅佣金',
  OWNER_SETTLEMENT: '业主结算',
};

export const WithdrawApprovalPanel: React.FC = () => {
  const { message } = AntApp.useApp();
  const [statusFilter, setStatusFilter] = useState<string>('');
  const [items, setItems] = useState<WithdrawAdminItem[]>([]);
  const [loading, setLoading] = useState(false);
  const [receiptTarget, setReceiptTarget] = useState<WithdrawAdminItem | null>(null);
  const [bankReceiptNo, setBankReceiptNo] = useState('');
  const [receiptRemark, setReceiptRemark] = useState('');
  const [receiptSubmitting, setReceiptSubmitting] = useState(false);

  const loadList = useCallback(async () => {
    setLoading(true);
    try {
      const res = await withdrawAdminApi.list(statusFilter || undefined);
      setItems(res.items || []);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '加载提现审批列表失败');
      setItems([]);
    } finally {
      setLoading(false);
    }
  }, [statusFilter]);

  useEffect(() => {
    void loadList();
  }, [loadList]);

  const handleDispatch = async (row: WithdrawAdminItem) => {
    setLoading(true);
    try {
      const updated = await withdrawAdminApi.dispatch(row.id, row.version);
      message.success(`出款单 ${updated.withdrawNo} 已提交：${updated.status}`);
      await loadList();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '出款审批提交失败');
      await loadList();
    } finally {
      setLoading(false);
    }
  };

  const handleReconcileUnknown = async (row: WithdrawAdminItem) => {
    setLoading(true);
    try {
      const updated = await withdrawAdminApi.reconcileUnknown(row.id, row.version);
      message.success(`查单完成：${updated.withdrawNo} → ${updated.status}`);
      await loadList();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '查单失败');
      await loadList();
    } finally {
      setLoading(false);
    }
  };

  const openBankReceiptModal = (row: WithdrawAdminItem) => {
    setReceiptTarget(row);
    setBankReceiptNo(`BANK-RCP-${row.id}-${Date.now().toString().slice(-4)}`);
    setReceiptRemark('对公网银回单核验入账');
  };

  const handleConfirmBankReceipt = async () => {
    if (!receiptTarget) return;
    if (!bankReceiptNo.trim()) {
      message.warning('请填写银行转账回单号');
      return;
    }
    setReceiptSubmitting(true);
    try {
      const updated = await withdrawAdminApi.confirmBankReceipt(
        receiptTarget.id,
        receiptTarget.version,
        bankReceiptNo.trim(),
        receiptRemark.trim() || undefined,
      );
      message.success(`回单确认成功：${updated.withdrawNo} → ${updated.status}（已触发 AP / 业主结算异步核销）`);
      setReceiptTarget(null);
      await loadList();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '银行回单确认失败');
      await loadList();
    } finally {
      setReceiptSubmitting(false);
    }
  };

  const pendingReviewCount = items.filter((i) => i.status === 'PENDING_REVIEW').length;
  const unknownCount = items.filter((i) => i.status === 'UNKNOWN').length;
  const waitConfirmCount = items.filter((i) => i.status === 'WAIT_USER_CONFIRM').length;

  const columns: ColumnsType<WithdrawAdminItem> = [
    { title: '出款单号', dataIndex: 'withdrawNo', key: 'withdrawNo', width: 138, ellipsis: true },
    {
      title: '资金来源',
      dataIndex: 'sourceType',
      key: 'sourceType',
      width: 102,
      render: (v: string) => SOURCE_LABEL[v] || v,
    },
    { title: '渠道', dataIndex: 'channel', key: 'channel', width: 122, ellipsis: true },
    {
      title: '金额',
      dataIndex: 'amount',
      key: 'amount',
      width: 92,
      render: (v: number) => <strong className="alop-mono">¥{Number(v).toFixed(2)}</strong>,
    },
    {
      title: '收款人 / 脱敏卡号',
      key: 'payee',
      width: 152,
      ellipsis: true,
      render: (_, r) => (
        <span>
          {r.payeeName || '原路退回'} {r.payeeAccountMasked ? `· ${r.payeeAccountMasked}` : ''}
        </span>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 148,
      render: (v: string) => <Tag color={STATUS_COLOR[v] || 'default'}>{STATUS_LABEL[v] || v}</Tag>,
    },
    {
      title: '操作',
      key: 'actions',
      width: 224,
      fixed: 'right',
      render: (_, row) => (
        <PermissionGuard code="payment:refund:approve">
          {row.status === 'PENDING_REVIEW' || row.status === 'FROZEN' ? (
            <Space size={6} wrap={false}>
              <Popconfirm
                title="确认审批并发起真实出款？"
                description={`出款单 ${row.withdrawNo} · ¥${Number(row.amount).toFixed(2)}（${row.payeeAccountMasked || '原路退回'}）`}
                okText="确认出款"
                cancelText="取消"
                onConfirm={() => void handleDispatch(row)}
              >
                <Button
                  size="small"
                  type="primary"
                  icon={<PaperPlaneTilt size={13} />}
                >
                  审批出款
                </Button>
              </Popconfirm>
              <Button
                size="small"
                icon={<Receipt size={13} />}
                onClick={() => openBankReceiptModal(row)}
              >
                登记回单
              </Button>
            </Space>
          ) : row.status === 'UNKNOWN' ? (
            <Button
              size="small"
              danger
              icon={<MagnifyingGlass size={13} />}
              onClick={() => void handleReconcileUnknown(row)}
            >
              查单恢复真态
            </Button>
          ) : (
            <span className="alop-mono" style={{ color: '#64748b', fontSize: 12, whiteSpace: 'nowrap' }}>
              {row.providerBillNo || '—'}
            </span>
          )}
        </PermissionGuard>
      ),
    },
  ];

  return (
    <div className="alop-panel" style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
      <div className="alop-panel-head">
        <div>
          <h2 className="alop-page-h2" style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <Bank size={18} weight="duotone" />
            提现 / 退押金审批工作台（withdraw_order）
          </h2>
          <p className="alop-panel-subtitle">
            按原租户 TENANT_DIRECT credential_ref 隔离出款；大额（≥ ¥5,000）与超期银行卡降级须双人复核，UNKNOWN 状态严禁盲目重试。
          </p>
        </div>
        <Space>
          <Select
            size="small"
            value={statusFilter}
            onChange={setStatusFilter}
            style={{ width: 150 }}
            options={[
              { value: '', label: '全部状态' },
              { value: 'PENDING_REVIEW', label: '待复核' },
              { value: 'FROZEN', label: '已冻结' },
              { value: 'WAIT_USER_CONFIRM', label: '待用户确认' },
              { value: 'UNKNOWN', label: 'UNKNOWN 查单' },
              { value: 'SUCCEEDED', label: '已到账' },
              { value: 'FAILED', label: '已失败' },
            ]}
          />
          <Button size="small" icon={<ArrowsClockwise size={14} />} loading={loading} onClick={() => void loadList()}>
            刷新
          </Button>
        </Space>
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, minmax(0, 1fr))', gap: 12 }}>
        <div style={{ padding: 12, borderRadius: 8, background: '#fffbe6', border: '1px solid #ffe58f' }}>
          <div style={{ fontSize: 12, color: '#64748b' }}>待人工复核（PENDING_REVIEW）</div>
          <div style={{ fontSize: 20, fontWeight: 700, color: '#d48806', marginTop: 2 }}>{pendingReviewCount}</div>
        </div>
        <div style={{ padding: 12, borderRadius: 8, background: '#f9f0ff', border: '1px solid #d3adf7' }}>
          <div style={{ fontSize: 12, color: '#64748b' }}>微信待确认收款（WAIT_USER_CONFIRM）</div>
          <div style={{ fontSize: 20, fontWeight: 700, color: '#531dab', marginTop: 2 }}>{waitConfirmCount}</div>
        </div>
        <div
          style={{
            padding: 12,
            borderRadius: 8,
            background: unknownCount > 0 ? '#fff1f0' : '#f8fafc',
            border: `1px solid ${unknownCount > 0 ? '#ffa39e' : '#e2e8f0'}`,
          }}
        >
          <div style={{ fontSize: 12, color: '#64748b', display: 'flex', alignItems: 'center', gap: 4 }}>
            <WarningCircle size={13} color={unknownCount > 0 ? '#cf1322' : '#64748b'} />
            UNKNOWN 待查单（严禁重发）
          </div>
          <div style={{ fontSize: 20, fontWeight: 700, color: unknownCount > 0 ? '#cf1322' : '#0f172a', marginTop: 2 }}>
            {unknownCount}
          </div>
        </div>
      </div>

      <Table
        size="small"
        rowKey="id"
        columns={columns}
        dataSource={items}
        loading={loading}
        pagination={{ pageSize: 6 }}
        scroll={{ x: 'max-content' }}
      />

      <Modal
        title={receiptTarget ? `登记银行回单（SoD 双人复核）· ${receiptTarget.withdrawNo}` : '登记银行回单'}
        open={Boolean(receiptTarget)}
        onCancel={() => setReceiptTarget(null)}
        onOk={() => void handleConfirmBankReceipt()}
        okText="确认回单并完成出款"
        cancelText="取消"
        confirmLoading={receiptSubmitting}
        destroyOnClose
      >
        <Space direction="vertical" size={12} style={{ width: '100%' }}>
          <Alert
            type="warning"
            showIcon
            message="职责分离（SoD）强制校验"
            description="大额（≥ ¥5,000）或对公银行降级（BANK_FALLBACK）出款单须由非申请人的财务复核员登记回单；确认后将同事务写入 Outbox 自动核销 AP 应付单与业主结算批次。"
          />
          {receiptTarget && (
            <div style={{ fontSize: 13, color: '#334155' }}>
              收款方：<strong>{receiptTarget.payeeName || '—'}</strong>（{receiptTarget.payeeAccountMasked || '—'}）· 金额：
              <strong className="alop-mono"> ¥{Number(receiptTarget.amount).toFixed(2)}</strong>
            </div>
          )}
          <div>
            <div style={{ fontSize: 12, color: '#64748b', marginBottom: 4 }}>银行转账回单号 *</div>
            <Input
              value={bankReceiptNo}
              onChange={(e) => setBankReceiptNo(e.target.value)}
              placeholder="例如 BANK-RCP-20261229-001"
              maxLength={128}
            />
          </div>
          <div>
            <div style={{ fontSize: 12, color: '#64748b', marginBottom: 4 }}>复核备注</div>
            <Input
              value={receiptRemark}
              onChange={(e) => setReceiptRemark(e.target.value)}
              placeholder="填写网银凭证核验说明"
              maxLength={200}
            />
          </div>
        </Space>
      </Modal>
    </div>
  );
};
