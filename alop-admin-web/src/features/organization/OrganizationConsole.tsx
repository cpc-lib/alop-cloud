import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { App as AntApp, Empty, Select, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  Info,
  Plus,
  TreeStructure,
  UsersThree,
} from '@phosphor-icons/react';
import { organizationApi, type OrgUnit } from '@/api/operations';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { PayloadInspector, type OperationResult } from '@/components/PayloadInspector';
import { PermissionGuard } from '@/permissions/PermissionProvider';

interface OrgTreeRow extends OrgUnit {
  children?: OrgTreeRow[];
}

const ORG_TYPE_META: Record<string, { label: string; color: string }> = {
  COMPANY: { label: '公司', color: 'geekblue' },
  REGION: { label: '区域', color: 'blue' },
  PROJECT: { label: '项目', color: 'purple' },
  DEPARTMENT: { label: '部门', color: 'cyan' },
};

const DATA_SCOPES = [
  { code: 'ALL', label: '全租户数据' },
  { code: 'ORG_AND_SUB', label: '本部门及下级' },
  { code: 'ORG_ONLY', label: '仅本部门' },
  { code: 'TEAM', label: '管理团队责任房源' },
  { code: 'SELF', label: '仅本人负责' },
];

function buildOrgTree(rows: OrgUnit[]): OrgTreeRow[] {
  const byId = new Map<number, OrgTreeRow>();
  rows.forEach((r) => byId.set(r.id, { ...r }));
  const roots: OrgTreeRow[] = [];
  byId.forEach((node) => {
    if (node.parentId && byId.has(node.parentId)) {
      const parent = byId.get(node.parentId)!;
      if (!parent.children) parent.children = [];
      parent.children.push(node);
    } else {
      roots.push(node);
    }
  });
  return roots;
}

