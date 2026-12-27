import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  App as AntApp,
  Button,
  Checkbox,
  Divider,
  Empty,
  Form,
  Input,
  Modal,
  Select,
  Space,
  Table,
  Tabs,
  Tag,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  Key,
  ListChecks,
  PencilSimple,
  Plus,
  Prohibit,
  ShieldCheck,
  Users,
} from '@phosphor-icons/react';
import {
  iamRbacApi,
  type PermissionNode,
  type RoleRecord,
  type TenantUserView,
} from '@/api/iam';
import {
  organizationApi,
  type MembershipDepartmentView,
  type OrgUnit,
} from '@/api/operations';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { ALL_NAV_CONFIG_ITEMS } from '@/config/navigation';
import { PermissionGuard, usePermissions } from '@/permissions/PermissionProvider';

const MODULE_LABELS: Record<string, string> = {
  asset: '资产与房源',
  agreement: '合同与履约',
  billing: '账单计费',
  tax: '税务规则',
  organization: '组织架构',
  iam: '用户与权限',
  crm: 'CRM 招商',
  reconciliation: '渠道对账',
  payment: '支付与退款',
  ap: '应付账款',
  owner: '业主结算',
  invoice: '电子发票',
};

const RISK_META: Record<number, { label: string; color: string }> = {
  1: { label: '常规 (L1)', color: 'default' },
  2: { label: '业务 (L2)', color: 'blue' },
  3: { label: '敏感 (L3)', color: 'orange' },
  4: { label: '高危 (L4)', color: 'red' },
};

function asArray<T>(data: unknown): T[] {
  if (Array.isArray(data)) return data as T[];
  if (data && typeof data === 'object' && Array.isArray((data as { items?: unknown[] }).items)) {
    return (data as { items: T[] }).items;
  }
  return [];
}

