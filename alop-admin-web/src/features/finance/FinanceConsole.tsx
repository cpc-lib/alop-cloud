import React, { useState } from 'react';
import { financeApi } from '@/api/finance';
import { PermissionGuard } from '@/permissions/PermissionProvider';

export const FinanceConsole: React.FC = () => {
  const [billId, setBillId] = useState('1001');
  const [output, setOutput] = useState('');

  const handleIssueBill = async () => {
    try {
      const res = await financeApi.issueBill(Number(billId), 0);
      setOutput(JSON.stringify(res, null, 2));
    } catch (err) {
      setOutput(err instanceof Error ? err.message : 'Issue bill failed');
    }
  };

  const handleCheckTax = async () => {
    try {
      const res = await financeApi.resolveTaxRate('CN', 'RENT_VAT');
      setOutput(JSON.stringify(res, null, 2));
    } catch (err) {
      setOutput(err instanceof Error ? err.message : 'Tax lookup failed');
    }
  };

  return (
    <section style={{ padding: 16 }}>
      <h3>Billing, Finance & Tax Console</h3>
      <div style={{ display: 'flex', gap: 8, marginBottom: 12 }}>
        <input value={billId} onChange={(e) => setBillId(e.target.value)} placeholder="Bill ID" />
        <PermissionGuard code="billing:property-fee:manage">
          <button onClick={handleIssueBill}>Issue Bill</button>
        </PermissionGuard>
        <PermissionGuard code="tax:rule:view">
          <button onClick={handleCheckTax}>Query CN RENT_VAT Rate</button>
        </PermissionGuard>
      </div>
      {output && <pre style={{ background: '#f8fafc', padding: 12 }}>{output}</pre>}
    </section>
  );
};
