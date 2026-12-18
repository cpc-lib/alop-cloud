import React, { useState } from 'react';
import { organizationApi } from '@/api/operations';
import { PermissionGuard } from '@/permissions/PermissionProvider';

export const OrganizationConsole: React.FC = () => {
  const [orgCode, setOrgCode] = useState('HQ');
  const [orgName, setOrgName] = useState('Headquarters');
  const [output, setOutput] = useState('');

  const handleCreateOrg = async () => {
    try {
      const res = await organizationApi.createOrg({ orgCode, orgName, orgType: 'COMPANY' });
      setOutput(JSON.stringify(res, null, 2));
    } catch (err) {
      setOutput(err instanceof Error ? err.message : 'Create org failed');
    }
  };

  const handleListOrgs = async () => {
    try {
      const res = await organizationApi.listOrgs();
      setOutput(JSON.stringify(res, null, 2));
    } catch (err) {
      setOutput(err instanceof Error ? err.message : 'List orgs failed');
    }
  };

  return (
    <section style={{ padding: 16 }}>
      <h3>Organization Tree & Management Teams</h3>
      <div style={{ display: 'flex', gap: 8, marginBottom: 12 }}>
        <input value={orgCode} onChange={(e) => setOrgCode(e.target.value)} placeholder="Org Code" />
        <input value={orgName} onChange={(e) => setOrgName(e.target.value)} placeholder="Org Name" />
        <PermissionGuard code="organization:team:manage">
          <button onClick={handleCreateOrg}>Create Org Unit</button>
          <button onClick={handleListOrgs}>Load Org Tree</button>
        </PermissionGuard>
      </div>
      {output && <pre style={{ background: '#f8fafc', padding: 12 }}>{output}</pre>}
    </section>
  );
};
