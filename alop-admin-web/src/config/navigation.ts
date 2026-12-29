export type TabKey =
  | 'dashboard'
  | 'approval'
  | 'asset'
  | 'crm'
  | 'agreement'
  | 'sales'
  | 'finance'
  | 'payment'
  | 'invoice'
  | 'ap'
  | 'notification'
  | 'org'
  | 'rbac'
  | 'ops'
  | 'integration-file'
  | 'governance';

export interface NavItemConfig {
  key: TabKey;
  label: string;
  requiredPermissions: string[];
  description: string;
}

export interface NavGroupConfig {
  group: string;
  items: NavItemConfig[];
}

/**
 * Single source of truth for Admin sidebar menus and required permission codes.
 * A menu item is visible if the logged-in user holds ANY code in requiredPermissions.
 */
export const NAV_CONFIG: NavGroupConfig[] = [
  {
    group: '资产与招商',
    items: [
      {
        key: 'dashboard',
        label: '数据大屏',
        requiredPermissions: ['asset:view'],
        description: '房源挂牌、出租率与城市分布总览',
      },
      {
        key: 'approval',
        label: '审批中心',
        requiredPermissions: ['asset:view', 'asset:approve', 'asset:edit'],
        description: '工作流审批待办、我的请假与请假审批',
      },
      {
        key: 'asset',
        label: '资产与房源',
        requiredPermissions: ['asset:view', 'asset:edit'],
        description: '楼栋、房源单元、证照与权属管理',
      },
      {
        key: 'crm',
        label: 'CRM 与预订',
        requiredPermissions: ['crm:lead:manage', 'crm:customer:view', 'crm:customer:edit', 'reservation:create'],
        description: '线索跟进、客户建档、商机与排期锁房',
      },
      {
        key: 'agreement',
        label: '合同与履约',
        requiredPermissions: ['agreement:create', 'agreement:approve', 'agreement:sign', 'agreement:party:view'],
        description: '租赁合同起草、审批、签署、变更与退租关闭',
      },
      {
        key: 'sales',
        label: '预售与销售',
        requiredPermissions: ['agreement:create', 'asset:view'],
        description: '预售许可、认购签约、资金监管与产证过户',
      },
    ],
  },
  {
    group: '财务与结算',
    items: [
      {
        key: 'finance',
        label: '账单与核销',
        requiredPermissions: ['billing:property-fee:manage', 'reconciliation:handle'],
        description: '应收账单、收款核销与 T+1 渠道对账中心',
      },
      {
        key: 'payment',
        label: '支付与退款',
        requiredPermissions: ['payment:refund:approve', 'reconciliation:handle'],
        description: '支付流水、退款审核、提现/退押金复核与查单',
      },
      {
        key: 'invoice',
        label: '发票与税务',
        requiredPermissions: ['invoice:apply', 'invoice:red-flush', 'invoice:email:view-history', 'tax:rule:view'],
        description: '电子发票开具、红冲、邮件投递与税率规则',
      },
      {
        key: 'ap',
        label: '应付与业主',
        requiredPermissions: ['ap:supplier:view', 'ap:payable:view', 'owner:view', 'owner:settlement:calculate'],
        description: '供应商应付账款、出款审批与业主分成结算',
      },
    ],
  },
  {
    group: '组织与治理',
    items: [
      {
        key: 'notification',
        label: '通知与租户',
        requiredPermissions: ['tenant:user:manage', 'asset:approve'],
        description: '通知模板、投递记录与租户渠道配置',
      },
      {
        key: 'org',
        label: '部门与组织',
        requiredPermissions: ['organization:team:manage'],
        description: '公司/部门组织树、房源责任团队与行级数据域',
      },
      {
        key: 'rbac',
        label: '用户与角色',
        requiredPermissions: ['tenant:user:manage', 'tenant:role:manage', 'iam:user:read', 'iam:role:read'],
        description: '人员信息、角色授权与菜单权限矩阵配置',
      },
      {
        key: 'ops',
        label: '工单与检索',
        requiredPermissions: ['asset:view', 'asset:edit'],
        description: '报修工单、计费派单与全文检索诊断',
      },
      {
        key: 'integration-file',
        label: '集成与文件',
        requiredPermissions: ['platform:integration:retry', 'audit:view'],
        description: '外部集成任务重试/人工介入/审计与 RustFS 文件中心',
      },
      {
        key: 'governance',
        label: '微服务治理',
        requiredPermissions: ['audit:view', 'platform:integration:retry'],
        description: 'Nacos 服务拓扑、Dubbo 3 Triple RPC 契约与 Sentinel 动态流控观测',
      },
    ],
  },
];

export const ALL_NAV_CONFIG_ITEMS = NAV_CONFIG.flatMap((g) =>
  g.items.map((item) => ({ ...item, group: g.group })),
);
