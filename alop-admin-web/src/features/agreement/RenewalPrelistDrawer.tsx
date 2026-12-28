import React, { useCallback, useEffect, useState } from 'react';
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
  Table,
  Tag,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  FilePlus,
  Gavel,
  Megaphone,
  Prohibit,
  Trophy,
  WarningCircle,
} from '@phosphor-icons/react';
import {
  renewalAdminApi,
  type AgreementListItem,
  type AwardedDraftResult,
  type BiddingEntrySummary,
  type RenewalOverview,
} from '@/api/business';
import { PermissionGuard } from '@/permissions/PermissionProvider';

const RENEWAL_STATUS_META: Record<string, { label: string; color: string }> = {
  OPEN: { label: '待表态', color: 'default' },
  RENEW_REQUESTED: { label: '已确认续租', color: 'green' },
  DECLINED: { label: '暂不续租（可预挂网）', color: 'orange' },
};

const PRELIST_STATUS_META: Record<string, { label: string; color: string }> = {
  PRE_LISTED: { label: '预挂网竞租中', color: 'processing' },
  AWARDED: { label: '已定标', color: 'green' },
  CANCELLED: { label: '已撤回', color: 'default' },
};

const BID_STATUS_META: Record<string, { label: string; color: string }> = {
  OPEN: { label: '竞价中', color: 'blue' },
  AWARDED: { label: '已中标', color: 'green' },
  OUTBID: { label: '未中标', color: 'default' },
  WITHDRAWN: { label: '已撤回', color: 'default' },
};

const BLOCK_REASON_LABEL: Record<string, string> = {
  BEFORE_90_DAYS_WINDOW: '未进入到期前 90 天窗口，系统严禁提前挂网',
  ALREADY_EXPIRED: '合同已到期，请直接发布常规招商挂网',
  RENEWAL_NOT_DECLINED: '须先由原租户确认「暂不续租」后方可提前预挂网',
  ALREADY_PRELISTED: '当前合同已发布预挂网记录',
};

