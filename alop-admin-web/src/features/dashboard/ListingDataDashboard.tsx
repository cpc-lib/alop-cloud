import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import * as echarts from 'echarts/core';
import { BarChart, PieChart } from 'echarts/charts';
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components';
import { CanvasRenderer } from 'echarts/renderers';

echarts.use([BarChart, PieChart, GridComponent, LegendComponent, TooltipComponent, CanvasRenderer]);
import {
  ArrowClockwise,
  CornersIn,
  CornersOut,
  Moon,
  Sun,
} from '@phosphor-icons/react';
import { assetApi, searchApi } from '@/api/business';

interface CityCount {
  cityCode: string;
  cityName: string;
  listingCount: number;
}

interface BucketCount {
  code: string;
  label: string;
  count: number;
}

interface RangeBucketCount {
  label: string;
  min?: number | null;
  max?: number | null;
  count: number;
}

interface DashboardStats {
  kpi: {
    publishedCount: number;
    offlineCount: number;
    totalArea: number;
    avgMonthlyRent: number;
    avgRentPerSqm: number;
    cityCount: number;
  };
  cities: CityCount[];
  resourceTypes: BucketCount[];
  priceBuckets: RangeBucketCount[];
  orientations: BucketCount[];
  distanceBands: RangeBucketCount[];
}

interface InventoryRow {
  cityCode?: string | null;
  cityName?: string | null;
  resourceType?: string | null;
  area?: number | null;
  monthlyRent?: number | null;
  orientation?: string | null;
  distanceMeters?: number | null;
}

const CITY_NAME: Record<string, string> = {
  SHANGHAI: '上海',
  BEIJING: '北京',
  SHENZHEN: '深圳',
  HANGZHOU: '杭州',
  GUANGZHOU: '广州',
  CHENGDU: '成都',
  NANJING: '南京',
  SUZHOU: '苏州',
};

const TYPE_LABEL: Record<string, string> = {
  APARTMENT_UNIT: '品质公寓',
  OFFICE_UNIT: '办公单元',
  RETAIL_SHOP: '沿街商铺',
  PARKING_SPACE: '充电车位',
  MEETING_ROOM: '会议室',
  WAREHOUSE: '仓储空间',
};

const ORI_LABEL: Record<string, string> = {
  SOUTH: '朝南',
  NORTH_SOUTH: '南北通透',
  SOUTHEAST: '东南',
  SOUTHWEST: '西南',
  EAST: '朝东',
  WEST: '朝西',
  NORTH: '朝北',
};

