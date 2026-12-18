import React, { useState } from 'react';
import { login, type LoginResponse } from '../../api/auth';

export interface LoginPageProps {
  onSuccess: (res: LoginResponse) => void;
}

export const LoginPage: React.FC<LoginPageProps> = ({ onSuccess }) => {
  const [account, setAccount] = useState('');
  const [password, setPassword] = useState('');
  const [tenantCode, setTenantCode] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setLoading(true);
    try {
      const res = await login(account, password, tenantCode || undefined);
      onSuccess(res);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Login failed');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div style={{ maxWidth: 400, margin: '64px auto', padding: 24, border: '1px solid #e5e7eb', borderRadius: 8 }}>
      <h2>ALOP Cloud Admin</h2>
      <form onSubmit={handleSubmit}>
        <div style={{ marginBottom: 12 }}>
          <label>Account</label>
          <input value={account} onChange={(e) => setAccount(e.target.value)} required style={{ width: '100%' }} />
        </div>
        <div style={{ marginBottom: 12 }}>
          <label>Password</label>
          <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required style={{ width: '100%' }} />
        </div>
        <div style={{ marginBottom: 12 }}>
          <label>Tenant Code (optional)</label>
          <input value={tenantCode} onChange={(e) => setTenantCode(e.target.value)} style={{ width: '100%' }} />
        </div>
        {error && <div style={{ color: '#dc2626', marginBottom: 12 }}>{error}</div>}
        <button type="submit" disabled={loading} style={{ width: '100%' }}>
          {loading ? 'Signing in...' : 'Sign In'}
        </button>
      </form>
    </div>
  );
};
