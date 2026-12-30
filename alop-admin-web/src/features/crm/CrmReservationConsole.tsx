import React, { useCallback, useEffect, useState } from 'react';
import { App as AntApp, Empty, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  ArrowRight,
  CalendarCheck,
  CheckCircle,
  UserPlus,
} from '@phosphor-icons/react';
import {
  crmApi,
  reservationApi,
  type CrmOpportunityItem,
  type ScopedCustomerItem,
  type ScopedListResult,
} from '@/api/business';
import { DataScopeStrip } from '@/components/DataScopeStrip';
import { PermissionGuard } from '@/permissions/PermissionProvider';
import { useLeasingFlowStore } from '@/stores/leasingFlowStore';

interface ReservationRow {
  reservationId?: number | string;
  id?: number | string;
  reservationNo: string;
  customerId: number | string;
  status: 'HELD' | 'CONFIRMED' | 'CONVERTED' | 'CANCELLED' | string;
  version?: number;
  holdExpireAt?: string;
}

interface CrmReservationConsoleProps {
  onNavigateAgreement?: () => void;
}

const RESV_STATUS_META: Record<string, { label: string; color: string }> = {
  HELD: { label: '档期锁定', color: 'blue' },
  CONFIRMED: { label: '已确认', color: 'green' },
  CONVERTED: { label: '已转合同', color: 'cyan' },
  CANCELLED: { label: '已取消', color: 'red' },
  EXPIRED: { label: '已过期', color: 'default' },
};