function computeFromInventory(rows: InventoryRow[], cityCode?: string, resourceType?: string): DashboardStats {
  const filtered = rows.filter((r) => {
    if (cityCode && (r.cityCode || '').toUpperCase() !== cityCode.toUpperCase()) return false;
    if (resourceType && r.resourceType !== resourceType) return false;
    return true;
  });

  let totalArea = 0;
  let totalRent = 0;
  let rentCount = 0;
  let rentForSqm = 0;
  let areaForSqm = 0;
  const cityMap = new Map<string, CityCount>();
  const typeMap = new Map<string, number>();
  const oriMap = new Map<string, number>();
  const pCounts = [0, 0, 0, 0];
  const dCounts = [0, 0, 0, 0];

  for (const r of filtered) {
    const area = Number(r.area) || 0;
    const rent = Number(r.monthlyRent) || 0;
    totalArea += area;
    if (r.monthlyRent != null && Number.isFinite(rent)) {
      totalRent += rent;
      rentCount += 1;
      if (rent < 4000) pCounts[0] += 1;
      else if (rent < 7000) pCounts[1] += 1;
      else if (rent < 15000) pCounts[2] += 1;
      else pCounts[3] += 1;
    }
    if (area > 0 && rent > 0) {
      rentForSqm += rent;
      areaForSqm += area;
    }
    const cc = (r.cityCode || '').toUpperCase();
    if (cc) {
      const cur = cityMap.get(cc);
      cityMap.set(cc, {
        cityCode: cc,
        cityName: r.cityName || CITY_NAME[cc] || cc,
        listingCount: (cur?.listingCount || 0) + 1,
      });
    }
    if (r.resourceType) typeMap.set(r.resourceType, (typeMap.get(r.resourceType) || 0) + 1);
    if (r.orientation) oriMap.set(r.orientation, (oriMap.get(r.orientation) || 0) + 1);
    if (r.distanceMeters != null) {
      const m = Number(r.distanceMeters);
      if (m <= 500) dCounts[0] += 1;
      else if (m <= 1000) dCounts[1] += 1;
      else if (m <= 2000) dCounts[2] += 1;
      else dCounts[3] += 1;
    }
  }

  const cities = Array.from(cityMap.values()).sort((a, b) => b.listingCount - a.listingCount);
  const resourceTypes = Array.from(typeMap.entries())
    .map(([code, count]) => ({ code, label: TYPE_LABEL[code] || code, count }))
    .sort((a, b) => b.count - a.count);
  const orientations = Array.from(oriMap.entries())
    .map(([code, count]) => ({ code, label: ORI_LABEL[code] || code, count }))
    .sort((a, b) => b.count - a.count);

  return {
    kpi: {
      publishedCount: filtered.length,
      offlineCount: 0,
      totalArea: Math.round(totalArea * 100) / 100,
      avgMonthlyRent: rentCount > 0 ? Math.round((totalRent / rentCount) * 100) / 100 : 0,
      avgRentPerSqm: areaForSqm > 0 ? Math.round((rentForSqm / areaForSqm) * 100) / 100 : 0,
      cityCount: cities.length,
    },
    cities,
    resourceTypes,
    priceBuckets: [
      { label: '¥4k以下', min: 0, max: 4000, count: pCounts[0] },
      { label: '¥4k-7k', min: 4000, max: 7000, count: pCounts[1] },
      { label: '¥7k-15k', min: 7000, max: 15000, count: pCounts[2] },
      { label: '¥15k以上', min: 15000, max: null, count: pCounts[3] },
    ],
    orientations,
    distanceBands: [
      { label: '500m内', min: 0, max: 500, count: dCounts[0] },
      { label: '500m-1km', min: 500, max: 1000, count: dCounts[1] },
      { label: '1km-2km', min: 1000, max: 2000, count: dCounts[2] },
      { label: '2km以上', min: 2000, max: null, count: dCounts[3] },
    ],
  };
}

interface EChartBoxProps {
  option: echarts.EChartsCoreOption;
  height?: number;
  onChartClick?: (params: { name?: string }) => void;
}

const EChartBox: React.FC<EChartBoxProps> = ({ option, height = 260, onChartClick }) => {
  const ref = useRef<HTMLDivElement | null>(null);
  const instRef = useRef<echarts.ECharts | null>(null);

  useEffect(() => {
    if (!ref.current) return;
    const chart = echarts.init(ref.current);
    instRef.current = chart;
    const onResize = () => chart.resize();
    window.addEventListener('resize', onResize);
    return () => {
      window.removeEventListener('resize', onResize);
      chart.dispose();
      instRef.current = null;
    };
  }, []);

  useEffect(() => {
    instRef.current?.setOption(option, true);
  }, [option]);

  useEffect(() => {
    const chart = instRef.current;
    if (!chart || !onChartClick) return;
    const handler = (params: { name?: string }) => onChartClick(params);
    chart.on('click', handler);
    return () => {
      chart.off('click', handler);
    };
  }, [onChartClick]);

  return <div ref={ref} style={{ width: '100%', height }} />;
};

