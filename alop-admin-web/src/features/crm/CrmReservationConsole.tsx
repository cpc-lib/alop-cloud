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
import { crmApi, reservationApi, type ScopedCustomerItem, type ScopedListResult } from '@/api/business';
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

  useEffect(() => {
    fetchReservations();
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
                        () => {
                          setLeadNo(nextLeadNo);
                          flow.setLead(nextLeadNo);
                        }
                      );
                    }}
                  >
                    <UserPlus size={15} />
                    <span>新建线索</span>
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
                    <span>新建客户</span>
                  </button>
                </PermissionGuard>
              </div>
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
                            quotationVersionId: 1,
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