export const OrganizationConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const [parentId, setParentId] = useState<number | null>(null);
  const [orgCode, setOrgCode] = useState('');
  const [orgName, setOrgName] = useState('');
  const [orgType, setOrgType] = useState('DEPARTMENT');
  const [teamCode, setTeamCode] = useState('TEAM-NORTH');
  const [teamName, setTeamName] = useState('北区招商管理团队');
  const [orgs, setOrgs] = useState<OrgUnit[]>([]);
  const [expandedKeys, setExpandedKeys] = useState<React.Key[]>([]);
  const [memberCounts, setMemberCounts] = useState<Map<number, number>>(new Map());
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<OperationResult | null>(null);

  const loadOrgs = useCallback(async (silent = false) => {
    setBusy(true);
    try {
      const [data, memRes] = await Promise.all([
        organizationApi.listOrgs(),
        organizationApi.listMembershipDepartments().catch(() => []),
      ]);
      const arr = Array.isArray(data) ? data : [];
      setOrgs(arr);
      setExpandedKeys(arr.map((o) => o.id));
      const counts = new Map<number, number>();
      if (Array.isArray(memRes)) {
        memRes.forEach((m) => counts.set(m.orgId, (counts.get(m.orgId) ?? 0) + 1));
      }
      setMemberCounts(counts);
      if (!silent) message.success(`已加载 ${arr.length} 个部门/组织节点`);
    } catch (err) {
      if (!silent) {
        message.error(err instanceof Error ? err.message : '加载部门树失败');
      }
    } finally {
      setBusy(false);
    }
  }, [message]);

  useEffect(() => {
    void loadOrgs(true);
  }, [loadOrgs]);

  const treeData = useMemo(() => buildOrgTree(orgs), [orgs]);

  const parentOptions = useMemo(
    () => [
      { label: '无（作为顶级公司节点）', value: 0 },
      ...orgs.map((o) => ({
        label: `${o.orgName} (${ORG_TYPE_META[o.orgType]?.label ?? o.orgType})`,
        value: o.id,
      })),
    ],
    [orgs],
  );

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

  const columns: ColumnsType<OrgTreeRow> = [
    {
      title: '部门 / 组织名称',
      dataIndex: 'orgName',
      key: 'orgName',
      render: (v) => <strong>{v || '-'}</strong>,
    },
    {
      title: '编码',
      dataIndex: 'orgCode',
      key: 'orgCode',
      width: 140,
      render: (v) => <span className="alop-mono">{v || '-'}</span>,
    },
    {
      title: '类型',
      dataIndex: 'orgType',
      key: 'orgType',
      width: 90,
      render: (v: string) => {
        const meta = ORG_TYPE_META[v] ?? { label: v || '节点', color: 'default' };
        return <Tag color={meta.color}>{meta.label}</Tag>;
      },
    },
    {
      title: '层级',
      dataIndex: 'levelNo',
      key: 'levelNo',
      width: 70,
      render: (v) => <span className="alop-mono">L{v ?? 1}</span>,
    },
    {
      title: '人数',
      key: 'memberCount',
      width: 76,
      render: (_, row) => <Tag color="blue">{memberCounts.get(row.id) ?? 0} 人</Tag>,
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 80,
      render: (v) => <Tag color={v === 'ACTIVE' ? 'green' : 'default'}>{v === 'ACTIVE' ? '启用' : v}</Tag>,
    },
  ];

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<TreeStructure size={20} weight="duotone" />}
        title="部门架构与数据权限域"
        code="Organization & DataScope"
        description="维护多级公司 / 区域 / 项目 / 部门组织树与房源责任团队，人员在「用户与角色」中绑定所属部门，驱动行级 DataScope 过滤。"
      />

      <div className="alop-callout alop-callout-info">
        <Info size={16} aria-hidden="true" />
        <span>
          支持 5 种行级数据范围：
          {DATA_SCOPES.map((s) => (
            <Tag key={s.code} color="cyan" style={{ marginLeft: 6, marginRight: 0 }}>
              <span className="alop-mono">{s.code}</span> · {s.label}
            </Tag>
          ))}
        </span>
      </div>

      <div className="alop-split-grid">
        <div className="alop-panel">
          <div className="alop-toolbar">
            <h2 className="alop-page-h2">公司与部门树（{orgs.length}）</h2>
            <PermissionGuard code="organization:team:manage">
              <button type="button" disabled={busy} onClick={() => void loadOrgs(false)}>
                <ArrowClockwise size={14} aria-hidden="true" />
                <span>刷新部门树</span>
              </button>
            </PermissionGuard>
          </div>
          <Table<OrgTreeRow>
            size="middle"
            rowKey="id"
            loading={busy}
            columns={columns}
            dataSource={treeData}
            expandable={{
              expandedRowKeys: expandedKeys,
              onExpandedRowsChange: (keys) => setExpandedKeys([...keys]),
            }}
            pagination={false}
            locale={{
              emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无部门数据" />,
            }}
          />
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="alop-panel">
            <div className="alop-panel-head">
              <h2 className="alop-page-h2">新增部门 / 组织节点</h2>
            </div>
            <div className="alop-form-stack">
              <div className="alop-inline-field">
                <label>上级部门 / 公司</label>
                <Select
                  value={parentId ?? 0}
                  onChange={(v) => setParentId(v === 0 ? null : v)}
                  options={parentOptions}
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="org-code">部门编码</label>
                <input
                  id="org-code"
                  value={orgCode}
                  onChange={(e) => setOrgCode(e.target.value)}
                  placeholder="例如：DEPT-LEGAL"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="org-name">部门名称</label>
                <input
                  id="org-name"
                  value={orgName}
                  onChange={(e) => setOrgName(e.target.value)}
                  placeholder="例如：法务合规部"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="org-type">节点类型</label>
                <select id="org-type" value={orgType} onChange={(e) => setOrgType(e.target.value)}>
                  <option value="DEPARTMENT">部门 (DEPARTMENT)</option>
                  <option value="PROJECT">项目 (PROJECT)</option>
                  <option value="REGION">区域 (REGION)</option>
                  <option value="COMPANY">公司 (COMPANY)</option>
                </select>
              </div>
              <PermissionGuard code="organization:team:manage">
                <button
                  type="button"
                  className="alop-action-primary"
                  disabled={busy}
                  onClick={async () => {
                    if (!orgCode.trim() || !orgName.trim()) {
                      message.warning('请填写部门编码与名称');
                      return;
                    }
                    const created = await run(`创建${orgName}`, () =>
                      organizationApi.createOrg({
                        parentId,
                        orgCode: orgCode.trim(),
                        orgName: orgName.trim(),
                        orgType,
                      }),
                    );
                    if (created) {
                      setOrgCode('');
                      setOrgName('');
                      void loadOrgs(true);
                    }
                  }}
                >
                  <Plus size={15} weight="bold" aria-hidden="true" />
                  <span>新增部门 / 组织</span>
                </button>
              </PermissionGuard>
            </div>
          </div>

          <div className="alop-panel">
            <div className="alop-panel-head">
              <h2 className="alop-page-h2">新建房源管理团队</h2>
              <UsersThree size={16} style={{ color: 'var(--alop-ink-muted)' }} aria-hidden="true" />
            </div>
            <div className="alop-form-stack">
              <div className="alop-inline-field">
                <label htmlFor="team-code">团队编码</label>
                <input
                  id="team-code"
                  value={teamCode}
                  onChange={(e) => setTeamCode(e.target.value)}
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="team-name">团队名称</label>
                <input
                  id="team-name"
                  value={teamName}
                  onChange={(e) => setTeamName(e.target.value)}
                />
              </div>
              <PermissionGuard code="organization:team:manage">
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => run('创建管理团队', () => organizationApi.createTeam({ teamCode, teamName }))}
                >
                  <Plus size={15} weight="bold" aria-hidden="true" />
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
