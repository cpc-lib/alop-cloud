import React, { useState } from 'react';
import { ArrowRight, Buildings, Moon, Sun } from '@phosphor-icons/react';
import { login, type LoginResponse } from '@/api/auth';

export interface LoginPageProps {
  onSuccess: (res: LoginResponse) => void;
  darkMode?: boolean;
  onToggleTheme?: () => void;
}

export const LoginPage: React.FC<LoginPageProps> = ({
  onSuccess,
  darkMode = false,
  onToggleTheme,
}) => {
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
      setError(err instanceof Error ? err.message : '登录失败，请检查账号或密码');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="alop-login-shell">
      <div className="alop-login-pane">
        <div className="alop-login-top">
          <div className="alop-brand-lockup">
            <span className="alop-brand-mark" aria-hidden="true">
              <Buildings size={19} weight="duotone" />
            </span>
            <span>ALOP Cloud</span>
          </div>
          {onToggleTheme && (
            <button
              type="button"
              className="alop-btn-ghost"
              onClick={onToggleTheme}
              aria-label="切换明暗主题"
            >
              {darkMode ? <Sun size={16} /> : <Moon size={16} />}
            </button>
          )}
        </div>

        <div className="alop-login-body">
          <span className="alop-login-eyebrow">ALOP Cloud V7.0 · Enterprise SaaS</span>
          <h2 className="alop-login-heading">ALOP Cloud Admin</h2>
          <p className="alop-login-sub">
            商业地产与长租资产运营工作台。登录后自动加载您的多租户组织与权限上下文。
          </p>

          <form onSubmit={handleSubmit}>
            <div className="alop-field">
              <label htmlFor="admin-account">账号</label>
              <input
                id="admin-account"
                className="alop-input"
                value={account}
                onChange={(e) => setAccount(e.target.value)}
                placeholder="输入登录账号"
                autoComplete="username"
                required
              />
            </div>

            <div className="alop-field">
              <label htmlFor="admin-password">密码</label>
              <input
                id="admin-password"
                className="alop-input"
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="输入登录密码"
                autoComplete="current-password"
                required
              />
            </div>

            <div className="alop-field">
              <label htmlFor="admin-tenant">租户编码（可选）</label>
              <input
                id="admin-tenant"
                className="alop-input"
                value={tenantCode}
                onChange={(e) => setTenantCode(e.target.value)}
                placeholder="留空则默认进入主租户"
              />
              <span className="alop-field-hint">支持登录后在顶栏随时切换关联租户</span>
            </div>

            {error && <div className="alop-error-banner" role="alert">{error}</div>}

            <button
              type="submit"
              disabled={loading}
              className="alop-btn-primary"
              style={{ width: '100%' }}
            >
              <span>{loading ? '正在验证身份...' : '登录工作台'}</span>
              {!loading && <ArrowRight size={16} weight="bold" />}
            </button>
          </form>
        </div>

        <div className="alop-login-foot">
          <span>ALOP Enterprise Asset & Leasing Platform</span>
          <span className="alop-mono">V7.0</span>
        </div>
      </div>

      <div className="alop-login-visual">
        <img
          src="/images/admin-login-hero.jpg"
          alt="现代商业办公楼自然采光中庭"
          loading="eager"
        />
        <div className="alop-login-visual-overlay">
          <p className="alop-login-visual-title">资产经营 · 招商履约 · 财税票一体化平台</p>
          <p className="alop-login-visual-desc">
            覆盖写字楼、商铺、长租公寓、专属车位与水电物业计费，全链路保障租户隔离、防超卖锁房与财务核销审计一致性。
          </p>
          <div className="alop-login-visual-metrics">
            <div className="alop-login-visual-stat">
              <strong>6 大闭环</strong>
              <span>资产/CRM/合同/资金/票据/对账</span>
            </div>
            <div className="alop-login-visual-stat">
              <strong>5 级域控</strong>
              <span>RBAC 与数据域行级隔离</span>
            </div>
            <div className="alop-login-visual-stat">
              <strong>CAS 锁房</strong>
              <span>零超卖档期与不可变快照</span>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
