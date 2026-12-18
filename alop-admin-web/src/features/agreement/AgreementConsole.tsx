import React, { useState } from 'react';
import { agreementApi, reservationApi } from '@/api/business';
import { PermissionGuard } from '@/permissions/PermissionProvider';

export const AgreementConsole: React.FC = () => {
  const [reservationId, setReservationId] = useState('1001');
  const [agreementNo, setAgreementNo] = useState('AG-2026-001');
  const [output, setOutput] = useState<string>('');

  const handleCancelReservation = async () => {
    try {
      const res = await reservationApi.cancelReservation(Number(reservationId), 0);
      setOutput(JSON.stringify(res, null, 2));
    } catch (err) {
      setOutput(err instanceof Error ? err.message : 'Cancel failed');
    }
  };

  const handleCreateAgreement = async () => {
    try {
      const res = await agreementApi.createAgreement({
        agreementNo,
        agreementType: 'LEASE',
        customerId: 501,
        quotationVersionId: 601,
        reservationId: Number(reservationId),
        startTime: '2026-12-20T00:00:00Z',
        endTime: '2027-12-20T00:00:00Z',
        currency: 'CNY',
        totalAmount: 120000,
        depositAmount: 20000,
      });
      setOutput(JSON.stringify(res, null, 2));
    } catch (err) {
      setOutput(err instanceof Error ? err.message : 'Create agreement failed');
    }
  };

  return (
    <section style={{ padding: 16 }}>
      <h3>Reservation & Agreement Console</h3>
      <div style={{ display: 'flex', gap: 8, marginBottom: 12 }}>
        <input value={reservationId} onChange={(e) => setReservationId(e.target.value)} placeholder="Reservation ID" />
        <input value={agreementNo} onChange={(e) => setAgreementNo(e.target.value)} placeholder="Agreement No" />
        <PermissionGuard code="agreement:create">
          <button onClick={handleCreateAgreement}>Create Draft Agreement</button>
        </PermissionGuard>
        <PermissionGuard code="reservation:confirm">
          <button onClick={handleCancelReservation}>Cancel Reservation</button>
        </PermissionGuard>
      </div>
      {output && <pre style={{ background: '#f8fafc', padding: 12 }}>{output}</pre>}
    </section>
  );
};
