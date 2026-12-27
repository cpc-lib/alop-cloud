import React, { useCallback, useEffect, useState } from 'react';
import { App as AntApp, Empty, Select, Space, Table, Tabs, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  CheckCircle,
  CloudArrowUp,
  DownloadSimple,
  FilePlus,
  HardDrives,
  LinkSimple,
  PlugsConnected,
  ShieldCheck,
  WarningCircle,
  XCircle,
} from '@phosphor-icons/react';
import {
  fileCenterApi,
  integrationApi,
  type AuditLogRecord,
  type FileBindingRecord,
  type IntegrationTaskRecord,
} from '@/api/integrationFile';
import { ConsoleHeader } from '@/components/ConsoleHeader';
import { PayloadInspector, type OperationResult } from '@/components/PayloadInspector';
import { PermissionGuard } from '@/permissions/PermissionProvider';

const TASK_STATUS_META: Record<string, { label: string; color: string }> = {
  PENDING: { label: '待执行', color: 'default' },
  RETRYING: { label: '重试中', color: 'processing' },
  FAILED: { label: '失败', color: 'error' },
  MANUAL_REQUIRED: { label: '待人工介入', color: 'warning' },
  RESOLVED: { label: '已解决', color: 'success' },
  CANCELLED: { label: '已取消', color: 'default' },
};

