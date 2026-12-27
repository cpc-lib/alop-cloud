import React, { useState } from 'react';
import { App as AntApp, Button, Space, Tag } from 'antd';
import { MapPin } from '@phosphor-icons/react';
import { geoApi, type GeoResult, type GeoUsageView } from '@/api/geo';

interface GeoAddressResolverProps {
  defaultCity?: string;
  onResolved: (res: GeoResult) => void;
}

/**
 * Reusable AMap Web Service v3 geocode resolver backed by alop-infra (/api/admin/v1/geo/**).
 * All coordinates are GCJ-02. Handles NOT_CONFIGURED / QUOTA_EXCEEDED gracefully.
 */
export const GeoAddressResolver: React.FC<GeoAddressResolverProps> = ({ defaultCity, onResolved }) => {
  const { message } = AntApp.useApp();
  const [address, setAddress] = useState('');
  const [city, setCity] = useState(defaultCity ?? '');
  const [busy, setBusy] = useState(false);
  const [usage, setUsage] = useState<GeoUsageView | null>(null);
  const [lastStatus, setLastStatus] = useState<string | null>(null);

  const handleResolve = async () => {
    const addr = address.trim();
    if (!addr) {
      message.warning('请输入需要解析的详细地址');
      return;
    }
    setBusy(true);
    try {
      const res = await geoApi.geocode(addr, city.trim() || defaultCity);
      setLastStatus(res.status);
      if (res.status === 'OK' || res.status === 'CACHE_HIT') {
        onResolved(res);
        message.success(
          res.status === 'CACHE_HIT'
            ? `命中全局缓存（不扣额度）：${res.formattedAddress ?? addr}`
            : `已解析 GCJ-02 坐标：${res.longitude}, ${res.latitude}`,
        );
      } else if (res.status === 'NOT_CONFIGURED') {
        message.info('平台暂未配置 ALOP_AMAP_WEB_SERVICE_KEY，可继续手动输入经纬度');
      } else if (res.status === 'QUOTA_EXCEEDED') {
        message.warning(res.message ?? '本月地理编码额度已用尽，已降级为手动输入');
      } else {
        message.error(res.message ?? '高德地址解析失败');
      }
      geoApi.getUsage().then(setUsage).catch(() => {});
    } catch (err) {
      message.error(err instanceof Error ? err.message : '地理编码服务暂不可用');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div
      style={{
        border: '1px dashed var(--alop-border, #d1d5db)',
        borderRadius: 8,
        padding: '10px 12px',
        display: 'flex',
        flexDirection: 'column',
        gap: 8,
      }}
    >
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8 }}>
        <Space size={6} style={{ fontSize: 12, fontWeight: 600 }}>
          <MapPin size={14} weight="duotone" />
          <span>高德地址解析（GCJ-02 · 平台托管）</span>
        </Space>
        <Space size={4}>
          {lastStatus && (
            <Tag color={lastStatus === 'OK' || lastStatus === 'CACHE_HIT' ? 'green' : 'orange'} style={{ margin: 0 }}>
              {lastStatus === 'CACHE_HIT' ? '命中缓存' : lastStatus}
            </Tag>
          )}
          {usage && (
            <Tag style={{ margin: 0 }}>
              {usage.configured ? `${usage.usedCount}/${usage.monthlyQuota}` : '未配置 Key'}
            </Tag>
          )}
        </Space>
      </div>
      <div style={{ display: 'flex', gap: 8 }}>
        <input
          className="alop-input"
          style={{ width: 96 }}
          value={city}
          onChange={(e) => setCity(e.target.value)}
          placeholder="城市"
        />
        <input
          className="alop-input"
          style={{ flex: 1 }}
          value={address}
          onChange={(e) => setAddress(e.target.value)}
          placeholder="输入楼栋地址（如：静安区南京西路1688号）"
          onKeyDown={(e) => {
            if (e.key === 'Enter') {
              e.preventDefault();
              void handleResolve();
            }
          }}
        />
        <Button size="small" type="primary" loading={busy} onClick={() => void handleResolve()}>
          解析坐标
        </Button>
      </div>
    </div>
  );
};
