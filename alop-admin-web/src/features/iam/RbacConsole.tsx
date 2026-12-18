import React, { useState } from 'react';
import { iamRbacApi } from '@/api/iam';
import { PermissionGuard } from '@/permissions/PermissionProvider';

export const RbacConsole: React.FC = () => {
  const [roleCode, setRoleCode] = useState('OPS_MANAGER');
  const [roleName, setRoleName] = useState('Operations Manager');
  const [output, setOutput] = useState('');

  const handleLoadUsers = async () => {
    try {
      setOutput(JSON.stringify(await iamRbacApi.listUsers(), null, 2));
    } catch (err) {
      setOutput(err instanceof Error ? err.message : 'Load users failed');
    }
  };

  const handleCreateRole = async () => {
    try {
      setOutput(JSON.stringify(await iamRbacApi.createRole({ roleCode, roleName }), null, 2));
    } catch (err) {
      setOutput(err instanceof Error ? err.message : 'Create role failed');
    }
  };

  const handleLoadPermissions = async () => {
    try {
      setOutput(JSON.stringify(await iamRbacApi.getPermissions(), null, 2));
    } catch (err) {
      setOutput(err instanceof Error ? err.message : 'Load permissions failed');
    }
  };

  return (
    <section style={{ padding: 16 }}>
      <h3>IAM Users, Roles & Permission Tree</h3>
      <div style={{ display: 'flex', gap: 8, marginBottom: 12 }}>
        <PermissionGuard code="tenant:user:manage">
          <button onClick={handleLoadUsers}>List Users</button>
        </PermissionGuard>
        <PermissionGuard code="tenant:role:manage">
          <button onClick={handleLoadPermissions}>Load Permission Tree</button>
        </PermissionGuard>
        <input value={roleCode} onChange={(e) => setRoleCode(e.target.value)} placeholder="Role Code" />
        <input value={roleName} onChange={(e) => setRoleName(e.target.value)} placeholder="Role Name" />
        <PermissionGuard code="tenant:role:manage">
          <button onClick={handleCreateRole}>Create Role</button>
        </PermissionGuard>
      </div>
      {output && <pre style={{ background: '#f8fafc', padding: 12 }}>{output}</pre>}
    </section>
  );
};
