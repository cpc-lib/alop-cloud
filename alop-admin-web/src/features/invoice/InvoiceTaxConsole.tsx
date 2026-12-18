import React, { useState } from 'react';
import { invoiceTaxApi } from '@/api/finance';
import { PermissionGuard } from '@/permissions/PermissionProvider';

export const InvoiceTaxConsole: React.FC = () => {
  const [customerId, setCustomerId] = useState('501');
  const [invoiceTitle, setInvoiceTitle] = useState('Acme Enterprise Ltd');
  const [amount, setAmount] = useState('5000');
  const [taxRate, setTaxRate] = useState('0.06');
  const [taxRuleId, setTaxRuleId] = useState('1');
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
      <h3>Invoice & Tax Rules Console</h3>
      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginBottom: 12 }}>
        <input value={customerId} onChange={(e) => setCustomerId(e.target.value)} placeholder="Customer ID" />
        <input value={invoiceTitle} onChange={(e) => setInvoiceTitle(e.target.value)} placeholder="Invoice Title" />
        <input value={amount} onChange={(e) => setAmount(e.target.value)} placeholder="Amount" />
        <PermissionGuard code="invoice:apply">
          <button
            onClick={() =>
              run(() =>
                invoiceTaxApi.applyInvoice({
                  applicationNo: `INVAPP-${Date.now()}`,
                  customerId: Number(customerId),
                  invoiceType: 'VAT_SPECIAL',
                  title: invoiceTitle,
                  requestedAmount: Number(amount),
                })
              )
            }
          >
            Apply Invoice
          </button>
        </PermissionGuard>
      </div>

      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginBottom: 12 }}>
        <input value={taxRate} onChange={(e) => setTaxRate(e.target.value)} placeholder="Tax Rate (e.g. 0.06)" />
        <input value={taxRuleId} onChange={(e) => setTaxRuleId(e.target.value)} placeholder="Tax Rule ID" />
        <PermissionGuard code="tax:rule:view">
          <button onClick={() => run(() => invoiceTaxApi.listTaxRules())}>List Tax Rules</button>
        </PermissionGuard>
        <PermissionGuard code="tax:rule:manage">
          <button
            onClick={() =>
              run(() =>
                invoiceTaxApi.createTaxRule({
                  jurisdictionCode: 'CN',
                  taxCategoryCode: 'LEASE_SERVICE',
                  taxMode: 'VAT_EXCLUSIVE',
                  taxRate: Number(taxRate),
                  effectiveFrom: new Date().toISOString(),
                })
              )
            }
          >
            Create Draft Tax Rule
          </button>
        </PermissionGuard>
        <PermissionGuard code="tax:rule:publish">
          <button onClick={() => run(() => invoiceTaxApi.publishTaxRule(Number(taxRuleId), 0))}>
            Publish Tax Rule
          </button>
        </PermissionGuard>
        <PermissionGuard code="tax:rule:view">
          <button onClick={() => run(() => invoiceTaxApi.resolveTaxRate('CN', 'LEASE_SERVICE'))}>
            Effective Rate (CN)
          </button>
        </PermissionGuard>
      </div>
      {output && <pre style={{ background: '#f8fafc', padding: 12 }}>{output}</pre>}
    </section>
  );
};
