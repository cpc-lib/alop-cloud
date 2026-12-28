import React, { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  App as AntApp,
  Button,
  Card,
  DatePicker,
  Form,
  Input,
  InputNumber,
  Modal,
  Popconfirm,
  Select,
  Space,
  Table,
  Tabs,
  Tag,
  Typography,
} from 'antd';
import {
  approveLeave,
  cancelLeave,
  completeWorkflowTask,
  createLeaveDraft,
  listAllLeaves,
  listMyLeaves,
  listPendingWorkflowTasks,
  rejectLeave,
  submitLeave,
  type HrLeaveRequestView,
  type WorkflowTaskView,
} from '@/api/approval';

const LEAVE_TYPE_LABEL: Record<string, string> = {
  ANNUAL: '年假',
  SICK: '病假',
  PERSONAL: '事假',
  COMPENSATORY: '调休',
  OTHER: '其他',
};

const LEAVE_STATUS_META: Record<string, { label: string; color: string }> = {
  DRAFT: { label: '草稿', color: 'default' },
  PENDING: { label: '审批中', color: 'processing' },
  APPROVED: { label: '已通过', color: 'success' },
  REJECTED: { label: '已驳回', color: 'error' },
  CANCELLED: { label: '已撤回', color: 'warning' },
};

const ROLE_LABEL: Record<string, string> = {
  TENANT_ADMIN: '租户管理员',
  FINANCE_AUDITOR: '财务复核员',
  FINANCE_CASHIER: '财务出纳',
  ASSET_MANAGER: '资产管家',
  OPS_MANAGER: '工程运营主管',
  APPROVER: '审批负责人',
};

const TASK_STATUS_META: Record<string, { label: string; color: string }> = {
  PENDING: { label: '待审批', color: 'processing' },
  RUNNING: { label: '审批中', color: 'processing' },
  APPROVED: { label: '已通过', color: 'success' },
  COMPLETED: { label: '已完成', color: 'success' },
  REJECTED: { label: '已驳回', color: 'error' },
};

