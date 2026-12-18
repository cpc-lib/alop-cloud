import React, { useState } from 'react';
import { operationsApi } from '@/api/operations';
import { PermissionGuard } from '@/permissions/PermissionProvider';

export const OperationsConsole: React.FC = () => {
  const [query, setQuery] = useState('');
  const [workOrderNo, setWorkOrderNo] = useState('WO-2026-001');
  const [output, setOutput] = useState('');

  const handleSearch = async () => {
    try {
      const res = await operationsApi.search(query);
      setOutput(JSON.stringify(res, null, 2));
    } catch (err) {
      setOutput(err instanceof Error ? err.message : 'Search failed');
    }
  };

  const handleCreateWorkOrder = async () => {
    try {
      const res = await operationsApi.createWorkOrder({
        workOrderNo,
        type: 'REPAIR',
        priority: 'HIGH',
        description: 'Routine HVAC check',
      });
      setOutput(JSON.stringify(res, null, 2));
    } catch (err) {
      setOutput(err instanceof Error ? err.message : 'Create work order failed');
    }
  };

  return (
    <section style={{ padding: 16 }}>
      <h3>Operations Work Orders & Tenant Search</h3>
      <div style={{ display: 'flex', gap: 8, marginBottom: 12 }}>
        <input value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Search keyword" />
        <PermissionGuard code="asset:view">
          <button onClick={handleSearch}>Search</button>
        </PermissionGuard>
        <input value={workOrderNo} onChange={(e) => setWorkOrderNo(e.target.value)} placeholder="Work Order No" />
        <PermissionGuard code="asset:edit">
          <button onClick={handleCreateWorkOrder}>Create Work Order</button>
        </PermissionGuard>
      </div>
      {output && <pre style={{ background: '#f8fafc', padding: 12 }}>{output}</pre>}
    </section>
  );
};
