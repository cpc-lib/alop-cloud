import React, { useState } from 'react';
import { paymentApi } from '@/api/finance';
import { PermissionGuard } from '@/permissions/PermissionProvider';

export const PaymentRefundConsole: React.FC = () => {
  const [paymentNo, setPaymentNo] = useState('PAY-202612-001');
  const [customerId, setCustomerId] = useState('501');
  const [amount, setAmount] = useState('1000');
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
      <h3>Payment & Refund Console</h3>
      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginBottom: 12 }}>
        <input value={paymentNo} onChange={(e) => setPaymentNo(e.target.value)} placeholder="Payment No" />
        <input value={customerId} onChange={(e) => setCustomerId(e.target.value)} placeholder="Customer ID" />
        <input value={amount} onChange={(e) => setAmount(e.target.value)} placeholder="Amount" />
        <PermissionGuard code="payment:create">
          <button
            onClick={() =>
              run(() =>
                paymentApi.createPayment({
                  paymentNo,
                  customerId: Number(customerId),
                  channel: 'WECHAT',
                  currency: 'CNY',
                  amount: Number(amount),
                  idempotencyKey: `idem-${paymentNo}`,
                })
              )
            }
          >
            Create Payment Order
          </button>
        </PermissionGuard>
        <PermissionGuard code="payment:view">
          <button onClick={() => run(() => paymentApi.getPayment(paymentNo))}>Get Payment</button>
        </PermissionGuard>
        <PermissionGuard code="payment:query-provider">
          <button onClick={() => run(() => paymentApi.providerQuery(paymentNo))}>Provider Query</button>
        </PermissionGuard>
        <PermissionGuard code="payment:close">
          <button onClick={() => run(() => paymentApi.closePayment(paymentNo))}>Close Payment</button>
        </PermissionGuard>
        <PermissionGuard code="payment:refund:apply">
          <button
            onClick={() =>
              run(() =>
                paymentApi.createRefund(paymentNo, {
                  amount: Number(amount),
                  reasonCode: 'CUSTOMER_REQUEST',
                  reason: 'Admin refund request',
                })
              )
            }
          >
            Apply Refund
          </button>
        </PermissionGuard>
      </div>
      {output && <pre style={{ background: '#f8fafc', padding: 12 }}>{output}</pre>}
    </section>
  );
};
