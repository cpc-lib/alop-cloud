import React, { useState } from 'react';
import { apOwnerApi } from '@/api/finance';
import { PermissionGuard } from '@/permissions/PermissionProvider';

export const ApOwnerConsole: React.FC = () => {
  const [supplierName, setSupplierName] = useState('BuildCare Engineering Ltd');
  const [ownerName, setOwnerName] = useState('Park Property Holdings');
  const [ownerId, setOwnerId] = useState('1');
  const [batchId, setBatchId] = useState('1');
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
      <h3>AP & Owner Settlement Console</h3>
      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginBottom: 12 }}>
        <input value={supplierName} onChange={(e) => setSupplierName(e.target.value)} placeholder="Supplier Name" />
        <PermissionGuard code="ap:supplier:view">
          <button onClick={() => run(() => apOwnerApi.listSuppliers())}>List Suppliers</button>
        </PermissionGuard>
        <PermissionGuard code="ap:supplier:manage">
          <button
            onClick={() =>
              run(() =>
                apOwnerApi.createSupplier({
                  supplierNo: `SUP-${Date.now()}`,
                  supplierName,
                  supplierType: 'MAINTENANCE',
                  taxNo: '91310000MA1K9999X',
                  bankName: 'Bank of China',
                  bankAccountToken: 'tok_sup_demo',
                })
              )
            }
          >
            Create Supplier
          </button>
        </PermissionGuard>
        <PermissionGuard code="ap:payable:view">
          <button onClick={() => run(() => apOwnerApi.listPayables())}>List Payables</button>
        </PermissionGuard>
      </div>

      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginBottom: 12 }}>
        <input value={ownerName} onChange={(e) => setOwnerName(e.target.value)} placeholder="Owner Name" />
        <input value={ownerId} onChange={(e) => setOwnerId(e.target.value)} placeholder="Owner ID" />
        <input value={batchId} onChange={(e) => setBatchId(e.target.value)} placeholder="Batch ID" />
        <PermissionGuard code="owner:view">
          <button onClick={() => run(() => apOwnerApi.listOwners())}>List Property Owners</button>
        </PermissionGuard>
        <PermissionGuard code="owner:manage">
          <button
            onClick={() =>
              run(() =>
                apOwnerApi.createOwner({
                  ownerNo: `OWN-${Date.now()}`,
                  ownerType: 'CORPORATE',
                  ownerName,
                  taxNo: '91310000MA1OWN88X',
                })
              )
            }
          >
            Create Owner
          </button>
        </PermissionGuard>
        <PermissionGuard code="owner:settlement:calculate">
          <button
            onClick={() =>
              run(() =>
                apOwnerApi.createSettlement({
                  batchNo: `SET-${Date.now()}`,
                  ownerId: Number(ownerId),
                  periodStart: '2026-12-01',
                  periodEnd: '2026-12-31',
                  grossAmount: 10000,
                  deductionAmount: 1200,
                  currency: 'CNY',
                })
              )
            }
          >
            Calculate Settlement
          </button>
        </PermissionGuard>
        <PermissionGuard code="owner:settlement:approve">
          <button onClick={() => run(() => apOwnerApi.approveSettlement(Number(batchId), 0))}>
            Approve Batch
          </button>
        </PermissionGuard>
      </div>
      {output && <pre style={{ background: '#f8fafc', padding: 12 }}>{output}</pre>}
    </section>
  );
};