export const CrmReservationConsole: React.FC<CrmReservationConsoleProps> = ({
  onNavigateAgreement,
}) => {
  const { message } = AntApp.useApp();
  const flow = useLeasingFlowStore();
  const [customerName, setCustomerName] = useState(flow.customerName || '海港设计事务所');
  const [customerId, setCustomerId] = useState(flow.customerId || '501');
  const [resourceUnitId, setResourceUnitId] = useState(flow.resourceUnitId || '101');
  const [reservationId, setReservationId] = useState(flow.reservationId || '1');
  const [leadNo, setLeadNo] = useState(flow.leadNo || '');
  const [leadId, setLeadId] = useState('');
  const [opportunityId, setOpportunityId] = useState('');
  const [opportunityVersion, setOpportunityVersion] = useState(0);
  const [opportunityStage, setOpportunityStage] = useState('');
  const [quotationId, setQuotationId] = useState('');
  const [quotationVersionId, setQuotationVersionId] = useState('1');
  const [opportunities, setOpportunities] = useState<CrmOpportunityItem[]>([]);
  const [rows, setRows] = useState<ReservationRow[]>([]);
  const [loading, setLoading] = useState(false);
  const [scopedCustomerInfo, setScopedCustomerInfo] = useState<ScopedListResult<ScopedCustomerItem> | null>(null);

  useEffect(() => {
    if (flow.resourceUnitId) setResourceUnitId(flow.resourceUnitId);
  }, [flow.resourceUnitId]);

  const fetchReservations = useCallback(async () => {
    setLoading(true);
    try {
      const data = await reservationApi.listReservations();
      const rawItems = Array.isArray(data)
        ? data
        : Array.isArray((data as { items?: unknown[] })?.items)
          ? (data as { items: unknown[] }).items
          : [];
      const list = rawItems as ReservationRow[];
      setRows(list);
      const latest = list[0];
      const latestId = latest?.reservationId ?? latest?.id;
      if (latestId && latest?.status) {
        setReservationId(String(latestId));
        if (
          latest.status === 'HELD' ||
          latest.status === 'CONFIRMED' ||
          latest.status === 'CONVERTED' ||
          latest.status === 'CANCELLED'
        ) {
          flow.setReservation(
            String(latestId),
            latest.reservationNo || `RES-${latestId}`,
            latest.status
          );
        }
      }
    } catch (err) {
      message.error(err instanceof Error ? err.message : '加载预订列表失败');
    } finally {
      setLoading(false);
    }
  }, [flow]);

  const fetchOpportunities = useCallback(async () => {
    try {
      const list = await crmApi.listOpportunities(undefined, undefined, 20);
      setOpportunities(Array.isArray(list) ? list : []);
    } catch {
      setOpportunities([]);
    }
  }, []);

  useEffect(() => {
    fetchReservations();
    fetchOpportunities();
    crmApi
      .listScopedCustomers(50)
      .then((res) => setScopedCustomerInfo(res))
      .catch(() => setScopedCustomerInfo(null));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const runAction = async <T,>(fn: () => Promise<T>, successMsg: string, onSuccess?: (data: T) => void) => {
    try {
      const data = await fn();
      onSuccess?.(data);
      message.success(successMsg);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '操作失败');
    }
  };

  const columns: ColumnsType<ReservationRow> = [
    {
      title: '预订编号',
      dataIndex: 'reservationNo',
      key: 'reservationNo',
      render: (val: string, row) => {
        const rid = row.reservationId ?? row.id;
        return (
          <div>
            <div className="alop-mono" style={{ fontWeight: 600 }}>{val}</div>
            <div className="alop-mono" style={{ fontSize: 11, color: 'var(--alop-ink-muted)' }}>
              ID #{rid}
            </div>
          </div>
        );
      },
    },
    {
      title: '客户',
      dataIndex: 'customerId',
      key: 'customerId',
      width: 96,
      render: (val) => <span className="alop-mono">#{val}</span>,
    },
    {
      title: '档期状态',
      dataIndex: 'status',
      key: 'status',
      width: 108,
      render: (val: string) => {
        const meta = RESV_STATUS_META[val] || { label: val, color: 'default' };
        return <Tag color={meta.color}>{meta.label}</Tag>;
      },
    },
    {
      title: '版本',
      dataIndex: 'version',
      key: 'version',
      width: 68,
      render: (v) => <span className="alop-mono">v{v ?? 0}</span>,
    },
    {
      title: '操作',
      key: 'action',
      width: 106,
      align: 'right',
      render: (_, row) => {
        const rid = String(row.reservationId ?? row.id ?? '');
        return (
          <button
            type="button"
            className="alop-action-primary"
            style={{ height: 28, padding: '0 10px', fontSize: 12 }}
            onClick={() => {
              setReservationId(rid);
              flow.setReservation(
                rid,
                row.reservationNo,
                (row.status as 'HELD' | 'CONFIRMED' | 'CONVERTED' | 'CANCELLED') || 'HELD'
              );
              onNavigateAgreement?.();
            }}
          >
            <span>去签约</span>
            <ArrowRight size={12} />
          </button>
        );
      },
    },
  ];

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <DataScopeStrip label="当前客户数据权限域" data={scopedCustomerInfo} unit="位" />
      <div className="alop-split-grid">
        <div className="alop-panel">
          <div className="alop-toolbar">
            <div>
              <h2 className="alop-page-h2">排期预订台账</h2>
            </div>
            <PermissionGuard code="asset:view">
              <button type="button" onClick={fetchReservations}>
                <ArrowClockwise size={14} />
                <span>刷新预订</span>
              </button>
            </PermissionGuard>
          </div>

          <Table<ReservationRow>
            size="middle"
            rowKey={(r) => String(r.reservationId ?? r.id ?? r.reservationNo)}
            columns={columns}
            dataSource={rows}
            loading={loading}
            pagination={{ pageSize: 7, hideOnSinglePage: true }}
            locale={{
              emptyText: (
                <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无排期预订记录" />
              ),
            }}
          />
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="alop-panel">
            <div className="alop-toolbar" style={{ marginBottom: 12 }}>
              <h2 className="alop-page-h2">线索与客户建档</h2>
              {leadNo && <Tag color="green">{leadNo}</Tag>}
            </div>

            <div className="alop-form-stack">
              <div className="alop-form-row-2">
                <div className="alop-inline-field">
                  <label htmlFor="crm-cust-name">客户名称</label>
                  <input
                    id="crm-cust-name"
                    value={customerName}
                    onChange={(e) => setCustomerName(e.target.value)}
                  />
                </div>
                <div className="alop-inline-field">
                  <label htmlFor="crm-cust-id">客户 ID</label>
                  <input
                    id="crm-cust-id"
                    value={customerId}
                    onChange={(e) => setCustomerId(e.target.value)}
                  />
                </div>
              </div>

              <div className="alop-btn-row">
                <PermissionGuard code="crm:lead:manage">
                  <button
                    type="button"
                    className="alop-action-primary"
                    onClick={() => {
                      const nextLeadNo = `LEAD-${Date.now()}`;
                      runAction(
                        () =>
                          crmApi.createLead({
                            leadNo: nextLeadNo,
                            source: 'WEB_PORTAL',
                            name: customerName,
                            ownerUserId: 1001,
                          }),
                        `线索 ${nextLeadNo} 已创建`,
                        (data) => {
                          setLeadNo(nextLeadNo);
                          if (data?.leadId) setLeadId(String(data.leadId));
                          flow.setLead(nextLeadNo);
                        }
                      );
                    }}
                  >
                    <UserPlus size={15} />
                    <span>1. 新建线索</span>
                  </button>
                  <button
                    type="button"
                    disabled={!leadId}
                    onClick={() =>
                      runAction(
                        () =>
                          crmApi.convertLead(leadId, {
                            customerNo: `CUS-${Date.now()}`,
                            customerType: 'ENTERPRISE',
                            customerName,
                            ownerUserId: 1001,
                          }),
                        `线索 #${leadId} 已原子转化为客户`,
                        (data) => {
                          const cid = String(data?.customer?.id ?? customerId);
                          setCustomerId(cid);
                          flow.setCustomer(cid, customerName);
                        }
                      )
                    }
                  >
                    <span>2. 转化线索为客户</span>
                  </button>
                </PermissionGuard>
                <PermissionGuard code="crm:customer:edit">
                  <button
                    type="button"
                    onClick={() =>
                      runAction(
                        () =>
                          crmApi.createCustomer({
                            customerNo: `CUS-${Date.now()}`,
                            customerType: 'ENTERPRISE',
                            customerName,
                            ownerUserId: 1001,
                          }),
                        '企业客户已建档',
                        (data) => {
                          const rec = data as { id?: number | string; customerId?: number | string };
                          const cid = String(rec?.id ?? rec?.customerId ?? customerId);
                          setCustomerId(cid);
                          flow.setCustomer(cid, customerName);
                        }
                      )
                    }
                  >
                    <span>直接新建客户</span>
                  </button>
                </PermissionGuard>
              </div>
            </div>
          </div>

          <div className="alop-panel">
            <div className="alop-toolbar" style={{ marginBottom: 12 }}>
              <h2 className="alop-page-h2">商机阶段与报价单流转</h2>
              {opportunityStage && <Tag color="processing">{opportunityStage}</Tag>}
            </div>

            <div className="alop-form-stack">
              <div className="alop-btn-row">
                <PermissionGuard code="crm:customer:edit">
                  <button
                    type="button"
                    className="alop-action-primary"
                    disabled={!customerId}
                    onClick={() =>
                      runAction(
                        () =>
                          crmApi.createOpportunity({
                            opportunityNo: `OPP-${Date.now()}`,
                            customerId: Number(customerId),
                            opportunityType: 'LEASE',
                            expectedStart: new Date(Date.now() + 86400_000).toISOString(),
                            expectedEnd: new Date(Date.now() + 366 * 86400_000).toISOString(),
                            ownerUserId: 1001,
                          }),
                        '租赁商机已建立 (QUALIFIED)',
                        (opp) => {
                          setOpportunityId(String(opp.opportunityId));
                          setOpportunityVersion(opp.version ?? 0);
                          setOpportunityStage(opp.stage);
                          void fetchOpportunities();
                        }
                      )
                    }
                  >
                    <span>3. 创建商机</span>
                  </button>
                </PermissionGuard>
                <PermissionGuard code="crm:quotation:create">
                  <button
                    type="button"
                    disabled={!customerId || !opportunityId}
                    onClick={() =>
                      runAction(
                        async () => {
                          const q = await crmApi.createQuotation({
                            quotationNo: `QT-${Date.now()}`,
                            customerId: Number(customerId),
                            opportunityId: Number(opportunityId),
                            validUntil: new Date(Date.now() + 7 * 86400_000).toISOString(),
                            currency: 'CNY',
                            discountAmount: 200,
                            depositAmount: 5000,
                            billingCycleMonths: 1,
                            items: [
                              {
                                resourceUnitId: Number(resourceUnitId) || 9001,
                                offeringId: 1,
                                startTime: new Date(Date.now() + 86400_000).toISOString(),
                                endTime: new Date(Date.now() + 366 * 86400_000).toISOString(),
                                quantity: 1,
                                unitPrice: 5200,
                                discountAmount: 0,
                              },
                            ],
                          });
                          await crmApi.sendQuotation(q.quotationId, q.versionNo);
                          return q;
                        },
                        '报价单已生成并发送客户 (SENT)',
                        (q) => {
                          setQuotationId(String(q.quotationId));
                          setQuotationVersionId(String(q.quotationVersionId));
                        }
                      )
                    }
                  >
                    <span>4. 报价并发送</span>
                  </button>
                </PermissionGuard>
                <PermissionGuard code="crm:quotation:approve">
                  <button
                    type="button"
                    disabled={!quotationId}
                    onClick={() =>
                      runAction(
                        async () => {
                          const acc = await crmApi.acceptQuotation(quotationId, 1);
                          if (opportunityId && opportunityStage === 'QUALIFIED') {
                            const s1 = await crmApi.advanceOpportunityStage(opportunityId, {
                              version: opportunityVersion,
                              targetStage: 'QUOTATION',
                              reason: '报价单已确认',
                            });
                            const s2 = await crmApi.advanceOpportunityStage(opportunityId, {
                              version: s1.version,
                              targetStage: 'RESERVATION',
                              reason: '进入排期锁房',
                            });
                            setOpportunityVersion(s2.version);
                            setOpportunityStage(s2.stage);
                            void fetchOpportunities();
                          }
                          return acc;
                        },
                        '报价单已接受，商机推进至 RESERVATION'
                      )
                    }
                  >
                    <span>5. 接受报价→推进锁房</span>
                  </button>
                </PermissionGuard>
              </div>
              {opportunities.length > 0 && (
                <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>
                  近期商机：
                  {opportunities.slice(0, 3).map((o) => (
                    <Tag key={o.opportunityId} style={{ marginInlineStart: 6 }}>
                      {o.opportunityNo} · {o.stage}
                    </Tag>
                  ))}
                </div>
              )}
            </div>
          </div>

          <div className="alop-panel">
            <div className="alop-toolbar" style={{ marginBottom: 12 }}>
              <h2 className="alop-page-h2">发起排期锁房</h2>
            </div>

            <div className="alop-form-stack">
              <div className="alop-form-row-2">
                <div className="alop-inline-field">
                  <label htmlFor="crm-res-unit">房源单元 ID</label>
                  <input
                    id="crm-res-unit"
                    value={resourceUnitId}
                    onChange={(e) => setResourceUnitId(e.target.value)}
                  />
                </div>
                <div className="alop-inline-field">
                  <label htmlFor="crm-resv-id">预订 ID</label>
                  <input
                    id="crm-resv-id"
                    value={reservationId}
                    onChange={(e) => setReservationId(e.target.value)}
                  />
                </div>
              </div>

              <div className="alop-btn-row">
                <PermissionGuard code="reservation:create">
                  <button
                    type="button"
                    className="alop-action-primary"
                    onClick={() => {
                      const resNo = `RES-${Date.now()}`;
                      runAction(
                        () =>
                          reservationApi.createReservation({
                            reservationNo: resNo,
                            customerId: Number(customerId),
                            quotationVersionId: Number(quotationVersionId) || 1,
                            holdExpireAt: new Date(Date.now() + 86400_000).toISOString(),
                            items: [
                              {
                                resourceUnitId: Number(resourceUnitId),
                                offeringId: 1,
                                startTime: new Date(Date.now() + 86400_000).toISOString(),
                                endTime: new Date(Date.now() + 31 * 86400_000).toISOString(),
                                quotedPrice: 5000,
                                conflictPeerResourceIds: [],
                              },
                            ],
                          }),
                        `预订 ${resNo} 已锁定档期`,
                        (data) => {
                          const rec = data as { id?: number | string; reservationNo?: string };
                          const rid = String(rec?.id ?? reservationId);
                          setReservationId(rid);
                          flow.setReservation(rid, rec?.reservationNo || resNo, 'HELD');
                          fetchReservations();
                        }
                      );
                    }}
                  >
                    <CalendarCheck size={15} />
                    <span>创建锁房预订</span>
                  </button>
                </PermissionGuard>
                <PermissionGuard code="reservation:confirm">
                  <button
                    type="button"
                    onClick={() =>
                      runAction(
                        () => reservationApi.confirmReservation(reservationId, 0),
                        '预订排期已确认',
                        () => {
                          flow.setReservation(
                            reservationId,
                            flow.reservationNo || `RES-${reservationId}`,
                            'CONFIRMED'
                          );
                          fetchReservations();
                        }
                      )
                    }
                  >
                    <CheckCircle size={15} />
                    <span>确认排期</span>
                  </button>
                </PermissionGuard>
              </div>
            </div>
          </div>
        </div>
      </div>
    </section>
  );
};
