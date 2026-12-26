import React, { useState } from 'react';
import { App as AntApp, Empty, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  Key,
  Plus,
  ShieldCheck,
  Users,
} from '@phosphor-icons/react';
import { iamRbacApi } from '@/api/iam';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { PayloadInspector, type OperationResult } from '@/components/PayloadInspector';
import { PermissionGuard } from '@/permissions/PermissionProvider';

interface UserRow {
  id?: number | string;
  userId?: number | string;
  username?: string;
  displayName?: string;
  status?: string;
}

interface PermRow {
  id?: number | string;
  code?: string;
  permissionCode?: string;
  name?: string;
  module?: string;
}

function asArray<T>(data: unknown): T[] {
  if (Array.isArray(data)) return data as T[];
  if (data && typeof data === 'object' && Array.isArray((data as { items?: unknown[] }).items)) {
    return (data as { items: T[] }).items;
  }
  return [];
}

export const RbacConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const [roleCode, setRoleCode] = useState('OPS_MANAGER');
  const [roleName, setRoleName] = useState('运营主管');
  const [users, setUsers] = useState<UserRow[]>([]);
  const [permissions, setPermissions] = useState<PermRow[]>([]);
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<OperationResult | null>(null);

  const run = async (title: string, fn: () => Promise<unknown>) => {
    setBusy(true);
    try {
      const data = await fn();
      message.success(`${title}完成`);
      setResult({
        title: `${title} · 成功`,
        ok: true,
        data,
        timestamp: new Date().toLocaleTimeString('zh-CN', { hour12: false }),
      });
      return data;
    } catch (err) {
      const errMsg = err instanceof Error ? err.message : '操作失败';
      message.error(errMsg);
      setResult({
        title: `${title} · 失败`,
        ok: false,
        error: errMsg,
        timestamp: new Date().toLocaleTimeString('zh-CN', { hour12: false }),
      });
      return null;
    } finally {
      setBusy(false);
    }
  };

  const userCols: ColumnsType<UserRow> = [
    { title: '用户 ID', key: 'id', width: 90, render: (_, r) => <span className="alop-mono">#{r.userId ?? r.id ?? '-'}</span> },
    { title: '登录账号', dataIndex: 'username', key: 'username', render: (v) => <span className="alop-mono" style={{ fontWeight: 600 }}>{v || '-'}</span> },
    { title: '显示姓名', dataIndex: 'displayName', key: 'displayName', render: (v) => v || '-' },
    { title: '状态', dataIndex: 'status', key: 'status', width: 100, render: (v) => <Tag color="green">{v || 'ACTIVE'}</Tag> },
  ];

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<ShieldCheck size={20} weight="duotone" />}
        title="用户、角色与权限矩阵"
        code="IAM & RBAC"
        description="基于下游验签 JWT 上下文管理租户成员、自定义角色以及细粒度 @RequirePermission 功能权限树。"
      />

      <div className="alop-split-grid">
        {/* Users Table */}
        <div className="alop-panel">
          <div className="alop-toolbar">
            <h2 className="alop-page-h2">租户成员列表</h2>
            <PermissionGuard code="tenant:user:manage">
              <button
                type="button"
                disabled={busy}
                onClick={async () => {
                  const data = await run('加载租户用户列表', () => iamRbacApi.listUsers());
                  if (data) setUsers(asArray<UserRow>(data));
                }}
              >
                <Users size={14} aria-hidden="true" />
                <span>查询用户</span>
              </button>
            </PermissionGuard>
          </div>
          <Table<UserRow>
            size="middle"
            rowKey={(r, i) => String(r.userId ?? r.id ?? r.username ?? i)}
            columns={userCols}
            dataSource={users}
            pagination={{ pageSize: 6, hideOnSinglePage: true }}
            locale={{
              emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="点击「查询用户」加载当前租户成员" />,
            }}
          />
        </div>

        {/* Create Role & Load Permission Tree */}
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="alop-panel">
            <div className="alop-panel-head">
              <h2 className="alop-page-h2">新建业务角色</h2>
            </div>
            <div className="alop-form-stack">
              <div className="alop-inline-field">
                <label htmlFor="rbac-role-code">角色编码</label>
                <input
                  id="rbac-role-code"
                  value={roleCode}
                  onChange={(e) => setRoleCode(e.target.value)}
                  placeholder="OPS_MANAGER"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="rbac-role-name">角色名称</label>
                <input
                  id="rbac-role-name"
                  value={roleName}
                  onChange={(e) => setRoleName(e.target.value)}
                  placeholder="运营主管"
                />
              </div>
              <div className="alop-btn-row">
                <PermissionGuard code="tenant:role:manage">
                  <button
                    type="button"
                    className="alop-action-primary"
                    disabled={busy}
                    onClick={() =>
                      run(`创建角色 ${roleCode}`, () =>
                        iamRbacApi.createRole({ roleCode, roleName })
                      )
                    }
                  >
                    <Plus size={15} weight="bold" aria-hidden="true" />
                    <span>创建角色</span>
                  </button>
                </PermissionGuard>
                <PermissionGuard code="tenant:role:manage">
                  <button
                    type="button"
                    disabled={busy}
                    onClick={async () => {
                      const data = await run('加载权限树', () => iamRbacApi.getPermissions());
                      if (data) setPermissions(asArray<PermRow>(data));
                    }}
                  >
                    <ArrowClockwise size={14} aria-hidden="true" />
                    <span>加载权限树</span>
                  </button>
                </PermissionGuard>
              </div>
            </div>
          </div>

          <div className="alop-panel">
            <div className="alop-panel-head">
              <h2 className="alop-page-h2">已加载权限点 ({permissions.length})</h2>
              <Key size={16} style={{ color: 'var(--alop-ink-muted)' }} aria-hidden="true" />
            </div>
            {permissions.length === 0 ? (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="点击「加载权限树」查看可分配权限" />
            ) : (
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6, maxHeight: 200, overflowY: 'auto' }}>
                {permissions.map((p, idx) => (
                  <Tag key={String(p.id ?? p.code ?? p.permissionCode ?? idx)} color="cyan" style={{ margin: 0 }}>
                    <span className="alop-mono">{p.code || p.permissionCode || p.name}</span>
                  </Tag>
                ))}
              </div>
            )}
          </div>
        </div>
      </div>

      <PayloadInspector result={result} />
    </section>
  );
};
