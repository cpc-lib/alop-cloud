import React from 'react';
import { Tag } from 'antd';
import type { ScopedListResult } from '@/api/business';

interface DataScopeStripProps {
  label: string;
  data: ScopedListResult<{ orgId?: number | null }> | null;
  unit?: string;
}

/**
 * Compact read-only banner surfacing a user's live effective row-level DataScope
 * (merged primary + concurrent departments from alop-organization).
 */
export const DataScopeStrip: React.FC<DataScopeStripProps> = ({
  label,
  data,
  unit = '条',
}) => {
  if (!data) return null;
  return (
    <div className="alop-callout alop-callout-info" style={{ padding: '8px 14px', marginBottom: 0 }}>
      <span style={{ display: 'inline-flex', alignItems: 'center', flexWrap: 'wrap', gap: 8, fontSize: 13 }}>
        <strong>{label}：</strong>
        <Tag color={data.effectiveScope === 'ALL' ? 'green' : 'cyan'} style={{ marginInlineEnd: 0 }}>
          <span className="alop-mono">{data.effectiveScope}</span>
        </Tag>
        <span>
          {data.allowedOrgIds.length > 0
            ? `授权部门（含兼职）：${data.allowedOrgIds.map((id) => `#${id}`).join(' / ')}`
            : '全租户数据'}
        </span>
        <span style={{ color: 'var(--alop-ink-muted)' }}>
          · 可见 {data.items.length} {unit}
        </span>
      </span>
    </div>
  );
};
