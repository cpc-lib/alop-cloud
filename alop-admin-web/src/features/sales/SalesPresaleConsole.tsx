import React, { useState } from 'react';
import {
  applySaleCancellation,
  approveSaleCancellation,
  completeTitleTransfer,
  confirmOnlineFiling,
  createEscrowAccount,
  createSalePermit,
  createSaleSubscription,
  settleSaleArea,
  signSaleContract,
  submitOnlineFiling,
} from '@/api/sales';

export const SalesPresaleConsole: React.FC = () => {
  const [message, setMessage] = useState<string>('');
  const [permitId, setPermitId] = useState('');
  const [escrowId, setEscrowId] = useState('');
  const [subscriptionId, setSubscriptionId] = useState('');
  const [contractId, setContractId] = useState('');
  const [filingId, setFilingId] = useState('');
  const [cancelId, setCancelId] = useState('');
  const [measuredArea, setMeasuredArea] = useState('102.50');
  const [certNo, setCertNo] = useState('CERT-2026-001');
  const [govFilingNo, setGovFilingNo] = useState('GOV-2026-001');

  const run = async (label: string, fn: () => Promise<unknown>) => {
    try {
      const res = await fn();
      setMessage(`${label} OK: ${JSON.stringify(res)}`);
    } catch (err) {
      setMessage(`${label} FAILED: ${err instanceof Error ? err.message : String(err)}`);
    }
  };

  return (
    <section style={{ padding: 16, display: 'grid', gap: 16 }}>
      <div>
        <h2>Presale &amp; Sales Console (Approach 1)</h2>
        <p style={{ color: '#4b5563', margin: 0 }}>
          Permit → Escrow Account → Multi-Unit Subscription (CAS) → Contract → Online Filing (UNKNOWN-safe) → TIERED_3PCT Area Diff → 5-Gate Title Transfer → SoD Cancellation.
        </p>
      </div>

      {message && (
        <pre style={{ padding: 12, background: '#f3f4f6', borderRadius: 6, overflowX: 'auto' }}>{message}</pre>
      )}

      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
        <button
          onClick={() =>
            run('Create Permit', async () => {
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
          1. Create Permit
        </button>

        <button
          onClick={() =>
            run('Create Escrow Account', async () => {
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
          2. Create Escrow
        </button>

        <button
          onClick={() =>
            run('Reserve Subscription', async () => {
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
          3. Reserve Multi-Unit
        </button>

        <button
          onClick={() =>
            run('Sign Contract', async () => {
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
          4. Sign Contract
        </button>
      </div>

      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', alignItems: 'center' }}>
        <input value={contractId} onChange={(e) => setContractId(e.target.value)} placeholder="Contract ID" />
        <input value={govFilingNo} onChange={(e) => setGovFilingNo(e.target.value)} placeholder="Gov Filing No" />
        <button
          onClick={() =>
            run('Submit Filing (UNKNOWN)', async () => {
              const r = await submitOnlineFiling(Number(contractId), { provider: 'GOV_ADAPTER', timeoutUnknown: true });
              setFilingId(String(r.id));
              return r;
            })
          }
        >
          5a. Submit Filing
        </button>
        <button
          onClick={() =>
            run('Confirm Filing FILED', () =>
              confirmOnlineFiling(Number(filingId), { version: 0, status: 'FILED', govFilingNo })
            )
          }
        >
          5b. Confirm FILED
        </button>
      </div>

      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', alignItems: 'center' }}>
        <input value={measuredArea} onChange={(e) => setMeasuredArea(e.target.value)} placeholder="Measured Area" />
        <button
          onClick={() =>
            run('Settle Area TIERED_3PCT', () =>
              settleSaleArea(Number(contractId), {
                measuredArea: Number(measuredArea),
                rule: 'TIERED_3PCT',
                excessRefundMultiplier: 2.0,
              })
            )
          }
        >
          6. Area Settlement
        </button>
        <input value={certNo} onChange={(e) => setCertNo(e.target.value)} placeholder="Property Cert No" />
        <button
          onClick={() =>
            run('Title Transfer (5-Gate)', () =>
              completeTitleTransfer(Number(contractId), {
                deedTaxCleared: true,
                maintenanceFundCleared: true,
                certNo,
              })
            )
          }
        >
          7. Title Transfer
        </button>
      </div>

      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', alignItems: 'center' }}>
        <button
          onClick={() =>
            run('Apply Cancellation', async () => {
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
          8a. Apply Cancellation
        </button>
        <input value={cancelId} onChange={(e) => setCancelId(e.target.value)} placeholder="Cancel ID" />
        <button onClick={() => run('Approve Cancellation (SoD)', () => approveSaleCancellation(Number(cancelId), 0))}>
          8b. Approve (SoD)
        </button>
      </div>
    </section>
  );
};
