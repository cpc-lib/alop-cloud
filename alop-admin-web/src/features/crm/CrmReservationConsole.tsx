import React, { useState } from 'react';
import { crmApi, reservationApi } from '@/api/business';
import { PermissionGuard } from '@/permissions/PermissionProvider';

export const CrmReservationConsole: React.FC = () => {
  const [customerName, setCustomerName] = useState('Acme Tenant Ltd');
  const [customerId, setCustomerId] = useState('501');
  const [resourceUnitId, setResourceUnitId] = useState('101');
  const [reservationId, setReservationId] = useState('1');
  const [output, setOutput] = useState('');

  const run = async (fn: () => Promise<unknown>) => {
    try {
      setOutput(JSON.stringify(await fn(), null, 2));
    } catch (err) {
      setOutput(err instanceof Error ? err.message : 'Request failed');
    }
  };

  return (
    <section style={{ padding: 16 }}>
      <h3>CRM & Reservations Console</h3>
      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginBottom: 12 }}>
        <input value={customerName} onChange={(e) => setCustomerName(e.target.value)} placeholder="Customer Name" />
        <input value={customerId} onChange={(e) => setCustomerId(e.target.value)} placeholder="Customer ID" />
        <PermissionGuard code="crm:lead:manage">
          <button
            onClick={() =>
              run(() =>
                crmApi.createLead({
                  leadNo: `LEAD-${Date.now()}`,
                  source: 'WEB_PORTAL',
                  name: customerName,
                  ownerUserId: 1001,
                })
              )
            }
          >
            Create Lead
          </button>
        </PermissionGuard>
        <PermissionGuard code="crm:customer:edit">
          <button
            onClick={() =>
              run(() =>
                crmApi.createCustomer({
                  customerNo: `CUS-${Date.now()}`,
                  customerType: 'ENTERPRISE',
                  customerName,
                  ownerUserId: 1001,
                })
              )
            }
          >
            Create Customer
          </button>
        </PermissionGuard>
        <PermissionGuard code="crm:customer:view">
          <button onClick={() => run(() => crmApi.getCustomer(Number(customerId)))}>Get Customer</button>
        </PermissionGuard>
      </div>

      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginBottom: 12 }}>
        <input value={resourceUnitId} onChange={(e) => setResourceUnitId(e.target.value)} placeholder="Resource Unit ID" />
        <input value={reservationId} onChange={(e) => setReservationId(e.target.value)} placeholder="Reservation ID" />
        <PermissionGuard code="asset:view">
          <button onClick={() => run(() => reservationApi.listReservations())}>List Reservations</button>
        </PermissionGuard>
        <PermissionGuard code="reservation:create">
          <button
            onClick={() =>
              run(() =>
                reservationApi.createReservation({
                  reservationNo: `RES-${Date.now()}`,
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
                })
              )
            }
          >
            Create Reservation
          </button>
        </PermissionGuard>
        <PermissionGuard code="reservation:confirm">
          <button onClick={() => run(() => reservationApi.confirmReservation(Number(reservationId), 0))}>
            Confirm Reservation
          </button>
        </PermissionGuard>
      </div>
      {output && <pre style={{ background: '#f8fafc', padding: 12 }}>{output}</pre>}
    </section>
  );
};
