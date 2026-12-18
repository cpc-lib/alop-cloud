import React, { useState } from 'react';
import { assetApi } from '@/api/business';
import { PermissionGuard } from '@/permissions/PermissionProvider';

export const AssetDashboard: React.FC = () => {
  const [assetCode, setAssetCode] = useState('BLDG-01');
  const [assetName, setAssetName] = useState('ALOP Tower A');
  const [assetId, setAssetId] = useState<number | null>(null);
  const [result, setResult] = useState<string>('');

  const handleCreate = async () => {
    try {
      const data = (await assetApi.createAsset({
        assetCode,
        assetName,
        assetType: 'OFFICE',
        ownershipType: 'OWNED',
        operationMode: 'SELF_OPERATED',
      })) as { id?: number };
      if (typeof data?.id === 'number') {
        setAssetId(data.id);
      }
      setResult(JSON.stringify(data, null, 2));
    } catch (err) {
      setResult(err instanceof Error ? err.message : 'Request failed');
    }
  };

  const handleSubmit = async () => {
    if (!assetId) return;
    try {
      const data = await assetApi.submitAsset(assetId, 0);
      setResult(JSON.stringify(data, null, 2));
    } catch (err) {
      setResult(err instanceof Error ? err.message : 'Submit failed');
    }
  };

  return (
    <section style={{ padding: 16 }}>
      <h3>Asset & Resource Hierarchy</h3>
      <div style={{ display: 'flex', gap: 8, marginBottom: 12 }}>
        <input value={assetCode} onChange={(e) => setAssetCode(e.target.value)} placeholder="Asset Code" />
        <input value={assetName} onChange={(e) => setAssetName(e.target.value)} placeholder="Asset Name" />
        <PermissionGuard code="asset:edit">
          <button onClick={handleCreate}>Create Draft Asset</button>
        </PermissionGuard>
        <PermissionGuard code="asset:approve">
          <button onClick={handleSubmit} disabled={!assetId}>
            Submit Draft Asset
          </button>
        </PermissionGuard>
      </div>
      {result && <pre style={{ background: '#f8fafc', padding: 12 }}>{result}</pre>}
    </section>
  );
};
