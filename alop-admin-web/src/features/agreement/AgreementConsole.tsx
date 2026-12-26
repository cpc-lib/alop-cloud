import React, { useEffect, useState } from 'react';
import { App as AntApp, Steps, Tag } from 'antd';
import { FileText, PaperPlaneTilt, PenNib, XCircle } from '@phosphor-icons/react';
import { agreementApi, reservationApi } from '@/api/business';
import { PermissionGuard } from '@/permissions/PermissionProvider';
import { useLeasingFlowStore } from '@/stores/leasingFlowStore';

type AgreementStage = '' | 'DRAFT' | 'APPROVING' | 'SIGNED' | 'EFFECTIVE' | 'EXPIRED' | 'TERMINATED' | 'CLOSED';

export const AgreementConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const flow = useLeasingFlowStore();
  const [reservationId, setReservationId] = useState(flow.reservationId || '1001');
  const [agreementNo, setAgreementNo] = useState(flow.agreementNo || 'AG-2026-001');
  const [agreementId, setAgreementId] = useState(flow.agreementId || '');
  const [agreementStatus, setAgreementStatus] = useState<AgreementStage>(flow.agreementStatus || '');
  const [version, setVersion] = useState(0);

  useEffect(() => {
    if (flow.reservationId) setReservationId(flow.reservationId);
  }, [flow.reservationId]);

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
    } catch (err) {
      message.error(err instanceof Error ? err.message : '创建合同失败');
    }
  };

  const handleSubmitAgreement = async () => {
    if (!agreementId) return;
    try {
      const res = (await agreementApi.submitAgreement(agreementId, version)) as { version?: number };
      setVersion(typeof res?.version === 'number' ? res.version : version + 1);
      setAgreementStatus('APPROVING');
      flow.setAgreement(agreementId, agreementNo, 'APPROVING');
      message.success('合同已提交审批');
    } catch (err) {
      message.error(err instanceof Error ? err.message : '提交审批失败');
    }
  };

  const handleSignAgreement = async () => {
    if (!agreementId) return;
    try {
      const res = (await agreementApi.signAgreement(
        agreementId,
        version,
        `SIGN-${Date.now()}`
      )) as { version?: number; status?: AgreementStage };
      const nextStatus: Exclude<AgreementStage, ''> = (res?.status || 'SIGNED') as Exclude<AgreementStage, ''>;
      setVersion(typeof res?.version === 'number' ? res.version : version + 1);
      setAgreementStatus(nextStatus);
      flow.setAgreement(agreementId, agreementNo, nextStatus);
      message.success('合同签署成功，已冻结快照并锁定房源占用');
    } catch (err) {
      message.error(err instanceof Error ? err.message : '签署失败');
    }
  };

  const stageOrder: AgreementStage[] = ['DRAFT', 'APPROVING', 'SIGNED', 'EFFECTIVE', 'CLOSED'];
  const currentStep = Math.max(0, stageOrder.indexOf(agreementStatus));

  return (
    <section className="alop-custom-view">
      <div className="alop-split-grid">
        <div className="alop-panel">
          <div className="alop-toolbar">
            <h2 className="alop-page-h2">租赁合同起草与签署</h2>
            <Tag color={agreementStatus === 'SIGNED' || agreementStatus === 'EFFECTIVE' ? 'green' : 'default'}>
              {agreementStatus || '待起草'}
            </Tag>
          </div>

          <div className="alop-data-summary">
            <div className="alop-summary-cell">
              <span className="alop-summary-key">合同编号</span>
              <span className="alop-summary-val alop-mono">{agreementNo}</span>
            </div>
            <div className="alop-summary-cell">
              <span className="alop-summary-key">租期总额 / 押金</span>
              <span className="alop-summary-val alop-mono">¥120,000 / ¥20,000</span>
            </div>
            <div className="alop-summary-cell">
              <span className="alop-summary-key">租期起止</span>
              <span className="alop-summary-val alop-mono">2026-12-20 至 2027-12-20</span>
            </div>
            <div className="alop-summary-cell">
              <span className="alop-summary-key">关联预订与版本</span>
              <span className="alop-summary-val alop-mono">#{reservationId} · v{version}</span>
            </div>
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
                <button type="button" className="alop-action-primary" onClick={handleCreateAgreement}>
                  <FileText size={15} />
                  <span>创建合同草稿</span>
                </button>
              </PermissionGuard>
              <PermissionGuard code="agreement:create">
                <button type="button" onClick={handleSubmitAgreement} disabled={!agreementId}>
                  <PaperPlaneTilt size={15} />
                  <span>提交审批</span>
                </button>
              </PermissionGuard>
              <PermissionGuard code="agreement:sign">
                <button type="button" onClick={handleSignAgreement} disabled={!agreementId}>
                  <PenNib size={15} />
                  <span>电子签署</span>
                </button>
              </PermissionGuard>
              <PermissionGuard code="reservation:confirm">
                <button type="button" className="alop-action-danger" onClick={handleCancelReservation}>
                  <XCircle size={15} />
                  <span>取消预订</span>
                </button>
              </PermissionGuard>
            </div>
          </div>
        </div>

        <div className="alop-panel">
          <div className="alop-toolbar" style={{ marginBottom: 14 }}>
            <h2 className="alop-page-h2">履约状态机</h2>
          </div>
          <Steps
            direction="vertical"
            size="small"
            current={agreementStatus ? currentStep : 0}
            items={[
              { title: '合同起草 (DRAFT)', description: '关联预订与多资源条款，支持补充协议草稿' },
              { title: '流程审批 (APPROVING)', description: '审批流与信用风控校验' },
              { title: '电子签署 (SIGNED)', description: 'Sign Saga 冻结不可变快照并确认占档' },
              { title: '生效履约 (EFFECTIVE)', description: '到起租日生效，触发交房、水电抄表与账单计划' },
              { title: '到期结清 (CLOSED)', description: '退租交割、押金结算、核销与发票全部闭环后关闭' },
            ]}
          />
        </div>
      </div>
    </section>
  );
};
