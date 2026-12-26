import React, { useState } from 'react';
import { App as AntApp, Empty, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  Info,
  Plus,
  TreeStructure,
  UsersThree,
} from '@phosphor-icons/react';
import { organizationApi } from '@/api/operations';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { PayloadInspector, type OperationResult } from '@/components/PayloadInspector';
import { PermissionGuard } from '@/permissions/PermissionProvider';

interface OrgRow {
  id?: number | string;
  orgId?: number | string;
  orgCode?: string;
  orgName?: string;
  orgType?: string;
  parentId?: number | string | null;
}

const DATA_SCOPES = [
  { code: 'ALL', label: '全租户数据' },
  { code: 'ORG_AND_SUB', label: '本组织及下级' },
  { code: 'ORG_ONLY', label: '仅本组织' },
  { code: 'TEAM', label: '管理团队责任房源' },
  { code: 'SELF', label: '仅本人负责' },
];

export const OrganizationConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const [orgCode, setOrgCode] = useState('HQ');
  const [orgName, setOrgName] = useState('总部运营中心');
  const [orgType, setOrgType] = useState('COMPANY');
  const [teamCode, setTeamCode] = useState('TEAM-NORTH');
  const [teamName, setTeamName] = useState('北区招商管理团队');
  const [orgs, setOrgs] = useState<OrgRow[]>([]);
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

  const handleLoadOrgs = async () => {
    const data = await run('加载组织架构树', () => organizationApi.listOrgs());
    const arr = Array.isArray(data)
      ? data
      : Array.isArray((data as { items?: unknown[] })?.items)
        ? (data as { items: unknown[] }).items
        : [];
    setOrgs(arr as OrgRow[]);
  };

  const columns: ColumnsType<OrgRow> = [
    {
      title: '组织编码',
      dataIndex: 'orgCode',
      key: 'orgCode',
      render: (v) => <span className="alop-mono" style={{ fontWeight: 600 }}>{v || '-'}</span>,
    },
    {
      title: '组织名称',
      dataIndex: 'orgName',
      key: 'orgName',
      render: (v) => <strong>{v || '-'}</strong>,
    },
    {
      title: '节点类型',
      dataIndex: 'orgType',
      key: 'orgType',
      width: 120,
      render: (v) => <Tag color="cyan">{v || 'COMPANY'}</Tag>,
    },
    {
      title: '上级节点',
      dataIndex: 'parentId',
      key: 'parentId',
      width: 100,
      render: (v) => <span className="alop-mono">{v ? `#${v}` : '根节点'}</span>,
    },
  ];

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<TreeStructure size={20} weight="duotone" />}
        title="组织架构与数据权限域"
        code="Organization & DataScope"
        description="维护多级公司/区域/项目组织树、房源责任管理团队，驱动 5 种行级 DataScope 自动过滤。"
      />

      <div className="alop-callout alop-callout-info">
        <Info size={16} aria-hidden="true" />
        <div style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: 6 }}>
          <strong>支持的 5 级数据域过滤：</strong>
          {DATA_SCOPES.map((s) => (
            <Tag key={s.code} color="blue" style={{ margin: 0 }}>
              {s.label} ({s.code})
            </Tag>
          ))}
        </div>
      </div>

      <div className="alop-split-grid">
        {/* Org Tree Table */}
        <div className="alop-panel">
          <div className="alop-toolbar">
            <h2 className="alop-page-h2">组织单元台账</h2>
            <PermissionGuard code="organization:team:manage">
              <button type="button" onClick={handleLoadOrgs} disabled={busy}>
                <ArrowClockwise size={14} aria-hidden="true" />
                <span>加载组织树</span>
              </button>
            </PermissionGuard>
          </div>
          <Table<OrgRow>
            size="middle"
            rowKey={(r, i) => String(r.id ?? r.orgId ?? r.orgCode ?? i)}
            columns={columns}
            dataSource={orgs}
            pagination={{ pageSize: 6, hideOnSinglePage: true }}
            locale={{
              emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="点击「加载组织树」查看当前租户组织架构" />,
            }}
          />
        </div>

        {/* Create Org & Team */}
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="alop-panel">
            <div className="alop-panel-head">
              <h2 className="alop-page-h2">新建组织单元</h2>
            </div>
            <div className="alop-form-stack">
              <div className="alop-form-row-2">
                <div className="alop-inline-field">
                  <label htmlFor="org-code">组织编码</label>
                  <input id="org-code" value={orgCode} onChange={(e) => setOrgCode(e.target.value)} />
                </div>
                <div className="alop-inline-field">
                  <label htmlFor="org-type">组织类型</label>
                  <select id="org-type" value={orgType} onChange={(e) => setOrgType(e.target.value)}>
                    <option value="COMPANY">公司 (COMPANY)</option>
                    <option value="REGION">区域 (REGION)</option>
                    <option value="DEPARTMENT">部门 (DEPARTMENT)</option>
                    <option value="PROJECT">项目部 (PROJECT)</option>
                  </select>
                </div>
              </div>
              <div className="alop-inline-field">
                <label htmlFor="org-name">组织名称</label>
                <input id="org-name" value={orgName} onChange={(e) => setOrgName(e.target.value)} />
              </div>
              <PermissionGuard code="organization:team:manage">
                <button
                  type="button"
                  className="alop-action-primary"
                  disabled={busy}
                  onClick={async () => {
                    await run('创建组织单元', () =>
                      organizationApi.createOrg({ orgCode, orgName, orgType })
                    );
                    handleLoadOrgs();
                  }}
                >
                  <Plus size={15} weight="bold" aria-hidden="true" />
                  <span>创建组织单元</span>
                </button>
              </PermissionGuard>
            </div>
          </div>

          <div className="alop-panel">
            <div className="alop-panel-head">
              <h2 className="alop-page-h2">新建房源管理团队</h2>
            </div>
            <div className="alop-form-stack">
              <div className="alop-form-row-2">
                <div className="alop-inline-field">
                  <label htmlFor="team-code">团队编码</label>
                  <input id="team-code" value={teamCode} onChange={(e) => setTeamCode(e.target.value)} />
                </div>
                <div className="alop-inline-field">
                  <label htmlFor="team-name">团队名称</label>
                  <input id="team-name" value={teamName} onChange={(e) => setTeamName(e.target.value)} />
                </div>
              </div>
              <PermissionGuard code="organization:team:manage">
                <button
                  type="button"
                  disabled={busy}
                  onClick={() =>
                    run('创建管理团队', () => organizationApi.createTeam({ teamCode, teamName }))
                  }
                >
                  <UsersThree size={15} aria-hidden="true" />
                  <span>创建管理团队</span>
                </button>
              </PermissionGuard>
            </div>
          </div>
        </div>
      </div>

      <PayloadInspector result={result} />
    </section>
  );
};