export const ListingDataDashboard: React.FC = () => {
  const containerRef = useRef<HTMLElement | null>(null);
  const [cityFilter, setCityFilter] = useState<string>('');
  const [typeFilter, setTypeFilter] = useState<string>('');
  const [stats, setStats] = useState<DashboardStats | null>(null);
  const [dataSource, setDataSource] = useState<'ES' | 'INVENTORY'>('ES');
  const [loading, setLoading] = useState(false);
  const [screenDark, setScreenDark] = useState(false);
  const [isFullscreen, setIsFullscreen] = useState(false);

  const loadData = useCallback(async () => {
    setLoading(true);
    try {
      const esRes = (await searchApi.getListingDashboard(
        cityFilter || undefined,
        typeFilter || undefined
      )) as DashboardStats | null;
      if (esRes && esRes.kpi && esRes.kpi.publishedCount + esRes.kpi.offlineCount > 0) {
        setStats(esRes);
        setDataSource('ES');
        return;
      }
    } catch {
      // fall through to live inventory aggregation
    }
    try {
      const inv = (await assetApi.listRentableResources(1, 100)) as InventoryRow[];
      const rows = Array.isArray(inv) ? inv : [];
      setStats(computeFromInventory(rows, cityFilter || undefined, typeFilter || undefined));
      setDataSource('INVENTORY');
    } finally {
      setLoading(false);
    }
  }, [cityFilter, typeFilter]);

  useEffect(() => {
    void loadData().finally(() => setLoading(false));
  }, [loadData]);

  useEffect(() => {
    const onFs = () => setIsFullscreen(Boolean(document.fullscreenElement));
    document.addEventListener('fullscreenchange', onFs);
    return () => document.removeEventListener('fullscreenchange', onFs);
  }, []);

  const toggleFullscreen = () => {
    if (!document.fullscreenElement && containerRef.current) {
      void containerRef.current.requestFullscreen?.();
      setScreenDark(true);
    } else if (document.fullscreenElement) {
      void document.exitFullscreen?.();
    }
  };

  const palette = useMemo(
    () => ({
      bg: screenDark ? '#0B1211' : 'transparent',
      card: screenDark ? '#111B19' : 'var(--alop-surface)',
      border: screenDark ? '#1E2F2B' : 'var(--alop-border)',
      ink: screenDark ? '#ECF3F1' : 'var(--alop-ink)',
      muted: screenDark ? '#8BA09B' : 'var(--alop-ink-muted)',
      accent: screenDark ? '#2DD4BF' : '#0E6F64',
      grid: screenDark ? 'rgba(255,255,255,0.08)' : 'rgba(17,24,22,0.08)',
    }),
    [screenDark]
  );

  const cityOption = useMemo<echarts.EChartsCoreOption>(() => {
    const list = stats?.cities ?? [];
    return {
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      grid: { left: 64, right: 24, top: 14, bottom: 24 },
      xAxis: { type: 'value', splitLine: { lineStyle: { color: palette.grid } }, axisLabel: { color: palette.muted } },
      yAxis: {
        type: 'category',
        data: list.map((c) => CITY_NAME[c.cityCode] || c.cityName || c.cityCode).reverse(),
        axisLabel: { color: palette.ink },
      },
      series: [
        {
          type: 'bar',
          barWidth: 16,
          data: list.map((c) => c.listingCount).reverse(),
          itemStyle: { color: palette.accent, borderRadius: [0, 6, 6, 0] },
        },
      ],
    };
  }, [stats, palette]);

  const typeOption = useMemo<echarts.EChartsCoreOption>(() => {
    const list = stats?.resourceTypes ?? [];
    return {
      tooltip: { trigger: 'item' },
      legend: { bottom: 0, textStyle: { color: palette.muted } },
      color: ['#0E6F64', '#0284C7', '#14B8A6', '#D97706', '#64748B'],
      series: [
        {
          type: 'pie',
          radius: ['46%', '72%'],
          center: ['50%', '44%'],
          label: { color: palette.ink, formatter: '{b}: {c}' },
          data: list.map((t) => ({ name: TYPE_LABEL[t.code] || t.label || t.code, value: t.count })),
        },
      ],
    };
  }, [stats, palette]);

  const priceOption = useMemo<echarts.EChartsCoreOption>(() => {
    const list = stats?.priceBuckets ?? [];
    return {
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      grid: { left: 40, right: 16, top: 18, bottom: 28 },
      xAxis: { type: 'category', data: list.map((p) => p.label), axisLabel: { color: palette.muted } },
      yAxis: { type: 'value', splitLine: { lineStyle: { color: palette.grid } }, axisLabel: { color: palette.muted } },
      series: [
        {
          type: 'bar',
          barWidth: 28,
          data: list.map((p) => p.count),
          itemStyle: { color: '#0284C7', borderRadius: [6, 6, 0, 0] },
        },
      ],
    };
  }, [stats, palette]);

  const oriOption = useMemo<echarts.EChartsCoreOption>(() => {
    const list = stats?.orientations ?? [];
    return {
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      grid: { left: 40, right: 16, top: 18, bottom: 28 },
      xAxis: {
        type: 'category',
        data: list.map((o) => ORI_LABEL[o.code] || o.label || o.code),
        axisLabel: { color: palette.muted },
      },
      yAxis: { type: 'value', splitLine: { lineStyle: { color: palette.grid } }, axisLabel: { color: palette.muted } },
      series: [
        {
          type: 'bar',
          barWidth: 24,
          data: list.map((o) => o.count),
          itemStyle: { color: '#14B8A6', borderRadius: [6, 6, 0, 0] },
        },
      ],
    };
  }, [stats, palette]);

  const distOption = useMemo<echarts.EChartsCoreOption>(() => {
    const list = stats?.distanceBands ?? [];
    return {
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      grid: { left: 40, right: 16, top: 18, bottom: 28 },
      xAxis: { type: 'category', data: list.map((d) => d.label), axisLabel: { color: palette.muted } },
      yAxis: { type: 'value', splitLine: { lineStyle: { color: palette.grid } }, axisLabel: { color: palette.muted } },
      series: [
        {
          type: 'bar',
          barWidth: 28,
          data: list.map((d) => d.count),
          itemStyle: { color: '#D97706', borderRadius: [6, 6, 0, 0] },
        },
      ],
    };
  }, [stats, palette]);

  const kpi = stats?.kpi;
  const cardStyle: React.CSSProperties = {
    background: palette.card,
    border: `1px solid ${palette.border}`,
    borderRadius: 12,
    padding: 16,
  };

  return (
    <section
      ref={containerRef}
      style={{
        display: 'flex',
        flexDirection: 'column',
        gap: 16,
        background: palette.bg,
        color: palette.ink,
        padding: isFullscreen ? 24 : 0,
        minHeight: isFullscreen ? '100vh' : undefined,
        overflowY: isFullscreen ? 'auto' : undefined,
      }}
    >
      {/* Cockpit Header */}
      <div
        style={{
          ...cardStyle,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          flexWrap: 'wrap',
          gap: 12,
        }}
      >
        <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
          <h2 style={{ margin: 0, fontSize: 18, fontWeight: 700, color: palette.ink }}>
            房源经营数据大屏
          </h2>
          <span
            style={{
              fontSize: 11.5,
              padding: '2px 8px',
              borderRadius: 999,
              background: dataSource === 'ES' ? 'rgba(14,111,100,0.14)' : 'rgba(2,132,199,0.14)',
              color: dataSource === 'ES' ? palette.accent : '#0284C7',
              fontWeight: 600,
            }}
          >
            {dataSource === 'ES' ? 'ES 实时聚合' : '台账实时汇总'}
          </span>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
          <select
            aria-label="大屏城市筛选"
            value={cityFilter}
            onChange={(e) => setCityFilter(e.target.value)}
            style={{ height: 32, borderRadius: 8, padding: '0 8px', border: `1px solid ${palette.border}`, background: palette.card, color: palette.ink }}
          >
            <option value="">全部城市</option>
            {Object.entries(CITY_NAME).map(([code, name]) => (
              <option key={code} value={code}>{name}</option>
            ))}
          </select>
          <select
            aria-label="大屏业态筛选"
            value={typeFilter}
            onChange={(e) => setTypeFilter(e.target.value)}
            style={{ height: 32, borderRadius: 8, padding: '0 8px', border: `1px solid ${palette.border}`, background: palette.card, color: palette.ink }}
          >
            <option value="">全部业态</option>
            {Object.entries(TYPE_LABEL).map(([code, name]) => (
              <option key={code} value={code}>{name}</option>
            ))}
          </select>
          {(cityFilter || typeFilter) && (
            <button
              type="button"
              className="alop-btn-ghost"
              style={{ height: 32 }}
              onClick={() => { setCityFilter(''); setTypeFilter(''); }}
            >
              清空筛选
            </button>
          )}
          <button type="button" className="alop-btn-ghost" style={{ height: 32 }} onClick={() => void loadData()} disabled={loading}>
            <ArrowClockwise size={14} />
            <span>刷新</span>
          </button>
          <button type="button" className="alop-btn-ghost" style={{ height: 32 }} onClick={() => setScreenDark((v) => !v)}>
            {screenDark ? <Sun size={14} /> : <Moon size={14} />}
            <span>{screenDark ? '浅色' : '深色投屏'}</span>
          </button>
          <button type="button" className="alop-btn-primary" style={{ height: 32 }} onClick={toggleFullscreen}>
            {isFullscreen ? <CornersIn size={14} /> : <CornersOut size={14} />}
            <span>{isFullscreen ? '退出全屏' : '全屏大屏'}</span>
          </button>
        </div>
      </div>

      {/* 6 KPI Cards */}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(160px, 1fr))', gap: 12 }}>
        {[
          { label: '挂网在租房源', value: kpi ? `${kpi.publishedCount}` : '-', unit: '套' },
          { label: '已下架墓碑', value: kpi ? `${kpi.offlineCount}` : '-', unit: '套' },
          { label: '可租总面积', value: kpi ? kpi.totalArea.toLocaleString('zh-CN') : '-', unit: '㎡' },
          { label: '平均月租', value: kpi ? `¥${kpi.avgMonthlyRent.toLocaleString('zh-CN')}` : '-', unit: '/月' },
          { label: '平均租金坪效', value: kpi ? `¥${kpi.avgRentPerSqm.toFixed(1)}` : '-', unit: '/㎡/月' },
          { label: '覆盖城市', value: kpi ? `${kpi.cityCount}` : '-', unit: '城' },
        ].map((item) => (
          <div key={item.label} style={cardStyle}>
            <div style={{ fontSize: 12, color: palette.muted }}>{item.label}</div>
            <div className="alop-mono" style={{ fontSize: 24, fontWeight: 700, marginTop: 6, color: palette.ink }}>
              {item.value}
              <span style={{ fontSize: 12, fontWeight: 400, marginLeft: 4, color: palette.muted }}>{item.unit}</span>
            </div>
          </div>
        ))}
      </div>

      {/* Primary Charts Grid */}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(340px, 1fr))', gap: 14 }}>
        <div style={cardStyle}>
          <div style={{ fontSize: 13.5, fontWeight: 700, marginBottom: 6 }}>城市房源分布（点击联动）</div>
          <EChartBox
            option={cityOption}
            onChartClick={(p) => {
              const code = Object.entries(CITY_NAME).find(([, n]) => n === p.name)?.[0];
              if (code) setCityFilter((cur) => (cur === code ? '' : code));
            }}
          />
        </div>
        <div style={cardStyle}>
          <div style={{ fontSize: 13.5, fontWeight: 700, marginBottom: 6 }}>业态结构占比（点击联动）</div>
          <EChartBox
            option={typeOption}
            onChartClick={(p) => {
              const code = Object.entries(TYPE_LABEL).find(([, n]) => n === p.name)?.[0];
              if (code) setTypeFilter((cur) => (cur === code ? '' : code));
            }}
          />
        </div>
        <div style={cardStyle}>
          <div style={{ fontSize: 13.5, fontWeight: 700, marginBottom: 6 }}>月租价格段分布</div>
          <EChartBox option={priceOption} />
        </div>
        <div style={cardStyle}>
          <div style={{ fontSize: 13.5, fontWeight: 700, marginBottom: 6 }}>房源朝向分布</div>
          <EChartBox option={oriOption} />
        </div>
        <div style={cardStyle}>
          <div style={{ fontSize: 13.5, fontWeight: 700, marginBottom: 6 }}>地铁距离环带分布</div>
          <EChartBox option={distOption} />
        </div>
      </div>
    </section>
  );
};
