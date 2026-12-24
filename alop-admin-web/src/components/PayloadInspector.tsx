import React, { useState } from 'react';
import { CheckCircle, Code, WarningCircle } from '@phosphor-icons/react';

export interface OperationResult {
  title: string;
  ok: boolean;
  data?: unknown;
  error?: string;
  timestamp: string;
}

interface PayloadInspectorProps {
  result: OperationResult | null;
}

function extractSummaryEntries(data: unknown): Array<[string, string]> {
  if (!data || typeof data !== 'object' || Array.isArray(data)) return [];
  const entries: Array<[string, string]> = [];
  for (const [k, v] of Object.entries(data as Record<string, unknown>)) {
    if (v === null || v === undefined) continue;
    if (typeof v === 'string' || typeof v === 'number' || typeof v === 'boolean') {
      entries.push([k, String(v)]);
    }
    if (entries.length >= 6) break;
  }
  return entries;
}

export const PayloadInspector: React.FC<PayloadInspectorProps> = ({ result }) => {
  const [showRaw, setShowRaw] = useState(false);

  if (!result) return null;

  const kvEntries = result.ok ? extractSummaryEntries(result.data) : [];
  const rawText = result.ok
    ? JSON.stringify(result.data, null, 2)
    : result.error || '操作失败';

  return (
    <div className="alop-result-box" role="status" aria-live="polite">
      <div className="alop-result-head">
        <span className="alop-result-title">
          {result.ok ? (
            <CheckCircle size={15} weight="fill" style={{ color: 'var(--alop-accent)' }} aria-hidden="true" />
          ) : (
            <WarningCircle size={15} weight="fill" style={{ color: 'var(--alop-danger)' }} aria-hidden="true" />
          )}
          <span>{result.title}</span>
          <span className="alop-mono" style={{ color: 'var(--alop-ink-muted)', fontWeight: 500 }}>
            · {result.timestamp}
          </span>
        </span>
        <button
          type="button"
          style={{ height: 28, padding: '0 10px', fontSize: 12 }}
          onClick={() => setShowRaw((v) => !v)}
        >
          <Code size={13} aria-hidden="true" />
          <span>{showRaw ? '收起接口报文' : '查看接口报文'}</span>
        </button>
      </div>

      {!result.ok && result.error && (
        <div className="alop-callout alop-callout-danger">
          <WarningCircle size={15} aria-hidden="true" />
          <span>{result.error}</span>
        </div>
      )}

      {result.ok && kvEntries.length > 0 && (
        <div className="alop-kv-grid">
          {kvEntries.map(([k, v]) => (
            <div key={k} className="alop-kv-item">
              <span className="alop-kv-k">{k}</span>
              <span className="alop-kv-v">{v}</span>
            </div>
          ))}
        </div>
      )}

      {showRaw && <pre className="alop-debug-pre">{rawText}</pre>}
    </div>
  );
};