export const RbacConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const { permissions: myPermissions, hasAnyPermission } = usePermissions();

  const [users, setUsers] = useState<TenantUserView[]>([]);
  const [roles, setRoles] = useState<RoleRecord[]>([]);
  const [orgs, setOrgs] = useState<OrgUnit[]>([]);
  const [memDepts, setMemDepts] = useState<MembershipDepartmentView[]>([]);
  const [permTree, setPermTree] = useState<PermissionNode[]>([]);
  const [loading, setLoading] = useState(false);
  const [keyword, setKeyword] = useState('');
  const [orgFilter, setOrgFilter] = useState<number | null>(null);

  // Multi-department assignment modal
  const [deptTarget, setDeptTarget] = useState<TenantUserView | null>(null);
  const [primaryOrgId, setPrimaryOrgId] = useState<number | null>(null);
  const [secondaryOrgIds, setSecondaryOrgIds] = useState<number[]>([]);

  // Create User Modal
  const [createUserOpen, setCreateUserOpen] = useState(false);
  const [createUserForm] = Form.useForm();

  // Edit User Modal
  const [editUserTarget, setEditUserTarget] = useState<TenantUserView | null>(null);
  const [editUserForm] = Form.useForm();

  // Disable User Modal
  const [disableTarget, setDisableTarget] = useState<TenantUserView | null>(null);
  const [disableReason, setDisableReason] = useState('');

  // Create / Edit Role Modal
  const [roleModalOpen, setRoleModalOpen] = useState(false);
  const [editRoleTarget, setEditRoleTarget] = useState<RoleRecord | null>(null);
  const [selectedPermIds, setSelectedPermIds] = useState<number[]>([]);
  const [roleForm] = Form.useForm();

  const loadAll = useCallback(async (searchKw?: string) => {
    setLoading(true);
    const [uRes, rRes, pRes, oRes, mdRes] = await Promise.allSettled([
      iamRbacApi.listUsers(1, 50, searchKw),
      iamRbacApi.listRoles(),
      iamRbacApi.getPermissions(),
      organizationApi.listOrgs(),
      organizationApi.listMembershipDepartments(),
    ]);
    if (uRes.status === 'fulfilled') setUsers(asArray<TenantUserView>(uRes.value));
    if (rRes.status === 'fulfilled') setRoles(asArray<RoleRecord>(rRes.value));
    if (pRes.status === 'fulfilled') setPermTree(asArray<PermissionNode>(pRes.value));
    if (oRes.status === 'fulfilled') setOrgs(asArray<OrgUnit>(oRes.value));
    if (mdRes.status === 'fulfilled') setMemDepts(asArray<MembershipDepartmentView>(mdRes.value));
    setLoading(false);
  }, []);

  const deptsByMembership = useMemo(() => {
    const map = new Map<number, MembershipDepartmentView[]>();
    memDepts.forEach((d) => {
      const list = map.get(d.membershipId) ?? [];
      list.push(d);
      map.set(d.membershipId, list);
    });
    return map;
  }, [memDepts]);

  const orgNameMap = useMemo(() => {
    const m = new Map<number, string>();
    orgs.forEach((o) => m.set(o.id, o.orgName));
    return m;
  }, [orgs]);

  const orgOptions = useMemo(
    () => orgs.map((o) => ({ label: `${o.orgName} (${o.orgCode})`, value: o.id })),
    [orgs],
  );

  const filteredUsers = useMemo(() => {
    if (!orgFilter) return users;
    return users.filter((u) => {
      if (u.primaryOrgId === orgFilter) return true;
      const rels = deptsByMembership.get(u.membershipId) ?? [];
      return rels.some((r) => r.orgId === orgFilter);
    });
  }, [users, orgFilter, deptsByMembership]);

  const openDeptModal = (row: TenantUserView) => {
    const rels = deptsByMembership.get(row.membershipId) ?? [];
    const primary = rels.find((r) => r.isPrimary)?.orgId ?? row.primaryOrgId ?? null;
    const secondary = rels
      .filter((r) => !r.isPrimary && r.orgId !== primary)
      .map((r) => r.orgId);
    setPrimaryOrgId(primary);
    setSecondaryOrgIds(secondary);
    setDeptTarget(row);
  };

  const handleSaveDepts = async () => {
    if (!deptTarget) return;
    const departments = [
      ...(primaryOrgId ? [{ orgId: primaryOrgId, isPrimary: true }] : []),
      ...secondaryOrgIds
        .filter((id) => id !== primaryOrgId)
        .map((orgId) => ({ orgId, isPrimary: false })),
    ];
    try {
      await organizationApi.replaceMembershipDepartments(deptTarget.membershipId, departments);
      message.success(`已更新 ${deptTarget.displayName} 的所属与兼职部门`);
      setDeptTarget(null);
      void loadAll(keyword);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '更新部门失败');
    }
  };

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  const totalPermCount = useMemo(
    () => permTree.reduce((sum, node) => sum + (node.children?.length ?? 0), 0),
    [permTree],
  );

  const roleOptions = useMemo(
    () => roles.map((r) => ({ label: `${r.roleName} (${r.roleCode})`, value: r.roleId })),
    [roles],
  );

  const handleCreateUser = async () => {
    const vals = await createUserForm.validateFields();
    try {
      await iamRbacApi.createUser({
        username: vals.username,
        displayName: vals.displayName,
        initialPassword: vals.initialPassword,
        roleIds: vals.roleIds ?? [],
        organizationUnitId: vals.organizationUnitId ?? undefined,
      });
      message.success(`已新增人员 ${vals.displayName}`);
      setCreateUserOpen(false);
      createUserForm.resetFields();
      void loadAll(keyword);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '新增人员失败');
    }
  };

  const handleUpdateUser = async () => {
    if (!editUserTarget) return;
    const vals = await editUserForm.validateFields();
    try {
      await iamRbacApi.updateUser(editUserTarget.userId, {
        displayName: vals.displayName,
        status: vals.status,
        roleIds: vals.roleIds,
        version: editUserTarget.version,
      });
      message.success(`已更新人员 ${vals.displayName}`);
      setEditUserTarget(null);
      void loadAll(keyword);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '更新人员失败');
    }
  };

  const handleDisableUser = async () => {
    if (!disableTarget || !disableReason.trim()) {
      message.warning('请填写停用原因');
      return;
    }
    try {
      await iamRbacApi.disableUser(disableTarget.userId, {
        reason: disableReason.trim(),
        version: disableTarget.version,
      });
      message.success(`已停用人员 ${disableTarget.displayName}`);
      setDisableTarget(null);
      setDisableReason('');
      void loadAll(keyword);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '停用人员失败');
    }
  };

  const openCreateRole = () => {
    setEditRoleTarget(null);
    setSelectedPermIds([]);
    roleForm.resetFields();
    setRoleModalOpen(true);
  };

  const openEditRole = (role: RoleRecord) => {
    setEditRoleTarget(role);
    setSelectedPermIds([]);
    roleForm.setFieldsValue({ roleCode: role.roleCode, roleName: role.roleName, status: role.status });
    setRoleModalOpen(true);
  };

  const handleSaveRole = async () => {
    const vals = await roleForm.validateFields();
    try {
      if (editRoleTarget) {
        await iamRbacApi.updateRole(editRoleTarget.roleId, {
          roleName: vals.roleName,
          status: vals.status ?? 'ACTIVE',
          permissionIds: selectedPermIds.length > 0 ? selectedPermIds : undefined,
        });
        message.success(`已更新角色 ${vals.roleName}`);
      } else {
        await iamRbacApi.createRole({
          roleCode: vals.roleCode,
          roleName: vals.roleName,
          permissionIds: selectedPermIds,
        });
        message.success(`已创建角色 ${vals.roleName}`);
      }
      setRoleModalOpen(false);
      void loadAll(keyword);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '保存角色失败');
    }
  };

  const togglePerm = (id: number, checked: boolean) => {
    setSelectedPermIds((prev) => (checked ? Array.from(new Set([...prev, id])) : prev.filter((x) => x !== id)));
  };

  const toggleModulePerms = (node: PermissionNode, checked: boolean) => {
    const ids = (node.children ?? []).map((c) => c.permissionId);
    setSelectedPermIds((prev) =>
      checked ? Array.from(new Set([...prev, ...ids])) : prev.filter((x) => !ids.includes(x)),
    );
  };

  const userCols: ColumnsType<TenantUserView> = [
    {
      title: '用户 ID',
      dataIndex: 'userId',
      width: 90,
      render: (v) => <span className="alop-mono">#{v}</span>,
    },
    {
      title: '登录账号',
      dataIndex: 'username',
      render: (v) => <span className="alop-mono" style={{ fontWeight: 600 }}>{v}</span>,
    },
    { title: '人员姓名', dataIndex: 'displayName' },
    {
      title: '所属部门（主 / 兼职）',
      key: 'departments',
      width: 220,
      render: (_, row) => {
        const rels = deptsByMembership.get(row.membershipId) ?? [];
        if (rels.length === 0) {
          return row.primaryOrgId ? (
            <Tag color="geekblue">{orgNameMap.get(row.primaryOrgId) ?? `部门 #${row.primaryOrgId}`}</Tag>
          ) : (
            <Tag color="default">外部/未分配</Tag>
          );
        }
        return (
          <Space size={4} wrap>
            {rels.map((r) => (
              <Tag key={r.orgId} color={r.isPrimary ? 'geekblue' : 'cyan'} style={{ margin: 0 }}>
                {r.isPrimary ? '主·' : '兼·'}
                {orgNameMap.get(r.orgId) ?? `#${r.orgId}`}
              </Tag>
            ))}
          </Space>
        );
      },
    },
    {
      title: '成员 ID',
      dataIndex: 'membershipId',
      width: 100,
      render: (v) => <span className="alop-mono">#{v}</span>,
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 90,
      render: (v) => (
        <Tag color={v === 'ACTIVE' ? 'green' : 'default'}>{v === 'ACTIVE' ? '启用' : v}</Tag>
      ),
    },
    {
      title: '版本',
      dataIndex: 'version',
      width: 70,
      render: (v) => <span className="alop-mono">v{v}</span>,
    },
    {
      title: '操作',
      key: 'actions',
      width: 220,
      render: (_, row) => (
        <Space size={2}>
          <PermissionGuard code="organization:team:manage">
            <Button size="small" type="link" onClick={() => openDeptModal(row)}>
              部门
            </Button>
          </PermissionGuard>
          <PermissionGuard code="tenant:user:manage">
            <Button
              size="small"
              type="link"
              icon={<PencilSimple size={13} />}
              onClick={() => {
                setEditUserTarget(row);
                editUserForm.setFieldsValue({
                  displayName: row.displayName,
                  status: row.status,
                  roleIds: undefined,
                });
              }}
            >
              编辑
            </Button>
          </PermissionGuard>
          {row.status === 'ACTIVE' && (
            <PermissionGuard code="tenant:user:manage">
              <Button
                size="small"
                type="link"
                danger
                icon={<Prohibit size={13} />}
                onClick={() => {
                  setDisableTarget(row);
                  setDisableReason('');
                }}
              >
                停用
              </Button>
            </PermissionGuard>
          )}
        </Space>
      ),
    },
  ];

  const roleCols: ColumnsType<RoleRecord> = [
    { title: '角色 ID', dataIndex: 'roleId', width: 90, render: (v) => <span className="alop-mono">#{v}</span> },
    {
      title: '角色编码',
      dataIndex: 'roleCode',
      render: (v) => <span className="alop-mono" style={{ fontWeight: 600 }}>{v}</span>,
    },
    { title: '角色名称', dataIndex: 'roleName' },
    {
      title: '风险等级',
      dataIndex: 'riskLevel',
      width: 110,
      render: (v: number) => {
        const meta = RISK_META[v] ?? { label: `L${v}`, color: 'default' };
        return <Tag color={meta.color}>{meta.label}</Tag>;
      },
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 90,
      render: (v) => <Tag color={v === 'ACTIVE' ? 'green' : 'default'}>{v === 'ACTIVE' ? '启用' : v}</Tag>,
    },
    {
      title: '操作',
      key: 'actions',
      width: 130,
      render: (_, row) => (
        <PermissionGuard code="tenant:role:manage">
          <Button size="small" type="link" icon={<Key size={13} />} onClick={() => openEditRole(row)}>
            配置权限
          </Button>
        </PermissionGuard>
      ),
    },
  ];

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<ShieldCheck size={20} weight="duotone" />}
        title="人员、菜单与权限中心"
        code="IAM & RBAC"
        description="统一管理租户人员账号、角色授权与功能权限点，左侧业务菜单严格按当前登录账号的权限码动态过滤。"
      />

      <div className="alop-panel">
        <Tabs
          defaultActiveKey="users"
          tabBarExtraContent={
            <Button
              size="small"
              icon={<ArrowClockwise size={14} />}
              loading={loading}
              onClick={() => void loadAll(keyword)}
            >
              刷新全部
            </Button>
          }
          items={[
            {
              key: 'users',
              label: (
                <Space size={6}>
                  <Users size={14} />
                  <span>人员信息 ({users.length})</span>
                </Space>
              ),
              children: (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                  <div className="alop-toolbar">
                    <Space size={8} wrap>
                      <Input.Search
                        allowClear
                        placeholder="按账号或姓名搜索"
                        style={{ maxWidth: 240 }}
                        value={keyword}
                        onChange={(e) => setKeyword(e.target.value)}
                        onSearch={(val) => void loadAll(val)}
                      />
                      <Select
                        allowClear
                        placeholder="按部门筛选"
                        style={{ width: 190 }}
                        value={orgFilter ?? undefined}
                        onChange={(v) => setOrgFilter(v ?? null)}
                        options={orgOptions}
                      />
                    </Space>
                    <PermissionGuard code="tenant:user:manage">
                      <Button
                        type="primary"
                        icon={<Plus size={14} weight="bold" />}
                        onClick={() => setCreateUserOpen(true)}
                      >
                        新增人员
                      </Button>
                    </PermissionGuard>
                  </div>
                  <Table<TenantUserView>
                    size="middle"
                    rowKey="userId"
                    loading={loading}
                    columns={userCols}
                    dataSource={filteredUsers}
                    pagination={{ pageSize: 10, hideOnSinglePage: true }}
                    locale={{ emptyText: <Empty description="暂无租户人员数据" /> }}
                  />
                </div>
              ),
            },
            {
              key: 'roles',
              label: (
                <Space size={6}>
                  <ShieldCheck size={14} />
                  <span>角色与授权 ({roles.length})</span>
                </Space>
              ),
              children: (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                  <div className="alop-toolbar">
                    <span style={{ color: 'var(--alop-ink-muted)', fontSize: 13 }}>
                      共 {roles.length} 个业务角色 · 系统内置 {totalPermCount} 个原子权限点
                    </span>
                    <PermissionGuard code="tenant:role:manage">
                      <Button type="primary" icon={<Plus size={14} weight="bold" />} onClick={openCreateRole}>
                        新建角色
                      </Button>
                    </PermissionGuard>
                  </div>
                  <Table<RoleRecord>
                    size="middle"
                    rowKey="roleId"
                    loading={loading}
                    columns={roleCols}
                    dataSource={roles}
                    pagination={{ pageSize: 10, hideOnSinglePage: true }}
                    locale={{ emptyText: <Empty description="暂无角色数据" /> }}
                  />
                </div>
              ),
            },
            {
              key: 'menus',
              label: (
                <Space size={6}>
                  <ListChecks size={14} />
                  <span>菜单与权限矩阵 ({ALL_NAV_CONFIG_ITEMS.length})</span>
                </Space>
              ),
              children: (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
                  <Table
                    size="small"
                    rowKey="key"
                    pagination={false}
                    dataSource={ALL_NAV_CONFIG_ITEMS}
                    columns={[
                      { title: '菜单分组', dataIndex: 'group', width: 110 },
                      { title: '菜单名称', dataIndex: 'label', width: 130, render: (v) => <strong>{v}</strong> },
                      { title: '功能说明', dataIndex: 'description' },
                      {
                        title: '所需权限码（满足任一即可见）',
                        dataIndex: 'requiredPermissions',
                        render: (codes: string[]) => (
                          <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4 }}>
                            {codes.map((c) => (
                              <Tag key={c} color={myPermissions.has(c) ? 'cyan' : 'default'} style={{ margin: 0 }}>
                                <span className="alop-mono">{c}</span>
                              </Tag>
                            ))}
                          </div>
                        ),
                      },
                      {
                        title: '当前账号',
                        key: 'access',
                        width: 90,
                        render: (_, row) =>
                          hasAnyPermission(row.requiredPermissions) ? (
                            <Tag color="green">可见</Tag>
                          ) : (
                            <Tag>已隐藏</Tag>
                          ),
                      },
                    ]}
                  />

                  <Divider style={{ margin: '4px 0' }}>系统权限树（按业务模块分组 · 共 {totalPermCount} 项）</Divider>

                  <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(280px, 1fr))', gap: 12 }}>
                    {permTree.map((mod) => (
                      <div
                        key={mod.permissionCode}
                        style={{
                          border: '1px solid var(--alop-border, #e5e7eb)',
                          borderRadius: 8,
                          padding: 12,
                        }}
                      >
                        <div style={{ fontWeight: 600, marginBottom: 8 }}>
                          {MODULE_LABELS[mod.permissionCode] ?? mod.name}
                          <span className="alop-mono" style={{ marginLeft: 6, fontSize: 12, color: 'var(--alop-ink-muted)' }}>
                            ({mod.children?.length ?? 0})
                          </span>
                        </div>
                        <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6 }}>
                          {(mod.children ?? []).map((p) => (
                            <Tag
                              key={p.permissionId}
                              color={myPermissions.has(p.permissionCode) ? 'blue' : 'default'}
                              style={{ margin: 0 }}
                            >
                              <span className="alop-mono">{p.permissionCode}</span>
                            </Tag>
                          ))}
                        </div>
                      </div>
                    ))}
                  </div>
                </div>
              ),
            },
          ]}
        />
      </div>

      {/* Create User Modal */}
      <Modal
        title="新增租户人员"
        open={createUserOpen}
        onCancel={() => setCreateUserOpen(false)}
        onOk={() => void handleCreateUser()}
        okText="创建"
      >
        <Form form={createUserForm} layout="vertical">
          <Form.Item name="username" label="登录账号" rules={[{ required: true, min: 3, max: 64 }]}>
            <Input placeholder="例如：zhangsan" />
          </Form.Item>
          <Form.Item name="displayName" label="人员姓名" rules={[{ required: true }]}>
            <Input placeholder="例如：张三（租赁运营）" />
          </Form.Item>
          <Form.Item
            name="initialPassword"
            label="初始密码"
            rules={[{ required: true, min: 8, message: '密码至少 8 位且包含大小写/数字/符号' }]}
          >
            <Input.Password placeholder="例如：DemoPass#2026" />
          </Form.Item>
          <Form.Item name="organizationUnitId" label="所属部门">
            <Select allowClear placeholder="选择所属部门" options={orgOptions} />
          </Form.Item>
          <Form.Item name="roleIds" label="分配角色">
            <Select mode="multiple" placeholder="选择角色" options={roleOptions} />
          </Form.Item>
        </Form>
      </Modal>

      {/* Edit User Modal */}
      <Modal
        title={`编辑人员 · ${editUserTarget?.username ?? ''}`}
        open={!!editUserTarget}
        onCancel={() => setEditUserTarget(null)}
        onOk={() => void handleUpdateUser()}
        okText="保存"
      >
        <Form form={editUserForm} layout="vertical">
          <Form.Item name="displayName" label="人员姓名" rules={[{ required: true }]}>
            <Input />
          </Form.Item>
          <Form.Item name="status" label="账号状态">
            <Select
              options={[
                { label: '启用 (ACTIVE)', value: 'ACTIVE' },
                { label: '停用 (DISABLED)', value: 'DISABLED' },
              ]}
            />
          </Form.Item>
          <Form.Item
            name="roleIds"
            label="重新分配角色（留空则保持原角色不变）"
          >
            <Select mode="multiple" allowClear placeholder="选择新角色列表" options={roleOptions} />
          </Form.Item>
        </Form>
      </Modal>

      {/* Multi-Department Assignment Modal */}
      <Modal
        title={`分配部门（主 / 兼职）· ${deptTarget?.displayName ?? ''}`}
        open={!!deptTarget}
        onCancel={() => setDeptTarget(null)}
        onOk={() => void handleSaveDepts()}
        okText="保存部门关系"
      >
        <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          <div className="alop-inline-field">
            <label>主部门（唯一归属，用于汇报与 DataScope）</label>
            <Select
              allowClear
              placeholder="选择主部门"
              value={primaryOrgId ?? undefined}
              onChange={(v) => setPrimaryOrgId(v ?? null)}
              options={orgOptions}
            />
          </div>
          <div className="alop-inline-field">
            <label>兼职 / 副部门（支持多选）</label>
            <Select
              mode="multiple"
              allowClear
              placeholder="选择兼职部门"
              value={secondaryOrgIds}
              onChange={(vals) => setSecondaryOrgIds(vals)}
              options={orgOptions.filter((o) => o.value !== primaryOrgId)}
            />
          </div>
        </div>
      </Modal>

      {/* Disable User Modal */}
      <Modal
        title={`停用人员 · ${disableTarget?.displayName ?? ''}`}
        open={!!disableTarget}
        onCancel={() => setDisableTarget(null)}
        onOk={() => void handleDisableUser()}
        okText="确认停用"
        okButtonProps={{ danger: true }}
      >
        <Input.TextArea
          rows={3}
          placeholder="请输入停用原因（写入审计日志）"
          value={disableReason}
          onChange={(e) => setDisableReason(e.target.value)}
        />
      </Modal>

      {/* Create / Edit Role Modal */}
      <Modal
        title={editRoleTarget ? `配置角色权限 · ${editRoleTarget.roleName}` : '新建业务角色'}
        open={roleModalOpen}
        width={680}
        onCancel={() => setRoleModalOpen(false)}
        onOk={() => void handleSaveRole()}
        okText="保存"
      >
        <Form form={roleForm} layout="vertical">
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 12 }}>
            <Form.Item name="roleCode" label="角色编码" rules={[{ required: true }]}>
              <Input disabled={!!editRoleTarget} placeholder="例如：OPS_MANAGER" />
            </Form.Item>
            <Form.Item name="roleName" label="角色名称" rules={[{ required: true }]}>
              <Input placeholder="例如：运营主管" />
            </Form.Item>
          </div>
          {editRoleTarget && (
            <Form.Item name="status" label="角色状态">
              <Select
                options={[
                  { label: '启用 (ACTIVE)', value: 'ACTIVE' },
                  { label: '停用 (DISABLED)', value: 'DISABLED' },
                ]}
              />
            </Form.Item>
          )}
        </Form>

        <Divider style={{ margin: '8px 0 12px' }}>
          勾选权限点（{editRoleTarget ? '未勾选则保持原权限；勾选后覆盖更新' : `已选 ${selectedPermIds.length} 项`}）
        </Divider>
        <div style={{ maxHeight: 320, overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: 10 }}>
          {permTree.map((mod) => {
            const children = mod.children ?? [];
            const allChecked = children.length > 0 && children.every((c) => selectedPermIds.includes(c.permissionId));
            const someChecked = children.some((c) => selectedPermIds.includes(c.permissionId));
            return (
              <div
                key={mod.permissionCode}
                style={{ border: '1px solid var(--alop-border, #e5e7eb)', borderRadius: 6, padding: '8px 12px' }}
              >
                <Checkbox
                  checked={allChecked}
                  indeterminate={someChecked && !allChecked}
                  onChange={(e) => toggleModulePerms(mod, e.target.checked)}
                >
                  <strong>{MODULE_LABELS[mod.permissionCode] ?? mod.name}</strong>
                </Checkbox>
                <div style={{ marginTop: 6, display: 'flex', flexWrap: 'wrap', gap: 8 }}>
                  {children.map((p) => (
                    <Checkbox
                      key={p.permissionId}
                      checked={selectedPermIds.includes(p.permissionId)}
                      onChange={(e) => togglePerm(p.permissionId, e.target.checked)}
                    >
                      <span className="alop-mono" style={{ fontSize: 12 }}>{p.permissionCode}</span>
                    </Checkbox>
                  ))}
                </div>
              </div>
            );
          })}
        </div>
      </Modal>
    </section>
  );
};
