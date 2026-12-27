import React, { useCallback, useEffect, useState } from 'react';
import { App as AntApp, Button, Input, InputNumber, Select, Space, Tag } from 'antd';
import { ArrowClockwise, FloppyDisk, MapPin } from '@phosphor-icons/react';
import { geoApi, type GeoConfigView, type GeoUsageView } from '@/api/geo';
import { PermissionGuard } from '@/permissions/PermissionProvider';

export const TenantGeoConfigPanel: React.FC = () => {
  const { message } = AntApp.useApp();
  const [config, setConfig] = useState<GeoConfigView | null>(null);
  const [usage, setUsage] = useState<GeoUsageView | null>(null);
  const [mode, setMode] = useState<'PLATFORM_MANAGED' | 'TENANT_DIRECT'>('PLATFORM_MANAGED');
  const [credentialRef, setCredentialRef] = useState('');
  const [monthlyQuota, setMonthlyQuota] = useState<number>(5000);
  const [status, setStatus] = useState('ACTIVE');
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const [cfg, usg] = await Promise.all([geoApi.getConfig(), geoApi.getUsage()]);
      setConfig(cfg);
      setUsage(usg);
      setMode(cfg.mode);
      setCredentialRef(cfg.credentialRef ?? '');
      setMonthlyQuota(cfg.monthlyQuota ?? 5000);
      setStatus(cfg.status ?? 'ACTIVE');
    } catch (err) {
      message.error(err instanceof Error ? err.message : '加载高德地图配置失败');
    } finally {
      setLoading(false);
    }
  }, [message]);

  useEffect(() => {
    void load();
  }, [load]);

  const handleSave = async () => {
    if (mode === 'TENANT_DIRECT' && !credentialRef.trim().startsWith('env://') && !credentialRef.trim().startsWith('vault://')) {
      message.warning('TENANT_DIRECT 模式请填写 env://VAR_NAME 或 vault://path 凭据引用（严禁明文 Key）');
      return;
    }
    setSaving(true);
    try {
      const saved = await geoApi.updateConfig({
        mode,
        credentialRef: credentialRef.trim() || null,
        monthlyQuota,
        status,
        expectedVersion: config?.version,
      });
      setConfig(saved);
      message.success(`高德地图配置已保存（v${saved.version}）`);
      geoApi.getUsage().then(setUsage).catch(() => {});
    } catch (err) {
      message.error(err instanceof Error ? err.message : '保存高德地图配置失败');
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="alop-panel">
      <div className="alop-panel-head">
        <Space size={8}>
          <MapPin size={18} weight="duotone" />
          <h2 className="alop-page-h2" style={{ margin: 0 }}>高德地图（georegeo）租户接入配置</h2>
          {config && (
            <Tag color={config.tenantDirectActive ? 'blue' : config.platformFallbackConfigured ? 'green' : 'orange'}>
              {config.tenantDirectActive
                ? '租户直连已生效'
                : config.platformFallbackConfigured
                  ? '平台托管生效中'
                  : '未配置 Key'}
            </Tag>
          )}
          {config && <Tag className="alop-mono">v{config.version}</Tag>}
        </Space>
        <Space size={8}>
          {usage && (
            <Tag color="cyan">
              本月已用 {usage.usedCount}/{usage.monthlyQuota || '∞'} · 共享缓存 {usage.cacheSize}
            </Tag>
          )}
          <Button size="small" icon={<ArrowClockwise size={14} />} loading={loading} onClick={() => void load()}>
            刷新
          </Button>
        </Space>
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: 12, marginTop: 12 }}>
        <div className="alop-inline-field">
          <label>接入模式</label>
          <Select
            value={mode}
            onChange={(v) => setMode(v)}
            options={[
              { label: '平台托管（PLATFORM_MANAGED · 默认）', value: 'PLATFORM_MANAGED' },
              { label: '租户直连（TENANT_DIRECT · 自有 Key）', value: 'TENANT_DIRECT' },
            ]}
          />
        </div>

        <div className="alop-inline-field">
          <label>凭据引用（credential_ref · 禁明文）</label>
          <Input
            value={credentialRef}
            onChange={(e) => setCredentialRef(e.target.value)}
            placeholder="env://ALOP_AMAP_KEY_TENANT_100 或 vault://..."
            disabled={mode === 'PLATFORM_MANAGED'}
          />
        </div>

        <div className="alop-inline-field">
          <label>平台托管月度配额</label>
          <InputNumber
            style={{ width: '100%' }}
            min={1}
            max={10000000}
            value={monthlyQuota}
            onChange={(v) => setMonthlyQuota(Number(v ?? 5000))}
          />
        </div>

        <div className="alop-inline-field">
          <label>状态</label>
          <Select
            value={status}
            onChange={(v) => setStatus(v)}
            options={[
              { label: '启用 (ACTIVE)', value: 'ACTIVE' },
              { label: '停用 (DISABLED · 回退平台)', value: 'DISABLED' },
            ]}
          />
        </div>
      </div>

      <div className="alop-btn-row" style={{ marginTop: 12, justifyContent: 'space-between', alignItems: 'center' }}>
        <span style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>
          未登录 C 端游客定位始终走平台公共池，不消耗租户自有 Key 配额。
        </span>
        <PermissionGuard code="asset:edit">
          <Button type="primary" icon={<FloppyDisk size={15} />} loading={saving} onClick={() => void handleSave()}>
            保存地图配置
          </Button>
        </PermissionGuard>
      </div>
    </div>
  );
};