export const ApprovalCenterConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const [tasks, setTasks] = useState<WorkflowTaskView[]>([]);
  const [tasksError, setTasksError] = useState<string | null>(null);
  const [myLeaves, setMyLeaves] = useState<HrLeaveRequestView[]>([]);
  const [allLeaves, setAllLeaves] = useState<HrLeaveRequestView[]>([]);
  const [leaveError, setLeaveError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [leaveModalOpen, setLeaveModalOpen] = useState(false);
  const [form] = Form.useForm();

  const loadAll = useCallback(async () => {
    setLoading(true);
    setTasksError(null);
    setLeaveError(null);
    const [tRes, myRes, allRes] = await Promise.allSettled([
      listPendingWorkflowTasks(),
      listMyLeaves(),
      listAllLeaves(),
    ]);
    if (tRes.status === 'fulfilled') {
      setTasks(Array.isArray(tRes.value) ? tRes.value : []);
    } else {
      setTasksError(tRes.reason?.message || '审批流服务暂未启动或无权访问');
      setTasks([]);
    }
    if (myRes.status === 'fulfilled') {
      setMyLeaves(myRes.value?.items ?? []);
    } else {
      setLeaveError(myRes.reason?.message || '请假服务暂不可用');
      setMyLeaves([]);
    }
    if (allRes.status === 'fulfilled') {
      setAllLeaves(allRes.value?.items ?? []);
    }
    setLoading(false);
  }, []);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  const handleTaskAction = async (task: WorkflowTaskView, decision: 'APPROVED' | 'REJECTED') => {
    try {
      await completeWorkflowTask(task.id, decision, decision === 'APPROVED' ? '审批通过' : '审批驳回', task.version);
      message.success(decision === 'APPROVED' ? '任务已通过' : '任务已驳回');
      await loadAll();
    } catch (err) {
      message.error((err as Error).message || '审批操作失败');
    }
  };

  const handleCreateLeave = async () => {
    try {
      const vals = await form.validateFields();
      const [start, end] = vals.range;
      await createLeaveDraft({
        leaveType: vals.leaveType,
        startTime: start.toISOString(),
        endTime: end.toISOString(),
        days: vals.days,
        reason: vals.reason,
      });
      message.success('请假草稿已创建');
      setLeaveModalOpen(false);
      form.resetFields();
      await loadAll();
    } catch (err) {
      if (err && typeof err === 'object' && 'errorFields' in err) return;
      message.error((err as Error).message || '创建请假申请失败');
    }
  };

  const handleLeaveOp = async (fn: () => Promise<unknown>, okMsg: string) => {
    try {
      await fn();
      message.success(okMsg);
      await loadAll();
    } catch (err) {
      message.error((err as Error).message || '操作失败');
    }
  };

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Card
        title="统一审批待办中心"
        extra={
          <Space>
            <Button onClick={() => setLeaveModalOpen(true)} type="primary">发起请假申请</Button>
            <Button onClick={() => void loadAll()} loading={loading}>刷新待办</Button>
          </Space>
        }
      >
        <Typography.Paragraph type="secondary" style={{ marginBottom: 12 }}>
          聚合 5 大审批流程（合同审批、员工请假、报修报价复核、大额提现双人复核、退租结算）；业务数据与审批流实例严格分离，仅传递精简路由变量。
        </Typography.Paragraph>

        <Tabs
          items={[
            {
              key: 'tasks',
              label: `工作流待办 (${tasks.length})`,
              children: (
                <>
                  {tasksError && <Alert type="warning" showIcon message={tasksError} style={{ marginBottom: 12 }} />}
                  <Table
                    rowKey="id"
                    size="small"
                    loading={loading}
                    dataSource={tasks}
                    scroll={{ x: 760 }}
                    columns={[
                      { title: '任务 ID', dataIndex: 'id', width: 120 },
                      { title: '任务名称', dataIndex: 'taskName' },
                      {
                        title: '审批角色',
                        dataIndex: 'assigneeRole',
                        width: 140,
                        render: (v: string) => ROLE_LABEL[v] ?? v,
                      },
                      {
                        title: '状态',
                        dataIndex: 'status',
                        width: 100,
                        render: (v: string) => {
                          const meta = TASK_STATUS_META[v] ?? { label: v, color: 'default' };
                          return <Tag color={meta.color}>{meta.label}</Tag>;
                        },
                      },
                      { title: '版本', dataIndex: 'version', width: 70 },
                      {
                        title: '操作',
                        width: 160,
                        fixed: 'right',
                        render: (_, row) => (
                          <Space size="small">
                            <Popconfirm title="确认通过该审批任务？" onConfirm={() => void handleTaskAction(row, 'APPROVED')}>
                              <Button type="link" size="small">通过</Button>
                            </Popconfirm>
                            <Popconfirm title="确认驳回该审批任务？" onConfirm={() => void handleTaskAction(row, 'REJECTED')}>
                              <Button type="link" danger size="small">驳回</Button>
                            </Popconfirm>
                          </Space>
                        ),
                      },
                    ]}
                  />
                </>
              ),
            },
            {
              key: 'my-leaves',
              label: `我的请假 (${myLeaves.length})`,
              children: (
                <>
                  {leaveError && <Alert type="warning" showIcon message={leaveError} style={{ marginBottom: 12 }} />}
                  <Table
                    rowKey="id"
                    size="small"
                    loading={loading}
                    dataSource={myLeaves}
                    scroll={{ x: 820 }}
                    columns={[
                      { title: '单号', dataIndex: 'requestNo', width: 160 },
                      {
                        title: '类型',
                        dataIndex: 'leaveType',
                        width: 90,
                        render: (v: string) => LEAVE_TYPE_LABEL[v] ?? v,
                      },
                      { title: '天数', dataIndex: 'days', width: 70 },
                      { title: '事由', dataIndex: 'reason', ellipsis: true },
                      {
                        title: '状态',
                        dataIndex: 'status',
                        width: 100,
                        render: (v: string) => {
                          const meta = LEAVE_STATUS_META[v] ?? { label: v, color: 'default' };
                          return <Tag color={meta.color}>{meta.label}</Tag>;
                        },
                      },
                      { title: '流程实例', dataIndex: 'workflowInstanceId', width: 160, ellipsis: true },
                      {
                        title: '操作',
                        width: 140,
                        fixed: 'right',
                        render: (_, row) => (
                          <Space size="small">
                            {row.status === 'DRAFT' && (
                              <Button type="link" size="small" onClick={() => void handleLeaveOp(() => submitLeave(row.id, row.version), '已提交审批')}>
                                提交
                              </Button>
                            )}
                            {(row.status === 'DRAFT' || row.status === 'PENDING') && (
                              <Popconfirm title="确认撤回该请假单？" onConfirm={() => void handleLeaveOp(() => cancelLeave(row.id, row.version), '已撤回')}>
                                <Button type="link" danger size="small">撤回</Button>
                              </Popconfirm>
                            )}
                          </Space>
                        ),
                      },
                    ]}
                  />
                </>
              ),
            },
            {
              key: 'leave-approvals',
              label: `请假审批管理 (${allLeaves.length})`,
              children: (
                <Table
                  rowKey="id"
                  size="small"
                  loading={loading}
                  dataSource={allLeaves}
                  scroll={{ x: 820 }}
                  columns={[
                    { title: '单号', dataIndex: 'requestNo', width: 160 },
                    { title: '申请人ID', dataIndex: 'applicantUserId', width: 100 },
                    {
                      title: '类型',
                      dataIndex: 'leaveType',
                      width: 90,
                      render: (v: string) => LEAVE_TYPE_LABEL[v] ?? v,
                    },
                    { title: '天数', dataIndex: 'days', width: 70 },
                    { title: '事由', dataIndex: 'reason', ellipsis: true },
                    {
                      title: '状态',
                      dataIndex: 'status',
                      width: 100,
                      render: (v: string) => {
                        const meta = LEAVE_STATUS_META[v] ?? { label: v, color: 'default' };
                        return <Tag color={meta.color}>{meta.label}</Tag>;
                      },
                    },
                    {
                      title: '操作',
                      width: 140,
                      fixed: 'right',
                      render: (_, row) =>
                        row.status === 'PENDING' ? (
                          <Space size="small">
                            <Popconfirm title="确认通过该请假申请？（系统禁止自审）" onConfirm={() => void handleLeaveOp(() => approveLeave(row.id, row.version), '已审批通过')}>
                              <Button type="link" size="small">通过</Button>
                            </Popconfirm>
                            <Popconfirm title="确认驳回该请假申请？" onConfirm={() => void handleLeaveOp(() => rejectLeave(row.id, row.version, '审批驳回'), '已驳回')}>
                              <Button type="link" danger size="small">驳回</Button>
                            </Popconfirm>
                          </Space>
                        ) : null,
                    },
                  ]}
                />
              ),
            },
          ]}
        />
      </Card>

      <Modal
        title="发起员工请假申请"
        open={leaveModalOpen}
        onOk={() => void handleCreateLeave()}
        onCancel={() => setLeaveModalOpen(false)}
        okText="保存草稿"
        cancelText="取消"
      >
        <Form form={form} layout="vertical" initialValues={{ leaveType: 'ANNUAL', days: 1 }}>
          <Form.Item name="leaveType" label="请假类型" rules={[{ required: true }]}>
            <Select
              options={[
                { value: 'ANNUAL', label: '年假' },
                { value: 'SICK', label: '病假' },
                { value: 'PERSONAL', label: '事假' },
                { value: 'COMPENSATORY', label: '调休' },
                { value: 'OTHER', label: '其他' },
              ]}
            />
          </Form.Item>
          <Form.Item name="range" label="起止时间" rules={[{ required: true, message: '请选择起止时间' }]}>
            <DatePicker.RangePicker showTime style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="days" label="请假天数" rules={[{ required: true }]}>
            <InputNumber min={0.5} max={90} step={0.5} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="reason" label="请假事由" rules={[{ required: true, message: '请输入请假事由' }]}>
            <Input.TextArea rows={3} maxLength={500} showCount />
          </Form.Item>
        </Form>
      </Modal>
    </Space>
  );
};