function fmtMoney(v?: number | null): string {
  return `¥${Number(v ?? 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
}

interface RenewalPrelistDrawerProps {
  open: boolean;
  agreement: AgreementListItem | null;
  onClose: () => void;
  onDraftCreated?: () => void;
}

export const RenewalPrelistDrawer: React.FC<RenewalPrelistDrawerProps> = ({
  open,
  agreement,
  onClose,
  onDraftCreated,
}) => {
  const { message } = AntApp.useApp();
  const [overview, setOverview] = useState<RenewalOverview | null>(null);
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [createdDraft, setCreatedDraft] = useState<AwardedDraftResult | null>(null);

  const [decisionReason, setDecisionReason] = useState('原租户暂不按原价续租，允许提前预挂网并保留竞租资格');
  const [askingRent, setAskingRent] = useState<number | null>(10500);
  const [prelistRemark, setPrelistRemark] = useState('到期前90天内公开预挂网，原租户与新租户同台竞租');

  // Bid form
  const [bidderType, setBidderType] = useState<'INCUMBENT' | 'PROSPECT'>('PROSPECT');
  const [bidderCustomerId, setBidderCustomerId] = useState<number | null>(808);
  const [bidderName, setBidderName] = useState('新意向科技企业');
  const [bidRent, setBidRent] = useState<number | null>(10800);
  const [bidTerm, setBidTerm] = useState<number | null>(12);
  const [bidRemark, setBidRemark] = useState('');

  const loadOverview = useCallback(async (agId: number) => {
    setLoading(true);
    try {
      const data = await renewalAdminApi.getOverview(agId);
      setOverview(data);
    } catch (err) {
      setOverview(null);
      message.error(err instanceof Error ? err.message : '加载续租与预挂网信息失败');
    } finally {
      setLoading(false);
    }
  }, [message]);

  useEffect(() => {
    if (open && agreement) {
      setCreatedDraft(null);
      void loadOverview(agreement.id);
    }
  }, [agreement, loadOverview, open]);

  const handleOpenWindow = async () => {
    if (!agreement) return;
    setBusy(true);
    try {
      await renewalAdminApi.openWindow(agreement.id, 'MATCH_OFFER', 90);
      message.success('已开启 90 天续租优先权确认窗口');
      await loadOverview(agreement.id);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '开启窗口失败');
    } finally {
      setBusy(false);
    }
  };

  const handleDecision = async (decision: 'RENEW_REQUESTED' | 'DECLINED') => {
    if (!agreement) return;
    setBusy(true);
    try {
      await renewalAdminApi.recordDecision(agreement.id, decision, decisionReason.trim() || undefined);
      message.success(
        decision === 'DECLINED'
          ? '已登记「暂不续租」；若在到期前90天内可提前预挂网，且原租户仍保留竞租资格'
          : '已登记原租户「确认续租」意向',
      );
      await loadOverview(agreement.id);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '登记意向失败');
    } finally {
      setBusy(false);
    }
  };

  const handlePublishPrelist = async () => {
    if (!agreement || !askingRent || askingRent <= 0) {
      message.warning('请填写有效的挂牌月租');
      return;
    }
    setBusy(true);
    try {
      const res = await renewalAdminApi.publishPrelisting(agreement.id, askingRent, prelistRemark.trim() || undefined);
      message.success(`预挂网 ${res.listingNo} 已发布（Outbox 事件已入队，原租户保留竞租权）`);
      await loadOverview(agreement.id);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '发布预挂网失败');
    } finally {
      setBusy(false);
    }
  };

  const handleSubmitBid = async () => {
    if (!agreement || !bidRent || bidRent <= 0) {
      message.warning('请填写有效的竞租报价');
      return;
    }
    setBusy(true);
    try {
      await renewalAdminApi.submitBid(agreement.id, {
        bidderType,
        bidderCustomerId: bidderType === 'PROSPECT' ? (bidderCustomerId ?? undefined) : undefined,
        bidderName: bidderType === 'PROSPECT' ? bidderName.trim() : `原租户 #${overview?.customerId ?? ''}`,
        bidMonthlyRent: bidRent,
        proposedTermMonths: bidTerm ?? 12,
        remark: bidRemark.trim() || undefined,
      });
      setBidRemark('');
      message.success(bidderType === 'INCUMBENT' ? '原租户回标报价已录入' : '新意向租户报价已录入');
      await loadOverview(agreement.id);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '录入报价失败');
    } finally {
      setBusy(false);
    }
  };

  const handleAwardBid = async (bid: BiddingEntrySummary) => {
    if (!agreement || !overview?.prelisting) return;
    setBusy(true);
    try {
      await renewalAdminApi.awardBid(agreement.id, bid.id, overview.prelisting.version);
      message.success(`已定标给「${bid.bidderName}」（${fmtMoney(bid.bidMonthlyRent)}/月），已触发清除「即将可租」角标`);
      await loadOverview(agreement.id);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '定标失败');
    } finally {
      setBusy(false);
    }
  };

  const handleCancelPrelisting = async () => {
    if (!agreement || !overview?.prelisting) return;
    setBusy(true);
    try {
      await renewalAdminApi.cancelPrelisting(
        agreement.id,
        overview.prelisting.version,
        '运营撤回预挂网并通知清除「即将可租」角标',
      );
      message.success('预挂网已撤回，已发送 Outbox 事件清除 ES 与用户端「即将可租」角标');
      await loadOverview(agreement.id);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '撤回预挂网失败');
    } finally {
      setBusy(false);
    }
  };

  const handleCreateDraft = async () => {
    if (!agreement) return;
    setBusy(true);
    try {
      const draft = await renewalAdminApi.createDraftFromAwarded(agreement.id);
      setCreatedDraft(draft);
      message.success(
        draft.idempotentReplay
          ? `合同草稿 ${draft.agreementNo} 已存在（幂等返回）`
          : `已生成新合同草稿 ${draft.agreementNo}（${draft.agreementType === 'RENEWAL' ? '续租' : '新签'}）`,
      );
      onDraftCreated?.();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '生成新合同草稿失败');
    } finally {
      setBusy(false);
    }
  };

  const bidColumns: ColumnsType<BiddingEntrySummary> = [
    {
      title: '竞租方',
      key: 'bidder',
      render: (_, r) => (
        <div>
          <Space size={6}>
            <strong>{r.bidderName}</strong>
            <Tag color={r.bidderType === 'INCUMBENT' ? 'teal' : 'geekblue'} style={{ marginInlineEnd: 0 }}>
              {r.bidderType === 'INCUMBENT' ? '原租户（保留资格）' : '新意向租户'}
            </Tag>
          </Space>
          <div style={{ fontSize: 11, color: 'var(--alop-ink-muted)' }}>客户 #{r.bidderCustomerId} · {r.proposedTermMonths}个月</div>
        </div>
      ),
    },
    {
      title: '月租报价',
      dataIndex: 'bidMonthlyRent',
      key: 'bidMonthlyRent',
      width: 118,
      render: (v: number) => <strong className="alop-mono">{fmtMoney(v)}</strong>,
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 84,
      render: (v: string) => {
        const meta = BID_STATUS_META[v] ?? { label: v, color: 'default' };
        return <Tag color={meta.color} style={{ marginInlineEnd: 0 }}>{meta.label}</Tag>;
      },
    },
    {
      title: '操作',
      key: 'act',
      width: 84,
      render: (_, r) =>
        overview?.prelisting?.status === 'PRE_LISTED' && r.status === 'OPEN' ? (
          <PermissionGuard code="agreement:approve">
            <Popconfirm
              title="确认定标给该竞租方？"
              description={`${r.bidderName}（${fmtMoney(r.bidMonthlyRent)}/月），其余出价将自动标为未中标。`}
              okText="确认定标"
              cancelText="取消"
              onConfirm={() => void handleAwardBid(r)}
            >
              <Button size="small" type="primary" icon={<Trophy size={12} />}>
                定标
              </Button>
            </Popconfirm>
          </PermissionGuard>
        ) : null,
    },
  ];

  return (
    <Drawer
      title={`续租意向、90天预挂网与原租户竞租 · ${agreement?.agreementNo ?? ''}`}
      open={open}
      onClose={onClose}
      width={700}
      extra={
        agreement && (
          <Button size="small" icon={<ArrowClockwise size={13} />} loading={loading} onClick={() => void loadOverview(agreement.id)}>
            刷新
          </Button>
        )
      }
    >
      {loading && !overview ? (
        <div style={{ padding: 32, textAlign: 'center', color: 'var(--alop-ink-muted)' }}>加载续租窗口与竞租数据中…</div>
      ) : overview ? (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="alop-callout alop-callout-info" style={{ gap: 8, fontSize: 12.5 }}>
            <WarningCircle size={18} />
            <span>
              规则红线：仅当合同处于<strong>到期前 90 天内</strong>且原租户登记<strong>「暂不续租」</strong>时允许提前预挂网（新租可起租日为原到期日次日）；
              <strong>预挂网后仍保留原租户（INCUMBENT）竞租资格</strong>，可与新意向租户同台竞价。
            </span>
          </div>

          <Descriptions size="small" bordered column={2}>
            <Descriptions.Item label="原合同到期日">
              <span className="alop-mono">{overview.endTime ? overview.endTime.slice(0, 10) : '-'}</span>
            </Descriptions.Item>
            <Descriptions.Item label="距到期天数">
              <Tag color={overview.inPrelistWindow ? 'green' : overview.daysUntilExpiry > 90 ? 'default' : 'red'}>
                {overview.daysUntilExpiry >= 0 ? `剩余 ${overview.daysUntilExpiry} 天` : `已逾期 ${Math.abs(overview.daysUntilExpiry)} 天`}
              </Tag>
            </Descriptions.Item>
            <Descriptions.Item label="最早可预挂网日">
              <span className="alop-mono">{overview.earliestPrelistDate}</span>
            </Descriptions.Item>
            <Descriptions.Item label="新租可起租日">
              <span className="alop-mono">{overview.availableFromDate}</span>
            </Descriptions.Item>
            <Descriptions.Item label="续租意向状态">
              {overview.renewalPriority ? (
                <Tag color={RENEWAL_STATUS_META[overview.renewalPriority.status]?.color ?? 'default'}>
                  {RENEWAL_STATUS_META[overview.renewalPriority.status]?.label ?? overview.renewalPriority.status}
                </Tag>
              ) : (
                <Tag>尚未开启</Tag>
              )}
            </Descriptions.Item>
            <Descriptions.Item label="原租户竞租资格">
              <Tag color={overview.incumbentCanBid ? 'green' : 'red'}>
                {overview.incumbentCanBid ? '保留资格（允许参与竞租）' : '已禁用'}
              </Tag>
            </Descriptions.Item>
          </Descriptions>

          {/* Step 1: Renewal decision */}
          {!overview.prelisting && (
            <PermissionGuard code="agreement:approve">
              <div className="alop-panel" style={{ padding: 14, display: 'flex', flexDirection: 'column', gap: 10 }}>
                <strong>1. 续租意向登记</strong>
                <Input
                  size="small"
                  value={decisionReason}
                  onChange={(e) => setDecisionReason(e.target.value)}
                  placeholder="填写意向说明（写入不可变 audit_log）"
                />
                <Space wrap>
                  {!overview.renewalPriority && (
                    <Button size="small" loading={busy} onClick={() => void handleOpenWindow()}>
                      开启90天续租窗口
                    </Button>
                  )}
                  <Button
                    size="small"
                    type="primary"
                    ghost
                    loading={busy}
                    onClick={() => void handleDecision('RENEW_REQUESTED')}
                  >
                    登记「确认续租」
                  </Button>
                  <Button
                    size="small"
                    danger
                    loading={busy}
                    onClick={() => void handleDecision('DECLINED')}
                  >
                    登记「暂不续租（允许预挂网）」
                  </Button>
                </Space>
              </div>
            </PermissionGuard>
          )}

          {/* Step 2: 90-day pre-listing publish */}
          {!overview.prelisting ? (
            <PermissionGuard code="agreement:approve">
              <div className="alop-panel" style={{ padding: 14, display: 'flex', flexDirection: 'column', gap: 10 }}>
                <Space size={6}>
                  <Megaphone size={16} />
                  <strong>2. 到期前 90 天提前预挂网</strong>
                </Space>
                {overview.prelistBlockReason && (
                  <div style={{ fontSize: 12, color: '#b45309' }}>
                    当前不可挂网：{BLOCK_REASON_LABEL[overview.prelistBlockReason] ?? overview.prelistBlockReason}
                  </div>
                )}
                <div style={{ display: 'grid', gridTemplateColumns: '180px 1fr', gap: 8 }}>
                  <InputNumber
                    size="small"
                    min={1}
                    precision={2}
                    value={askingRent}
                    onChange={(v) => setAskingRent(v ?? null)}
                    addonBefore="挂牌¥"
                    style={{ width: '100%' }}
                  />
                  <Input
                    size="small"
                    value={prelistRemark}
                    onChange={(e) => setPrelistRemark(e.target.value)}
                    placeholder="挂网说明"
                  />
                </div>
                <Popconfirm
                  title="确认发布提前预挂网？"
                  description="发布后将写入 agreement.prelisting.published.v1 Outbox 事件，同时永久保留原租户竞租资格。"
                  okText="确认发布"
                  cancelText="取消"
                  disabled={!overview.canPrelist}
                  onConfirm={() => void handlePublishPrelist()}
                >
                  <Button type="primary" icon={<Megaphone size={14} />} loading={busy} disabled={!overview.canPrelist}>
                    发布提前预挂网（保留原租户竞租权）
                  </Button>
                </Popconfirm>
              </div>
            </PermissionGuard>
          ) : (
            <>
              <Divider style={{ margin: '2px 0' }} />
              <div className="alop-panel" style={{ padding: 14, display: 'flex', flexDirection: 'column', gap: 10 }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <Space size={6}>
                    <Gavel size={16} />
                    <strong>预挂网竞租看板 · {overview.prelisting.listingNo}</strong>
                  </Space>
                  <Space size={6}>
                    <span className="alop-mono" style={{ fontSize: 12 }}>
                      挂牌 {fmtMoney(overview.prelisting.askingMonthlyRent)}/月 · v{overview.prelisting.version}
                    </span>
                    <Tag color={PRELIST_STATUS_META[overview.prelisting.status]?.color ?? 'default'} style={{ marginInlineEnd: 0 }}>
                      {PRELIST_STATUS_META[overview.prelisting.status]?.label ?? overview.prelisting.status}
                    </Tag>
                    {overview.prelisting.status === 'PRE_LISTED' && (
                      <PermissionGuard code="agreement:approve">
                        <Popconfirm
                          title="确认撤回预挂网？"
                          description="撤回后将自动撤回未定标出价，并发送 agreement.prelisting.closed.v1 清除 ES 与用户端「即将可租」角标。"
                          okText="确认撤回"
                          cancelText="取消"
                          onConfirm={() => void handleCancelPrelisting()}
                        >
                          <Button size="small" danger icon={<Prohibit size={12} />} loading={busy}>
                            撤回预挂网
                          </Button>
                        </Popconfirm>
                      </PermissionGuard>
                    )}
                  </Space>
                </div>

                {overview.prelisting.status === 'AWARDED' && (
                  <PermissionGuard code="agreement:create">
                    <div
                      style={{
                        padding: '10px 12px',
                        borderRadius: 8,
                        background: '#f0fdfa',
                        border: '1px solid #99f6e4',
                        display: 'flex',
                        flexDirection: 'column',
                        gap: 8,
                      }}
                    >
                      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8 }}>
                        <span style={{ fontSize: 12.5, color: '#0f766e' }}>
                          已定标（中标出价 ID #{overview.prelisting.winningBidId}），已触发异步清除 ES 与用户端「即将可租」角标。
                        </span>
                        <Button
                          size="small"
                          type="primary"
                          icon={<FilePlus size={13} />}
                          loading={busy}
                          onClick={() => void handleCreateDraft()}
                        >
                          一键生成新合同草稿
                        </Button>
                      </div>
                      {createdDraft && (
                        <div style={{ fontSize: 12, color: '#115e59' }}>
                          合同草稿：<strong className="alop-mono">{createdDraft.agreementNo}</strong>
                          {' · '}{createdDraft.agreementType === 'RENEWAL' ? '续租合同' : '新签租赁合同'}
                          {' · '}客户 #{createdDraft.customerId}
                          {' · '}{createdDraft.startTime.slice(0, 10)} 至 {createdDraft.endTime.slice(0, 10)}
                          {' · '}总额 <strong className="alop-mono">{fmtMoney(createdDraft.totalAmount)}</strong>
                          {' / '}押金 <strong className="alop-mono">{fmtMoney(createdDraft.depositAmount)}</strong>
                          {createdDraft.idempotentReplay ? '（已存在·幂等）' : ''}
                        </div>
                      )}
                    </div>
                  </PermissionGuard>
                )}

                <Table<BiddingEntrySummary>
                  size="small"
                  rowKey="id"
                  columns={bidColumns}
                  dataSource={overview.bids}
                  pagination={false}
                  locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无竞租报价，支持原租户与新租户同台竞价" /> }}
                />

                {overview.prelisting.status === 'PRE_LISTED' && (
                  <PermissionGuard code="agreement:create">
                    <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6, alignItems: 'center', paddingTop: 4 }}>
                      <Select
                        size="small"
                        value={bidderType}
                        onChange={(v) => setBidderType(v)}
                        style={{ width: 132 }}
                        options={[
                          { value: 'PROSPECT', label: '新意向租户报价' },
                          { value: 'INCUMBENT', label: '原租户回标竞租' },
                        ]}
                      />
                      {bidderType === 'PROSPECT' && (
                        <>
                          <InputNumber
                            size="small"
                            min={1}
                            value={bidderCustomerId}
                            onChange={(v) => setBidderCustomerId(v ?? null)}
                            placeholder="客户ID"
                            style={{ width: 84 }}
                          />
                          <Input
                            size="small"
                            value={bidderName}
                            onChange={(e) => setBidderName(e.target.value)}
                            placeholder="租户名称"
                            style={{ width: 120 }}
                          />
                        </>
                      )}
                      <InputNumber
                        size="small"
                        min={1}
                        precision={2}
                        value={bidRent}
                        onChange={(v) => setBidRent(v ?? null)}
                        placeholder="月租¥"
                        style={{ width: 108 }}
                      />
                      <InputNumber
                        size="small"
                        min={1}
                        max={120}
                        value={bidTerm}
                        onChange={(v) => setBidTerm(v ?? null)}
                        placeholder="租期(月)"
                        style={{ width: 78 }}
                      />
                      <Input
                        size="small"
                        value={bidRemark}
                        onChange={(e) => setBidRemark(e.target.value)}
                        placeholder="备注"
                        style={{ width: 110 }}
                      />
                      <Button size="small" type="primary" loading={busy} onClick={() => void handleSubmitBid()}>
                        提交报价
                      </Button>
                    </div>
                  </PermissionGuard>
                )}
              </div>
            </>
          )}
        </div>
      ) : null}
    </Drawer>
  );
};