export const IntegrationFileConsole: React.FC = () => {
  const { message } = AntApp.useApp();
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<OperationResult | null>(null);

  // Integration tab state
  const [statusFilter, setStatusFilter] = useState<string>('');
  const [tasks, setTasks] = useState<IntegrationTaskRecord[]>([]);
  const [auditType, setAuditType] = useState('INVOICE');
  const [auditId, setAuditId] = useState('980501');
  const [audits, setAudits] = useState<AuditLogRecord[]>([]);
  const [exportType, setExportType] = useState('BILL_LEDGER_CSV');

  // File center tab state
  const [bucket, setBucket] = useState('alop-assets');
  const [fileName, setFileName] = useState('property-cert-demo.pdf');
  const [contentType, setContentType] = useState('application/pdf');
  const [sizeBytes, setSizeBytes] = useState('204800');
  const [activeFileId, setActiveFileId] = useState('');
  const [activeFileVersion, setActiveFileVersion] = useState('0');
  const [bindType, setBindType] = useState('ASSET');
  const [bindId, setBindId] = useState('101');
  const [bindTag, setBindTag] = useState('CERTIFICATE');
  const [bindings, setBindings] = useState<FileBindingRecord[]>([]);

  const run = useCallback(
    async <T,>(title: string, fn: () => Promise<T>): Promise<T | null> => {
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
    },
    [message],
  );

  const loadTasks = useCallback(
    async (silent = false, filter = statusFilter) => {
      setBusy(true);
      try {
        const data = await integrationApi.listTasks(filter || undefined);
        const arr = Array.isArray(data) ? data : [];
        setTasks(arr);
        if (!silent) message.success(`已加载 ${arr.length} 条集成任务`);
      } catch (err) {
        if (!silent) {
          message.error(err instanceof Error ? err.message : '加载集成任务失败');
        }
      } finally {
        setBusy(false);
      }
    },
    [message, statusFilter],
  );

  const loadBindings = useCallback(
    async (silent = false) => {
      const id = Number(bindId);
      if (!bindType.trim() || !Number.isFinite(id) || id <= 0) return;
      setBusy(true);
      try {
        const data = await fileCenterApi.listBindings(bindType.trim(), id);
        setBindings(Array.isArray(data) ? data : []);
        if (!silent) message.success(`已查询到 ${Array.isArray(data) ? data.length : 0} 条文件绑定`);
      } catch (err) {
        if (!silent) {
          message.error(err instanceof Error ? err.message : '查询文件绑定失败');
        }
      } finally {
        setBusy(false);
      }
    },
    [bindId, bindType, message],
  );

  useEffect(() => {
    void loadTasks(true, '');
    void loadBindings(true);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const taskColumns: ColumnsType<IntegrationTaskRecord> = [
    {
      title: '任务 ID / 类型',
      key: 'type',
      width: 170,
      render: (_, r) => (
        <div>
          <span className="alop-mono">#{r.id}</span>
          <div style={{ fontWeight: 600 }}>{r.taskType}</div>
        </div>
      ),
    },
    {
      title: '关联业务',
      key: 'biz',
      width: 140,
      render: (_, r) => (
        <span className="alop-mono">
          {r.businessType || '-'} #{r.businessId ?? '-'}
        </span>
      ),
    },
    {
      title: '状态 / 重试',
      key: 'status',
      width: 140,
      render: (_, r) => {
        const meta = TASK_STATUS_META[r.status] ?? { label: r.status, color: 'default' };
        return (
          <Space size={4} wrap>
            <Tag color={meta.color}>{meta.label}</Tag>
            <span className="alop-mono">×{r.retryCount}</span>
          </Space>
        );
      },
    },
    {
      title: '最近错误',
      key: 'err',
      render: (_, r) => (
        <div>
          {r.lastErrorCode ? <Tag color="red">{r.lastErrorCode}</Tag> : null}
          <span style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>{r.lastErrorMessage || '-'}</span>
        </div>
      ),
    },
    {
      title: '运维操作',
      key: 'actions',
      width: 250,
      render: (_, r) => (
        <PermissionGuard code="platform:integration:retry">
          <Space size={6} wrap>
            <button
              type="button"
              disabled={busy}
              onClick={async () => {
                await run(`重试任务 #${r.id}`, () => integrationApi.retryTask(r.id, '管理端人工重试'));
                void loadTasks(true);
              }}
            >
              <ArrowClockwise size={13} aria-hidden="true" />
              <span>重试</span>
            </button>
            <button
              type="button"
              disabled={busy}
              onClick={async () => {
                await run(`标记任务 #${r.id} 人工介入`, () =>
                  integrationApi.markManualRequired(r.id, 'MANUAL_ESCALATION', '运维转人工核验'),
                );
                void loadTasks(true);
              }}
            >
              <WarningCircle size={13} aria-hidden="true" />
              <span>人工介入</span>
            </button>
            <button
              type="button"
              disabled={busy}
              onClick={async () => {
                await run(`解决任务 #${r.id}`, () => integrationApi.resolveTask(r.id, '已核对数据并人工闭环'));
                void loadTasks(true);
              }}
            >
              <CheckCircle size={13} aria-hidden="true" />
              <span>解决</span>
            </button>
            <button
              type="button"
              disabled={busy}
              onClick={async () => {
                await run(`取消任务 #${r.id}`, () => integrationApi.cancelTask(r.id, '无需继续重试'));
                void loadTasks(true);
              }}
            >
              <XCircle size={13} aria-hidden="true" />
              <span>取消</span>
            </button>
          </Space>
        </PermissionGuard>
      ),
    },
  ];

  const auditColumns: ColumnsType<AuditLogRecord> = [
    { title: 'ID', dataIndex: 'id', width: 90, render: (v) => <span className="alop-mono">#{v}</span> },
    { title: '动作码', dataIndex: 'actionCode', width: 170, render: (v) => <Tag color="blue">{v}</Tag> },
    { title: '说明 / 原因', dataIndex: 'reason', render: (v) => v || '-' },
    { title: 'Trace ID', dataIndex: 'traceId', width: 160, render: (v) => <span className="alop-mono">{v || '-'}</span> },
  ];

  const bindingColumns: ColumnsType<FileBindingRecord> = [
    { title: '绑定 ID', dataIndex: 'id', width: 100, render: (v) => <span className="alop-mono">#{v}</span> },
    { title: '文件 ID', dataIndex: 'fileId', width: 120, render: (v) => <span className="alop-mono">#{v}</span> },
    { title: '业务对象', key: 'biz', width: 150, render: (_, r) => <span className="alop-mono">{r.businessType} #{r.businessId}</span> },
    { title: '标签', dataIndex: 'tag', width: 130, render: (v) => <Tag color="cyan">{v}</Tag> },
    {
      title: '操作',
      key: 'ops',
      width: 190,
      render: (_, r) => (
        <Space size={6}>
          <PermissionGuard code="asset:view">
            <button
              type="button"
              disabled={busy}
              onClick={() => run(`获取文件 #${r.fileId} 下载签名`, () => fileCenterApi.presignDownload(r.fileId))}
            >
              <DownloadSimple size={13} aria-hidden="true" />
              <span>下载签名</span>
            </button>
          </PermissionGuard>
          <PermissionGuard code="asset:edit">
            <button
              type="button"
              disabled={busy}
              onClick={() => run(`病毒扫描文件 #${r.fileId}`, () => fileCenterApi.scan(r.fileId))}
            >
              <ShieldCheck size={13} aria-hidden="true" />
              <span>扫描</span>
            </button>
          </PermissionGuard>
        </Space>
      ),
    },
  ];

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <ConsoleHeader
        icon={<PlugsConnected size={20} weight="duotone" />}
        title="集成运维与文件中心"
        code="Integration & RustFS File Center"
        description="统一管理外部集成异常任务（重试/人工介入/闭环/审计）与 S3/RustFS 对象存储文件预签名上传、绑定与安全扫描。"
      />

      <Tabs
        defaultActiveKey="integration"
        items={[
          {
            key: 'integration',
            label: (
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
                <PlugsConnected size={15} />
                集成任务运维
              </span>
            ),
            children: (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
                <div className="alop-panel">
                  <div className="alop-toolbar">
                    <h2 className="alop-page-h2">集成任务列表（{tasks.length}）</h2>
                    <Space size={8}>
                      <Select
                        value={statusFilter}
                        style={{ width: 150 }}
                        onChange={(v) => {
                          setStatusFilter(v);
                          void loadTasks(false, v);
                        }}
                        options={[
                          { value: '', label: '全部状态' },
                          { value: 'FAILED', label: '失败 (FAILED)' },
                          { value: 'MANUAL_REQUIRED', label: '待人工介入' },
                          { value: 'RETRYING', label: '重试中' },
                          { value: 'RESOLVED', label: '已解决' },
                          { value: 'CANCELLED', label: '已取消' },
                        ]}
                      />
                      <PermissionGuard code="platform:integration:retry">
                        <button type="button" disabled={busy} onClick={() => void loadTasks(false)}>
                          <ArrowClockwise size={14} aria-hidden="true" />
                          <span>刷新任务</span>
                        </button>
                      </PermissionGuard>
                    </Space>
                  </div>
                  <Table<IntegrationTaskRecord>
                    size="small"
                    rowKey="id"
                    loading={busy}
                    columns={taskColumns}
                    dataSource={tasks}
                    pagination={{ pageSize: 8, hideOnSinglePage: true }}
                    locale={{
                      emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无集成任务" />,
                    }}
                  />
                </div>

                <div className="alop-two-col">
                  <div className="alop-panel">
                    <div className="alop-panel-head">
                      <h2 className="alop-page-h2">业务审计轨迹查询</h2>
                    </div>
                    <div className="alop-form-row-2" style={{ marginBottom: 12 }}>
                      <div className="alop-inline-field">
                        <label htmlFor="audit-type">业务类型</label>
                        <input id="audit-type" value={auditType} onChange={(e) => setAuditType(e.target.value)} />
                      </div>
                      <div className="alop-inline-field">
                        <label htmlFor="audit-id">业务 ID</label>
                        <input id="audit-id" value={auditId} onChange={(e) => setAuditId(e.target.value)} />
                      </div>
                    </div>
                    <PermissionGuard code="audit:view">
                      <button
                        type="button"
                        disabled={busy}
                        style={{ marginBottom: 12 }}
                        onClick={async () => {
                          const data = await run('查询审计轨迹', () =>
                            integrationApi.listAudits(auditType.trim(), Number(auditId)),
                          );
                          if (Array.isArray(data)) setAudits(data);
                        }}
                      >
                        <span>查询审计记录</span>
                      </button>
                    </PermissionGuard>
                    <Table<AuditLogRecord>
                      size="small"
                      rowKey="id"
                      columns={auditColumns}
                      dataSource={audits}
                      pagination={false}
                      locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无审计记录" /> }}
                    />
                  </div>

                  <div className="alop-panel">
                    <div className="alop-panel-head">
                      <h2 className="alop-page-h2">创建异步导出任务</h2>
                    </div>
                    <div className="alop-form-stack">
                      <div className="alop-inline-field">
                        <label htmlFor="exp-type">导出类型</label>
                        <Select
                          id="exp-type"
                          value={exportType}
                          onChange={setExportType}
                          options={[
                            { value: 'BILL_LEDGER_CSV', label: '账单与应收台账 (CSV)' },
                            { value: 'RECONCILIATION_XLSX', label: '对账差异报表 (XLSX)' },
                            { value: 'ASSET_PORTFOLIO_CSV', label: '房源资产清单 (CSV)' },
                          ]}
                        />
                      </div>
                      <PermissionGuard code="platform:integration:retry">
                        <button
                          type="button"
                          className="alop-action-primary"
                          disabled={busy}
                          onClick={() =>
                            run('创建异步导出任务', () =>
                              integrationApi.createExport({
                                taskNo: `EXP-${Date.now()}`,
                                exportType,
                                requestJson: JSON.stringify({ tenantScoped: true }),
                              }),
                            )
                          }
                        >
                          <FilePlus size={15} aria-hidden="true" />
                          <span>提交导出任务</span>
                        </button>
                      </PermissionGuard>
                    </div>
                  </div>
                </div>
              </div>
            ),
          },
          {
            key: 'files',
            label: (
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
                <HardDrives size={15} />
                文件对象中心（RustFS）
              </span>
            ),
            children: (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
                <div className="alop-two-col">
                  <div className="alop-panel">
                    <div className="alop-panel-head">
                      <h2 className="alop-page-h2">初始化上传与预签名（S3/RustFS）</h2>
                    </div>
                    <div className="alop-form-stack">
                      <div className="alop-form-row-2">
                        <div className="alop-inline-field">
                          <label htmlFor="f-bucket">Bucket</label>
                          <input id="f-bucket" value={bucket} onChange={(e) => setBucket(e.target.value)} />
                        </div>
                        <div className="alop-inline-field">
                          <label htmlFor="f-size">文件大小 (Bytes)</label>
                          <input id="f-size" value={sizeBytes} onChange={(e) => setSizeBytes(e.target.value)} />
                        </div>
                      </div>
                      <div className="alop-form-row-2">
                        <div className="alop-inline-field">
                          <label htmlFor="f-name">文件名</label>
                          <input id="f-name" value={fileName} onChange={(e) => setFileName(e.target.value)} />
                        </div>
                        <div className="alop-inline-field">
                          <label htmlFor="f-ctype">Content-Type</label>
                          <input id="f-ctype" value={contentType} onChange={(e) => setContentType(e.target.value)} />
                        </div>
                      </div>
                      <div className="alop-btn-row">
                        <PermissionGuard code="asset:edit">
                          <button
                            type="button"
                            className="alop-action-primary"
                            disabled={busy}
                            onClick={async () => {
                              const created = await run('初始化文件元数据', () =>
                                fileCenterApi.initiate({
                                  bucket: bucket.trim(),
                                  originalName: fileName.trim(),
                                  contentType: contentType.trim(),
                                  sizeBytes: Number(sizeBytes),
                                }),
                              );
                              if (created?.id) {
                                setActiveFileId(String(created.id));
                                setActiveFileVersion(String(created.version ?? 0));
                              }
                            }}
                          >
                            <CloudArrowUp size={15} aria-hidden="true" />
                            <span>1. 初始化文件</span>
                          </button>
                          <button
                            type="button"
                            disabled={busy || !activeFileId}
                            onClick={() =>
                              run(`获取文件 #${activeFileId} 上传预签名 URL`, () =>
                                fileCenterApi.presignUpload(Number(activeFileId), contentType.trim()),
                              )
                            }
                          >
                            <span>2. 预签名上传 URL</span>
                          </button>
                          <button
                            type="button"
                            disabled={busy || !activeFileId}
                            onClick={async () => {
                              const done = await run(`确认文件 #${activeFileId} 上传完成`, () =>
                                fileCenterApi.complete(Number(activeFileId), Number(activeFileVersion)),
                              );
                              if (done?.version !== undefined) setActiveFileVersion(String(done.version));
                            }}
                          >
                            <CheckCircle size={15} aria-hidden="true" />
                            <span>3. 确认完成</span>
                          </button>
                        </PermissionGuard>
                      </div>
                    </div>
                  </div>

                  <div className="alop-panel">
                    <div className="alop-panel-head">
                      <h2 className="alop-page-h2">绑定业务对象</h2>
                    </div>
                    <div className="alop-form-stack">
                      <div className="alop-form-row-2">
                        <div className="alop-inline-field">
                          <label htmlFor="b-file-id">文件 ID</label>
                          <input
                            id="b-file-id"
                            value={activeFileId}
                            onChange={(e) => setActiveFileId(e.target.value)}
                            placeholder="初始化后自动回填"
                          />
                        </div>
                        <div className="alop-inline-field">
                          <label htmlFor="b-tag">附件标签</label>
                          <input id="b-tag" value={bindTag} onChange={(e) => setBindTag(e.target.value)} />
                        </div>
                      </div>
                      <div className="alop-form-row-2">
                        <div className="alop-inline-field">
                          <label htmlFor="b-type">业务类型</label>
                          <Select
                            id="b-type"
                            value={bindType}
                            onChange={setBindType}
                            options={[
                              { value: 'ASSET', label: '资产 / 楼栋 (ASSET)' },
                              { value: 'AGREEMENT', label: '合同 (AGREEMENT)' },
                              { value: 'WORK_ORDER', label: '报修工单 (WORK_ORDER)' },
                              { value: 'INVOICE', label: '发票 (INVOICE)' },
                            ]}
                          />
                        </div>
                        <div className="alop-inline-field">
                          <label htmlFor="b-id">业务 ID</label>
                          <input id="b-id" value={bindId} onChange={(e) => setBindId(e.target.value)} />
                        </div>
                      </div>
                      <div className="alop-btn-row">
                        <PermissionGuard code="asset:edit">
                          <button
                            type="button"
                            className="alop-action-primary"
                            disabled={busy || !activeFileId}
                            onClick={async () => {
                              await run('绑定文件到业务对象', () =>
                                fileCenterApi.bind(Number(activeFileId), {
                                  businessType: bindType,
                                  businessId: Number(bindId),
                                  tag: bindTag.trim(),
                                }),
                              );
                              void loadBindings(true);
                            }}
                          >
                            <LinkSimple size={15} aria-hidden="true" />
                            <span>绑定文件</span>
                          </button>
                        </PermissionGuard>
                        <PermissionGuard code="asset:view">
                          <button type="button" disabled={busy} onClick={() => void loadBindings(false)}>
                            <ArrowClockwise size={14} aria-hidden="true" />
                            <span>查询绑定</span>
                          </button>
                        </PermissionGuard>
                      </div>
                    </div>
                  </div>
                </div>

                <div className="alop-panel">
                  <div className="alop-toolbar">
                    <h2 className="alop-page-h2">
                      业务绑定列表（{bindType} #{bindId}）
                    </h2>
                  </div>
                  <Table<FileBindingRecord>
                    size="small"
                    rowKey="id"
                    loading={busy}
                    columns={bindingColumns}
                    dataSource={bindings}
                    pagination={false}
                    locale={{
                      emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="该业务对象暂无绑定文件" />,
                    }}
                  />
                </div>
              </div>
            ),
          },
        ]}
      />

      <PayloadInspector result={result} />
    </section>
  );
};
