import React, { useState } from 'react';
import { App as AntApp, Steps, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  Bank,
  CheckCircle,
  FileText,
  Gavel,
  HouseLine,
  Info,
  Scales,
  ShieldCheck,
  WarningCircle,
} from '@phosphor-icons/react';
import {
  accrueSaleCommission,
  applySaleCancellation,
  approveSaleCancellation,
  completeTitleTransfer,
  confirmOnlineFiling,
  confirmSaleSubscriptionDeposit,
  createEscrowAccount,
  createSalePermit,
  createSaleSubscription,
  listSaleMilestones,
  markSaleCommissionEligible,
  recordSaleMortgage,
  settleSaleArea,
  settleSaleMilestone,
  signSaleContract,
  submitOnlineFiling,
  type SaleMilestoneView,
} from '@/api/sales';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { PayloadInspector, type OperationResult } from '@/components/PayloadInspector';

export const SalesPresaleConsole: React.FC = () => {
  const { message: antMessage } = AntApp.useApp();
  const [result, setResult] = useState<OperationResult | null>(null);
  const [busy, setBusy] = useState(false);

  const [permitId, setPermitId] = useState('');
  const [escrowId, setEscrowId] = useState('');
  const [subscriptionId, setSubscriptionId] = useState('');
  const [contractId, setContractId] = useState('');
  const [filingId, setFilingId] = useState('');
  const [filingStatus, setFilingStatus] = useState('');
  const [cancelId, setCancelId] = useState('');

  const [measuredArea, setMeasuredArea] = useState('102.50');
  const [areaRule, setAreaRule] = useState<'TIERED_3PCT' | 'EXACT_LINEAR'>('TIERED_3PCT');
  const [certNo, setCertNo] = useState('CERT-2026-001');
  const [govFilingNo, setGovFilingNo] = useState('GOV-2026-001');
  const [brokerSupplierId, setBrokerSupplierId] = useState('987001');
  const [milestones, setMilestones] = useState<SaleMilestoneView[]>([]);

  const milestoneCols: ColumnsType<SaleMilestoneView> = [
    {
      title: '期次',
      dataIndex: 'milestoneSeq',
      key: 'milestoneSeq',
      width: 64,
      render: (v: number) => <span className="alop-mono">#{v}</span>,
    },
    {
      title: '款项类型',
      dataIndex: 'milestoneType',
      key: 'milestoneType',
      width: 160,
      render: (v: string) => <span className="alop-mono" style={{ whiteSpace: 'nowrap' }}>{v}</span>,
    },
    {
      title: '应收 / 已付',
      key: 'amt',
      width: 165,
      render: (_, r) => (
        <span className="alop-mono" style={{ whiteSpace: 'nowrap' }}>
          ¥{Number(r.plannedAmount).toFixed(2)} / ¥{Number(r.paidAmount).toFixed(2)}
        </span>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 96,
      render: (v: string) => (
        <Tag color={v === 'SETTLED' ? 'green' : 'blue'} style={{ marginInlineEnd: 0, whiteSpace: 'nowrap' }}>
          {v}
        </Tag>
      ),
    },
    {
      title: '操作',
      key: 'act',
      width: 90,
      render: (_, r) =>
        r.status !== 'SETTLED' ? (
          <button
            type="button"
            style={{ padding: '2px 8px', fontSize: 12, whiteSpace: 'nowrap' }}
            disabled={busy}
            onClick={() =>
              run(`结清里程碑 #${r.milestoneSeq}`, async () => {
                const rem = Math.max(0, Number(r.plannedAmount) - Number(r.paidAmount));
                const res = await settleSaleMilestone(r.id, { paidAmount: rem, version: r.version });
                if (contractId) {
                  const list = await listSaleMilestones(Number(contractId));
                  setMilestones(list.items || []);
                }
                return res;
              })
            }
          >
            结清款项
          </button>
        ) : (
          <span style={{ color: '#94a3b8', fontSize: 12 }}>已结清</span>
        ),
    },
  ];

  const run = async (label: string, fn: () => Promise<unknown>) => {
    setBusy(true);
    try {
      const data = await fn();
      antMessage.success(`${label}执行成功`);
      setResult({
        title: `${label} · 成功`,
        ok: true,
        data,
        timestamp: new Date().toLocaleTimeString('zh-CN', { hour12: false }),
      });
    } catch (err) {
      const errMsg = err instanceof Error ? err.message : String(err);
      antMessage.error(`${label}失败: ${errMsg}`);
      setResult({
        title: `${label} · 失败`,
        ok: false,
        error: errMsg,
        timestamp: new Date().toLocaleTimeString('zh-CN', { hour12: false }),
      });
    } finally {
      setBusy(false);
    }
  };

  const currentStage = cancelId
    ? 6
    : filingStatus === 'FILED'
      ? 5
      : filingId
        ? 4
        : contractId
          ? 3
          : subscriptionId
            ? 2
            : escrowId
              ? 1
              : permitId
                ? 1
                : 0;

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<HouseLine size={20} weight="duotone" />}
        title="预售与产权销售工作台"
        code="Presale & Sales"
        description="覆盖预售许可、监管专户、多资源 CAS 认购、网签备案（UNKNOWN 安全）、3% 分档面积补退差、5-Gate 过户与 SoD 双人退房复核。"
      />

      {/* Live Transaction Context Strip */}
      <div className="alop-metrics-bar">
        <div className="alop-metric-cell">
          <span className="alop-metric-label">预售证 / 监管专户</span>
          <span className="alop-metric-value alop-mono" style={{ fontSize: 19 }}>
            {permitId ? `#${permitId}` : '—'} / {escrowId ? `#${escrowId}` : '—'}
          </span>
          <span className="alop-metric-note">Permit 与银行监管账户绑定</span>
        </div>
        <div className="alop-metric-cell">
          <span className="alop-metric-label">认购单 / 购房合同</span>
          <span className="alop-metric-value alop-mono" style={{ fontSize: 19 }}>
            {subscriptionId ? `#${subscriptionId}` : '—'} / {contractId ? `#${contractId}` : '—'}
          </span>
          <span className="alop-metric-note">CAS 防重占多资源单元锁房</span>
        </div>
        <div className="alop-metric-cell">
          <span className="alop-metric-label">网签备案状态</span>
          <span className="alop-metric-value" style={{ fontSize: 19 }}>
            {filingStatus ? (
              <Tag color={filingStatus === 'FILED' ? 'green' : 'orange'}>{filingStatus}</Tag>
            ) : filingId ? (
              <Tag color="orange">UNKNOWN 待核验</Tag>
            ) : (
              '待提交'
            )}
          </span>
          <span className="alop-metric-note">备案单 {filingId ? `#${filingId}` : '未创建'}</span>
        </div>
        <div className="alop-metric-cell">
          <span className="alop-metric-label">退房撤单申请</span>
          <span className="alop-metric-value alop-mono" style={{ fontSize: 19 }}>
            {cancelId ? `#${cancelId}` : '无在途'}
          </span>
          <span className="alop-metric-note">强制执行发起人与复核人职责分离 (SoD)</span>
        </div>
      </div>

      {/* Stage Stepper */}
      <div className="alop-panel" style={{ padding: '14px 20px' }}>
        <Steps
          size="small"
          current={currentStage}
          items={[
            { title: '预售许可', description: permitId ? `#${permitId}` : '办理许可' },
            { title: '监管专户', description: escrowId ? `#${escrowId}` : '开立专户' },
            { title: '多单元认购', description: subscriptionId ? `#${subscriptionId}` : 'CAS 锁房' },
            { title: '签约合同', description: contractId ? `#${contractId}` : '锁定条款' },
            { title: '网签备案', description: filingStatus || (filingId ? 'UNKNOWN' : '住建对接') },
            { title: '面积与过户', description: '补退差 / 5-Gate' },
          ]}
        />
      </div>

      <div className="alop-two-col">
        {/* Card 1: Presale Permit, Escrow, Subscription & Contract */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">阶段 1–4：许可开户与签约闭环</h2>
              <p className="alop-panel-subtitle">按序完成预售证登记、资金监管专户、多单元认购与购房合同签署</p>
            </div>
            <Tag color="cyan">CAS 乐观锁保护</Tag>
          </div>

          <div className="alop-form-stack">
            <div className="alop-callout alop-callout-info">
              <Info size={16} aria-hidden="true" />
              <span>默认以资产 #50（核准面积 10,000 ㎡ / 100 套）为例演示联调全链路，各步返回 ID 自动衔接下一步。</span>
            </div>

            <div className="alop-btn-row">
              <button
                type="button"
                className="alop-action-primary"
                disabled={busy}
                onClick={() =>
                  run('登记预售许可证', async () => {
                    const r = await createSalePermit({
                      assetId: 50,
                      permitNo: `YS-${Date.now()}`,
                      authority: 'SH-HOUSING',
                      approvedArea: 10000,
                      approvedUnits: 100,
                      validFrom: new Date().toISOString(),
                    });
                    setPermitId(String(r.id));
                    return r;
                  })
                }
              >
                <ShieldCheck size={15} aria-hidden="true" />
                <span>1. 登记预售许可</span>
              </button>

              <button
                type="button"
                disabled={busy || !permitId}
                onClick={() =>
                  run('开立监管专户', async () => {
                    const r = await createEscrowAccount({
                      assetId: 50,
                      permitId: Number(permitId),
                      bankCode: 'ICBC',
                      bankName: 'ICBC Presale Escrow',
                      accountCiphertext: 'VAULT_REF::escrow-account-cipher',
                      accountMasked: `****${String(Date.now()).slice(-4)}`,
                      accountType: 'ESCROW_KEY',
                      capAmount: 50000000,
                    });
                    setEscrowId(String(r.id));
                    return r;
                  })
                }
              >
                <Bank size={15} aria-hidden="true" />
                <span>2. 开立监管专户</span>
              </button>

              <button
                type="button"
                disabled={busy || !permitId}
                onClick={() =>
                  run('多单元 CAS 认购锁房', async () => {
                    const r = await createSaleSubscription({
                      permitId: Number(permitId),
                      assetId: 50,
                      customerId: 300,
                      deliveryMode: 'VACANT_DELIVERY',
                      agreedTotalPrice: 2000000,
                      depositAmount: 100000,
                      depositRule: 'CONVERTIBLE',
                      expireAt: new Date(Date.now() + 24 * 3600 * 1000).toISOString(),
                      items: [
                        { resourceUnitId: 101, estimatedArea: 90, listUnitPrice: 20000, agreedAmount: 1800000 },
                        { resourceUnitId: 202, estimatedArea: 10, listUnitPrice: 20000, agreedAmount: 200000 },
                      ],
                    });
                    setSubscriptionId(String(r.id));
                    return r;
                  })
                }
              >
                <CheckCircle size={15} aria-hidden="true" />
                <span>3. 多单元认购</span>
              </button>

              <button
                type="button"
                disabled={busy || !subscriptionId}
                onClick={() =>
                  run('确认认购定金到账', () =>
                    confirmSaleSubscriptionDeposit(Number(subscriptionId), {
                      paidAmount: 100000,
                      version: 0,
                    })
                  )
                }
              >
                <CheckCircle size={15} aria-hidden="true" />
                <span>3.5 确认定金</span>
              </button>

              <button
                type="button"
                className="alop-action-info"
                disabled={busy || !subscriptionId || !escrowId}
                onClick={() =>
                  run('签署购房合同', async () => {
                    const r = await signSaleContract({
                      subscriptionId: Number(subscriptionId),
                      escrowAccountId: Number(escrowId),
                      paymentMethod: 'MORTGAGE',
                      downPaymentRatio: 0.3,
                      landCostDeduction: 800000,
                      plannedDeliveryDate: '2027-12-31',
                    });
                    setContractId(String(r.id));
                    return r;
                  })
                }
              >
                <FileText size={15} aria-hidden="true" />
                <span>4. 签署购房合同</span>
              </button>
            </div>
          </div>
        </div>

        {/* Card 2: Online Filing (UNKNOWN-Safe) */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">阶段 5：住建网签备案</h2>
              <p className="alop-panel-subtitle">超时场景自动落入 UNKNOWN 待核验，禁止重复提交</p>
            </div>
            <Tag color="orange">UNKNOWN-Safe</Tag>
          </div>

          <div className="alop-form-stack">
            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="sale-contract-id">购房合同 ID</label>
                <input
                  id="sale-contract-id"
                  value={contractId}
                  onChange={(e) => setContractId(e.target.value)}
                  placeholder="输入或由步骤 4 自动回填"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="sale-gov-filing">官方网签备案号</label>
                <input
                  id="sale-gov-filing"
                  value={govFilingNo}
                  onChange={(e) => setGovFilingNo(e.target.value)}
                  placeholder="GOV-2026-001"
                />
              </div>
            </div>

            <div className="alop-btn-row">
              <button
                type="button"
                className="alop-action-primary"
                disabled={busy || !contractId}
                onClick={() =>
                  run('提交住建网签备案 (UNKNOWN)', async () => {
                    const r = await submitOnlineFiling(Number(contractId), {
                      provider: 'GOV_ADAPTER',
                      timeoutUnknown: true,
                    });
                    setFilingId(String(r.id));
                    setFilingStatus(r.status || 'UNKNOWN');
                    return r;
                  })
                }
              >
                <span>5a. 提交网签备案</span>
              </button>
              <button
                type="button"
                disabled={busy || !filingId}
                onClick={() =>
                  run('确认网签回执 (FILED)', async () => {
                    const r = await confirmOnlineFiling(Number(filingId), {
                      version: 0,
                      status: 'FILED',
                      govFilingNo,
                    });
                    setFilingStatus(r.status || 'FILED');
                    return r;
                  })
                }
              >
                <CheckCircle size={15} aria-hidden="true" />
                <span>5b. 核验确认 FILED</span>
              </button>
            </div>
          </div>
        </div>

        {/* Card 3: Area Settlement & 5-Gate Title Transfer */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">阶段 6–7：面积补退差与 5-Gate 产权过户</h2>
              <p className="alop-panel-subtitle">依据实测面积执行 3% 分档结算，并校验契税/维修基金等五道门禁</p>
            </div>
            <Tag color="blue">5-Gate 门禁</Tag>
          </div>

          <div className="alop-form-stack">
            <div className="alop-inline-field">
              <label>面积差结算规则</label>
              <div className="alop-chip-group" role="group" aria-label="面积差规则">
                <button
                  type="button"
                  className={`alop-chip${areaRule === 'TIERED_3PCT' ? ' is-active' : ''}`}
                  onClick={() => setAreaRule('TIERED_3PCT')}
                >
                  3% 阶梯分档 (TIERED_3PCT)
                </button>
                <button
                  type="button"
                  className={`alop-chip${areaRule === 'EXACT_LINEAR' ? ' is-active' : ''}`}
                  onClick={() => setAreaRule('EXACT_LINEAR')}
                >
                  线性据实结算 (EXACT_LINEAR)
                </button>
              </div>
            </div>

            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="sale-measured-area">实测面积 (㎡)</label>
                <input
                  id="sale-measured-area"
                  value={measuredArea}
                  onChange={(e) => setMeasuredArea(e.target.value)}
                  placeholder="102.50"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="sale-cert-no">不动产权证号</label>
                <input
                  id="sale-cert-no"
                  value={certNo}
                  onChange={(e) => setCertNo(e.target.value)}
                  placeholder="CERT-2026-001"
                />
              </div>
            </div>

            <div className="alop-btn-row">
              <button
                type="button"
                className="alop-action-primary"
                disabled={busy || !contractId}
                onClick={() =>
                  run(`面积补退差结算 (${areaRule})`, async () => {
                    const r = await settleSaleArea(Number(contractId), {
                      measuredArea: Number(measuredArea),
                      rule: areaRule,
                      excessRefundMultiplier: 2.0,
                    });
                    const list = await listSaleMilestones(Number(contractId));
                    setMilestones(list.items || []);
                    return r;
                  })
                }
              >
                <Scales size={15} aria-hidden="true" />
                <span>6. 面积补退差结算</span>
              </button>
              <button
                type="button"
                disabled={busy || !contractId}
                onClick={() =>
                  run('加载付款里程碑', async () => {
                    const list = await listSaleMilestones(Number(contractId));
                    setMilestones(list.items || []);
                    return list;
                  })
                }
              >
                <span>6b. 加载里程碑</span>
              </button>
              <button
                type="button"
                disabled={busy || !contractId || !escrowId}
                onClick={() =>
                  run('登记按揭放款 (DISBURSED)', () =>
                    recordSaleMortgage(Number(contractId), {
                      bankCode: 'ICBC',
                      bankName: '工商银行个人按揭中心',
                      loanAmount: 1400000,
                      termMonths: 360,
                      escrowAccountId: Number(escrowId),
                      status: 'DISBURSED',
                    })
                  )
                }
              >
                <Bank size={15} aria-hidden="true" />
                <span>6c. 登记按揭放款</span>
              </button>
              <button
                type="button"
                disabled={busy || !contractId}
                onClick={() =>
                  run('计提并生效渠道佣金 (→ AP)', async () => {
                    const comm = await accrueSaleCommission(Number(contractId), {
                      channelType: 'AGENCY',
                      supplierId: Number(brokerSupplierId) || 987001,
                      baseAmount: 2000000,
                      rate: 0.015,
                      triggerStage: 'FILED',
                      initialStatus: 'ACCRUED',
                    });
                    const eligible = await markSaleCommissionEligible(comm.id, 0);
                    return { commission: comm, eligible };
                  })
                }
              >
                <span>6d. 渠道佣金生效</span>
              </button>
              <button
                type="button"
                className="alop-action-info"
                disabled={busy || !contractId}
                onClick={() =>
                  run('产权过户 (5-Gate)', () =>
                    completeTitleTransfer(Number(contractId), {
                      deedTaxCleared: true,
                      maintenanceFundCleared: true,
                      certNo,
                    })
                  )
                }
              >
                <Gavel size={15} aria-hidden="true" />
                <span>7. 完成产权过户</span>
              </button>
            </div>

            <div className="alop-inline-field" style={{ maxWidth: 260 }}>
              <label htmlFor="sale-broker-sup">渠道分销供应商 ID（用于步骤 6d）</label>
              <input
                id="sale-broker-sup"
                value={brokerSupplierId}
                onChange={(e) => setBrokerSupplierId(e.target.value)}
                placeholder="987001"
              />
            </div>

            {milestones.length > 0 && (
              <Table<SaleMilestoneView>
                size="small"
                rowKey="id"
                columns={milestoneCols}
                dataSource={milestones}
                pagination={false}
                scroll={{ x: 'max-content' }}
              />
            )}
          </div>
        </div>

        {/* Card 4: SoD Cancellation */}
        <div className="alop-panel">
          <div className="alop-panel-head">
            <div>
              <h2 className="alop-page-h2">阶段 8：退房撤单与 SoD 复核</h2>
              <p className="alop-panel-subtitle">遵循职责分离原则，退房申请发起人与审批人不得为同一账户</p>
            </div>
            <Tag color="red">SoD 风控</Tag>
          </div>

          <div className="alop-form-stack">
            <div className="alop-callout alop-callout-warn">
              <WarningCircle size={16} aria-hidden="true" />
              <span>退房审批通过后将按约定比例处理可退金额、违约金并释放关联房源产权状态。</span>
            </div>

            <div className="alop-inline-field">
              <label htmlFor="sale-cancel-id">退房申请单 ID</label>
              <input
                id="sale-cancel-id"
                value={cancelId}
                onChange={(e) => setCancelId(e.target.value)}
                placeholder="发起退房申请后自动生成"
              />
            </div>

            <div className="alop-btn-row">
              <button
                type="button"
                className="alop-action-danger"
                disabled={busy || !contractId}
                onClick={() =>
                  run('发起退房申请', async () => {
                    const r = await applySaleCancellation({
                      sourceType: 'CONTRACT',
                      sourceId: Number(contractId),
                      reasonCode: 'MUTUAL',
                      refundableAmount: 100000,
                      forfeitedDeposit: 0,
                      penaltyAmount: 0,
                    });
                    setCancelId(String(r.id));
                    return r;
                  })
                }
              >
                <span>8a. 发起退房申请</span>
              </button>
              <button
                type="button"
                disabled={busy || !cancelId}
                onClick={() =>
                  run('复核批准退房 (SoD)', () => approveSaleCancellation(Number(cancelId), 0))
                }
              >
                <ShieldCheck size={15} aria-hidden="true" />
                <span>8b. 复核批准 (SoD)</span>
              </button>
            </div>
          </div>
        </div>
      </div>

      <PayloadInspector result={result} />
    </section>
  );
};
