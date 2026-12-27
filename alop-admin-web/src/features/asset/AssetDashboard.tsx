import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { App as AntApp, Descriptions, Drawer, Empty, Segmented, Steps, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  ArrowClockwise,
  ArrowRight,
  CheckCircle,
  Cube,
  FloppyDisk,
  ListBullets,
  MagnifyingGlass,
  Plus,
  SquaresFour,
} from '@phosphor-icons/react';
import { assetApi, reservationApi, type ScopedAssetItem, type ScopedListResult } from '@/api/business';
import { DataScopeStrip } from '@/components/DataScopeStrip';
import { GeoAddressResolver } from '@/features/asset/GeoAddressResolver';
import { ResourceMediaStudio } from '@/features/asset/ResourceMediaStudio';
import { PermissionGuard } from '@/permissions/PermissionProvider';
import { useLeasingFlowStore } from '@/stores/leasingFlowStore';

interface RentableResourceRow {
  resourceUnitId: number | string;
  assetId?: number | string;
  resourceCode: string;
  resourceName: string;
  resourceType: string;
  area?: number;
  capacity?: number;
  physicalStatus?: string;
  saleStatus?: string;
  cityCode?: string | null;
  cityName?: string | null;
  monthlyRent?: number | null;
  orientation?: string | null;
  distanceMeters?: number | null;
  nearbyLandmark?: string | null;
  districtName?: string | null;
  longitude?: number | null;
  latitude?: number | null;
  highlights?: string[];
}

interface CityStatItem {
  cityCode: string;
  cityName: string;
  listingCount: number;
}

interface AssetCertificateRow {
  id: number | string;
  certType: string;
  certNo: string;
  ownerUnitName?: string | null;
  expireDate?: string | null;
  encumbranceStatus: string;
  status: string;
  version?: number;
}

interface AssetOwnershipRow {
  id: number | string;
  ownerRefType: string;
  ownerUnitName: string;
  ownerCreditCode?: string | null;
  ownershipRatio: number | string;
  isPrimary: boolean;
}

const CERT_TYPE_LABEL: Record<string, string> = {
  REAL_ESTATE: '不动产权证',
  LAND: '土地使用证',
  FIRE_SAFETY: '消防合格证',
  LEASE_FILING: '租赁备案证',
  OTHER: '其他证照',
};

const ENCUMBRANCE_META: Record<string, { label: string; color: string }> = {
  CLEAR: { label: '无抵押', color: 'green' },
  MORTGAGED: { label: '已抵押', color: 'orange' },
  SEALED: { label: '查封冻结', color: 'red' },
};

interface AssetDashboardProps {
  onNavigateCrm?: () => void;
}

const RESOURCE_TYPE_LABEL: Record<string, string> = {
  OFFICE_UNIT: '办公单元',
  RETAIL_SHOP: '沿街商铺',
  APARTMENT_UNIT: '长租公寓',
  PARKING_SPACE: '专属车位',
  MEETING_ROOM: '会议室',
  WAREHOUSE: '仓储空间',
};

const ORIENTATION_OPTIONS = [
  { code: 'SOUTH', label: '朝南' },
  { code: 'NORTH_SOUTH', label: '南北通透' },
  { code: 'SOUTHEAST', label: '东南' },
  { code: 'SOUTHWEST', label: '西南' },
  { code: 'EAST', label: '朝东' },
  { code: 'WEST', label: '朝西' },
  { code: 'NORTH', label: '朝北' },
];

const ORIENTATION_LABEL: Record<string, string> = Object.fromEntries(
  ORIENTATION_OPTIONS.map((o) => [o.code, o.label])
);

const CITY_OPTIONS = [
  { code: 'SHANGHAI', name: '上海', lng: '121.4450000', lat: '31.2240000', district: '静安核心商圈', landmark: '2号线静安寺站' },
  { code: 'BEIJING', name: '北京', lng: '116.4618000', lat: '39.9088000', district: '国贸CBD', landmark: '10号线国贸站' },
  { code: 'SHENZHEN', name: '深圳', lng: '113.9435000', lat: '22.5405000', district: '南山科技园', landmark: '1号线高新园站' },
  { code: 'HANGZHOU', name: '杭州', lng: '120.2130000', lat: '30.2510000', district: '钱江新城', landmark: '4号线市民中心站' },
  { code: 'GUANGZHOU', name: '广州', lng: '113.3245000', lat: '23.1190000', district: '珠江新城', landmark: '3号线珠江新城站' },
  { code: 'CHENGDU', name: '成都', lng: '104.0668000', lat: '30.5728000', district: '高新金融城', landmark: '1号线金融城站' },
  { code: 'NANJING', name: '南京', lng: '118.7840000', lat: '32.0415000', district: '新街口商圈', landmark: '1号线新街口站' },
  { code: 'SUZHOU', name: '苏州', lng: '120.6745000', lat: '31.3185000', district: '苏州工业园区', landmark: '1号线时代广场站' },
  { code: 'WUHAN', name: '武汉', lng: '114.3054000', lat: '30.5931000', district: '光谷核心区', landmark: '2号线光谷广场站' },
  { code: 'XIAN', name: '西安', lng: '108.9402000', lat: '34.3416000', district: '高新CBD', landmark: '3号线延平门站' },
];

const CITY_NAME_BY_CODE: Record<string, string> = Object.fromEntries(
  CITY_OPTIONS.map((c) => [c.code, c.name])
);

const PHYSICAL_STATUS_META: Record<string, { label: string; color: string }> = {
  AVAILABLE: { label: '可租', color: 'green' },
  OCCUPIED: { label: '在租', color: 'blue' },
  RENOVATING: { label: '装修中', color: 'orange' },
  MAINTENANCE: { label: '维修中', color: 'gold' },
  FROZEN: { label: '已冻结', color: 'red' },
};

export const AssetDashboard: React.FC<AssetDashboardProps> = ({ onNavigateCrm }) => {
  const { message } = AntApp.useApp();
  const [resources, setResources] = useState<RentableResourceRow[]>([]);
  const [cityStats, setCityStats] = useState<CityStatItem[]>([]);
  const [reservationCount, setReservationCount] = useState<number>(0);
  const [loadingTable, setLoadingTable] = useState<boolean>(false);
  const [scopedAssetInfo, setScopedAssetInfo] = useState<ScopedListResult<ScopedAssetItem> | null>(null);

  const [keyword, setKeyword] = useState('');
  const [cityFilter, setCityFilter] = useState<string>('ALL');
  const [typeFilter, setTypeFilter] = useState<string>('ALL');
  const [orgFilter, setOrgFilter] = useState<string>('ALL');
  const [viewMode, setViewMode] = useState<'table' | 'gallery' | 'buildings'>('table');

  // Slide-over Drawer: Asset Onboarding 3-step Wizard + Listing Publishing Profile
  const [createDrawerOpen, setCreateDrawerOpen] = useState(false);
  const [assetCode, setAssetCode] = useState('BLDG-01');
  const [assetName, setAssetName] = useState('北门商务中心 A 座');
  const [assetId, setAssetId] = useState<number | string | null>(null);
  const [assetStatus, setAssetStatus] = useState<'' | 'DRAFT' | 'ACTIVE'>('');
  const [resourceUnitId, setResourceUnitId] = useState<string>('');
  const [resourceCode, setResourceCode] = useState<string>('');
  const [unitType, setUnitType] = useState('OFFICE_UNIT');
  const [unitArea, setUnitArea] = useState('120');
  const [unitCapacity, setUnitCapacity] = useState('15');
  const [cityCode, setCityCode] = useState('SHANGHAI');
  const [monthlyRent, setMonthlyRent] = useState('12800');
  const [orientation, setOrientation] = useState('SOUTH');
  const [distanceMeters, setDistanceMeters] = useState('350');
  const [nearbyLandmark, setNearbyLandmark] = useState('2号线静安寺站');
  const [districtName, setDistrictName] = useState('静安核心商圈');
  const [longitude, setLongitude] = useState('121.4450000');
  const [latitude, setLatitude] = useState('31.2240000');
  const [highlights, setHighlights] = useState('全景落地窗,精装直签,近地铁');
  const [submitting, setSubmitting] = useState(false);
  const [lastResponse, setLastResponse] = useState<string>('');
  const [showRawJson, setShowRawJson] = useState(false);

  // Slide-over Drawer: Unit Details & Live Listing Profile Editor
  const [selectedUnit, setSelectedUnit] = useState<RentableResourceRow | null>(null);
  const [editCityCode, setEditCityCode] = useState('SHANGHAI');
  const [editRent, setEditRent] = useState('');
  const [editOrientation, setEditOrientation] = useState('SOUTH');
  const [editDistance, setEditDistance] = useState('');
  const [editLandmark, setEditLandmark] = useState('');
  const [editDistrict, setEditDistrict] = useState('');
  const [editLongitude, setEditLongitude] = useState('');
  const [editLatitude, setEditLatitude] = useState('');
  const [editHighlights, setEditHighlights] = useState('');
  const [savingProfile, setSavingProfile] = useState(false);

  // Certificates & Ownership Units state inside detail drawer
  const [certificates, setCertificates] = useState<AssetCertificateRow[]>([]);
  const [ownershipUnits, setOwnershipUnits] = useState<AssetOwnershipRow[]>([]);
  const [newCertType, setNewCertType] = useState('REAL_ESTATE');
  const [newCertNo, setNewCertNo] = useState('');
  const [newCertExpire, setNewCertExpire] = useState('');
  const [newOwnerName, setNewOwnerName] = useState('');
  const [newOwnerRatio, setNewOwnerRatio] = useState('100');
  const [savingGov, setSavingGov] = useState(false);

  const { setAssetDraft, setAssetActive, setResourceUnit } = useLeasingFlowStore();

  const handlePublishCityChange = (nextCode: string) => {
    setCityCode(nextCode);
    const meta = CITY_OPTIONS.find((c) => c.code === nextCode);
    if (meta) {
      setLongitude(meta.lng);
      setLatitude(meta.lat);
      setDistrictName(meta.district);
      setNearbyLandmark(meta.landmark);
    }
  };

  const loadGovernance = useCallback(async (unit: RentableResourceRow) => {
    const aId = unit.assetId ?? unit.resourceUnitId;
    const [certs, owners] = await Promise.all([
      assetApi.listCertificates(aId, unit.resourceUnitId).catch(() => []),
      assetApi.listOwnershipUnits(aId, unit.resourceUnitId).catch(() => []),
    ]);
    setCertificates(Array.isArray(certs) ? (certs as AssetCertificateRow[]) : []);
    setOwnershipUnits(Array.isArray(owners) ? (owners as AssetOwnershipRow[]) : []);
  }, []);

  const openUnitDetail = (unit: RentableResourceRow) => {
    setSelectedUnit(unit);
    setEditCityCode(unit.cityCode || 'SHANGHAI');
    setEditRent(unit.monthlyRent != null ? String(unit.monthlyRent) : '');
    setEditOrientation(unit.orientation || 'SOUTH');
    setEditDistance(unit.distanceMeters != null ? String(unit.distanceMeters) : '');
    setEditLandmark(unit.nearbyLandmark || '');
    setEditDistrict(unit.districtName || '');
    setEditLongitude(unit.longitude != null ? String(unit.longitude) : '');
    setEditLatitude(unit.latitude != null ? String(unit.latitude) : '');
    setEditHighlights(Array.isArray(unit.highlights) ? unit.highlights.join(',') : '');
    void loadGovernance(unit);
  };

  const handleAddCertificate = async () => {
    if (!selectedUnit || !newCertNo.trim()) {
      message.warning('请输入证书编号');
      return;
    }
    setSavingGov(true);
    try {
      await assetApi.addCertificate(selectedUnit.assetId ?? selectedUnit.resourceUnitId, {
        resourceUnitId: selectedUnit.resourceUnitId,
        certType: newCertType,
        certNo: newCertNo.trim(),
        expireDate: newCertExpire.trim() || null,
        encumbranceStatus: 'CLEAR',
      });
      setNewCertNo('');
      setNewCertExpire('');
      message.success('房源证书已登记');
      await loadGovernance(selectedUnit);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '登记证书失败');
    } finally {
      setSavingGov(false);
    }
  };

  const handleAddOwnershipUnit = async () => {
    if (!selectedUnit || !newOwnerName.trim()) {
      message.warning('请输入归属单位名称');
      return;
    }
    setSavingGov(true);
    try {
      await assetApi.addOwnershipUnit(selectedUnit.assetId ?? selectedUnit.resourceUnitId, {
        resourceUnitId: selectedUnit.resourceUnitId,
        ownerRefType: 'ORG_UNIT',
        ownerUnitName: newOwnerName.trim(),
        ownershipRatio: Number(newOwnerRatio) || 100,
        isPrimary: ownershipUnits.length === 0,
      });
      setNewOwnerName('');
      setNewOwnerRatio('100');
      message.success('归属单位已绑定');
      await loadGovernance(selectedUnit);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '绑定归属单位失败');
    } finally {
      setSavingGov(false);
    }
  };

  const loadLiveOverview = useCallback(async () => {
    setLoadingTable(true);
    try {
      const [resList, resCities, resvData] = await Promise.all([
        assetApi.listRentableResources(1, 50, cityFilter === 'ALL' ? undefined : cityFilter).catch(() => []),
        assetApi.listResourceCities().catch(() => []),
        reservationApi.listReservations().catch(() => ({ items: [] })),
      ]);
      setResources(Array.isArray(resList) ? (resList as RentableResourceRow[]) : []);
      setCityStats(Array.isArray(resCities) ? (resCities as CityStatItem[]) : []);
      const resvArr = Array.isArray(resvData)
        ? resvData
        : Array.isArray((resvData as { items?: unknown[] })?.items)
          ? (resvData as { items: unknown[] }).items
          : [];
      setReservationCount(resvArr.length);
    } finally {
      setLoadingTable(false);
    }
  }, [cityFilter]);

  useEffect(() => {
    loadLiveOverview();
  }, [loadLiveOverview]);

  const loadScopedAssets = useCallback(() => {
    return assetApi
      .listScopedAssets(50)
      .then((res) => setScopedAssetInfo(res))
      .catch(() => setScopedAssetInfo(null));
  }, []);

  useEffect(() => {
    void loadScopedAssets();
  }, [loadScopedAssets]);

  const distinctBuildingOrgIds = useMemo(() => {
    if (!scopedAssetInfo) return [];
    return Array.from(
      new Set(
        scopedAssetInfo.items
          .map((it) => it.orgId)
          .filter((id): id is number => typeof id === 'number' && id > 0),
      ),
    ).sort((a, b) => a - b);
  }, [scopedAssetInfo]);

  const filteredBuildings = useMemo(() => {
    if (!scopedAssetInfo) return [];
    const q = keyword.trim().toLowerCase();
    return scopedAssetInfo.items.filter((b) => {
      if (orgFilter !== 'ALL' && String(b.orgId ?? '') !== orgFilter) return false;
      if (!q) return true;
      return (
        (b.assetName || '').toLowerCase().includes(q) ||
        (b.assetCode || '').toLowerCase().includes(q) ||
        (b.assetType || '').toLowerCase().includes(q)
      );
    });
  }, [scopedAssetInfo, orgFilter, keyword]);

  const buildingColumns: ColumnsType<ScopedAssetItem> = [
    {
      title: '楼栋编码',
      dataIndex: 'assetCode',
      key: 'assetCode',
      width: 150,
      render: (val: string) => <span className="alop-mono">{val}</span>,
    },
    {
      title: '楼栋 / 项目名称',
      dataIndex: 'assetName',
      key: 'assetName',
      render: (val: string) => <strong>{val || '-'}</strong>,
    },
    {
      title: '资产类型',
      dataIndex: 'assetType',
      key: 'assetType',
      width: 120,
      render: (val: string) => <Tag style={{ marginInlineEnd: 0 }}>{val || '-'}</Tag>,
    },
    {
      title: '归属部门',
      dataIndex: 'orgId',
      key: 'orgId',
      width: 110,
      render: (val?: number | null) =>
        val ? <Tag color="blue" style={{ marginInlineEnd: 0 }}>#{val}</Tag> : '-',
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      width: 96,
      render: (val: string) => (
        <Tag color={val === 'ACTIVE' ? 'green' : 'default'} style={{ marginInlineEnd: 0 }}>
          {val === 'ACTIVE' ? '生效中' : val || '-'}
        </Tag>
      ),
    },
  ];

  const filteredResources = useMemo(() => {
    const q = keyword.trim().toLowerCase();
    return resources.filter((r) => {
      const matchType =
        typeFilter === 'ALL'
          ? true
          : typeFilter === 'OFFICE_UNIT'
            ? r.resourceType === 'OFFICE_UNIT'
            : r.resourceType !== 'OFFICE_UNIT';
      if (!matchType) return false;
      if (!q) return true;
      return (
        (r.resourceName || '').toLowerCase().includes(q) ||
        (r.resourceCode || '').toLowerCase().includes(q) ||
        (r.cityName || '').toLowerCase().includes(q) ||
        (r.districtName || '').toLowerCase().includes(q) ||
        (r.nearbyLandmark || '').toLowerCase().includes(q)
      );
    });
  }, [resources, keyword, typeFilter]);

  const totalArea = useMemo(
    () => resources.reduce((acc, r) => acc + (Number(r.area) || 0), 0),
    [resources]
  );

  const availableCount = useMemo(
    () => resources.filter((r) => (r.physicalStatus || 'AVAILABLE') === 'AVAILABLE').length,
    [resources]
  );

  const availableRate =
    resources.length === 0 ? 0 : Math.round((availableCount / resources.length) * 100);

  const typeDistribution = useMemo(() => {
    const palette = ['#0f766e', '#0369a1', '#14b8a6', '#d97706', '#475569'];
    const map = new Map<string, number>();
    for (const r of resources) {
      const k = r.resourceType || 'OFFICE_UNIT';
      map.set(k, (map.get(k) || 0) + 1);
    }
    return Array.from(map.entries()).map(([type, count], idx) => ({
      type,
      label: RESOURCE_TYPE_LABEL[type] || type,
      count,
      pct: resources.length > 0 ? Math.round((count / resources.length) * 100) : 0,
      color: palette[idx % palette.length],
    }));
  }, [resources]);

  const wizardStep = resourceUnitId ? 3 : assetStatus === 'ACTIVE' ? 2 : assetId ? 1 : 0;

  const handleCreateAsset = async () => {
    setSubmitting(true);
    try {
      const data = (await assetApi.createAsset({
        assetCode,
        assetName,
        assetType: 'OFFICE',
        ownershipType: 'OWNED',
        operationMode: 'SELF_OPERATED',
      })) as { id?: number | string };
      if (typeof data?.id === 'number' || typeof data?.id === 'string') {
        const idStr = String(data.id);
        setAssetId(data.id);
        setAssetStatus('DRAFT');
        setAssetDraft(idStr, assetCode);
        message.success(`资产草稿 ${assetCode} 已创建`);
      }
      setLastResponse(JSON.stringify(data, null, 2));
    } catch (err) {
      const msg = err instanceof Error ? err.message : '创建资产失败';
      message.error(msg);
      setLastResponse(msg);
    } finally {
      setSubmitting(false);
    }
  };

  const handleSubmitAsset = async () => {
    if (!assetId) return;
    setSubmitting(true);
    try {
      const data = await assetApi.submitAsset(assetId, 0);
      setAssetStatus('ACTIVE');
      setAssetActive(String(assetId));
      message.success('资产已审批生效，现在可配置价格/朝向/距离并拆分可租单元');
      setLastResponse(JSON.stringify(data, null, 2));
    } catch (err) {
      const msg = err instanceof Error ? err.message : '提交审批失败';
      message.error(msg);
      setLastResponse(msg);
    } finally {
      setSubmitting(false);
    }
  };

  const handleCreateResourceUnit = async () => {
    if (!assetId) return;
    setSubmitting(true);
    const code = `UNIT-${Date.now().toString().slice(-6)}`;
    try {
      const data = (await assetApi.createResource({
        assetId,
        resourceCode: code,
        resourceName: `${assetName} ${code}`,
        resourceType: unitType,
        area: Number(unitArea) || 120.0,
        capacity: Number(unitCapacity) || 15,
        rentable: true,
        sellable: false,
        cityCode: cityCode || null,
        cityName: CITY_NAME_BY_CODE[cityCode] || null,
        monthlyRent: monthlyRent.trim() ? Number(monthlyRent) : null,
        orientation: orientation || null,
        distanceMeters: distanceMeters.trim() ? Number(distanceMeters) : null,
        nearbyLandmark: nearbyLandmark.trim() || null,
        districtName: districtName.trim() || null,
        longitude: longitude.trim() ? Number(longitude) : null,
        latitude: latitude.trim() ? Number(latitude) : null,
        highlights: highlights.trim() || null,
      })) as { resourceUnitId?: number | string; id?: number | string };
      const unitId = data?.resourceUnitId ?? data?.id;
      if (unitId !== undefined) {
        const unitIdStr = String(unitId);
        setResourceUnitId(unitIdStr);
        setResourceCode(code);
        setResourceUnit(unitIdStr, code);
        message.success(`可租单元 ${code} 已上架（含城市/价格/朝向/距离属性）并同步至用户端`);
      }
      setLastResponse(JSON.stringify(data, null, 2));
      loadLiveOverview();
    } catch (err) {
      const msg = err instanceof Error ? err.message : '拆分单元失败';
      message.error(msg);
      setLastResponse(msg);
    } finally {
      setSubmitting(false);
    }
  };

  const handleSaveListingProfile = async () => {
    if (!selectedUnit) return;
    setSavingProfile(true);
    try {
      await assetApi.updateListingProfile(selectedUnit.resourceUnitId, {
        cityCode: editCityCode || null,
        cityName: CITY_NAME_BY_CODE[editCityCode] || null,
        monthlyRent: editRent.trim() ? Number(editRent) : null,
        orientation: editOrientation || null,
        distanceMeters: editDistance.trim() ? Number(editDistance) : null,
        nearbyLandmark: editLandmark.trim() || null,
        districtName: editDistrict.trim() || null,
        longitude: editLongitude.trim() ? Number(editLongitude) : null,
        latitude: editLatitude.trim() ? Number(editLatitude) : null,
        highlights: editHighlights.trim() || null,
      });
      message.success('房源城市、挂牌价格、朝向、坐标与距离信息已更新');
      setSelectedUnit((prev) =>
        prev
          ? {
              ...prev,
              cityCode: editCityCode || null,
              cityName: CITY_NAME_BY_CODE[editCityCode] || null,
              monthlyRent: editRent.trim() ? Number(editRent) : null,
              orientation: editOrientation || null,
              distanceMeters: editDistance.trim() ? Number(editDistance) : null,
              nearbyLandmark: editLandmark.trim() || null,
              districtName: editDistrict.trim() || null,
              longitude: editLongitude.trim() ? Number(editLongitude) : null,
              latitude: editLatitude.trim() ? Number(editLatitude) : null,
              highlights: editHighlights
                .split(/[,，]/)
                .map((s) => s.trim())
                .filter(Boolean),
            }
          : null
      );
      loadLiveOverview();
    } catch (err) {
      message.error(err instanceof Error ? err.message : '更新挂牌属性失败');
    } finally {
      setSavingProfile(false);
    }
  };

  const resetWizard = () => {
    setAssetCode(`BLDG-${Date.now().toString().slice(-4)}`);
    setAssetId(null);
    setAssetStatus('');
    setResourceUnitId('');
    setResourceCode('');
    setLastResponse('');
  };

  const columns: ColumnsType<RentableResourceRow> = [
    {
      title: '房源单元',
      dataIndex: 'resourceName',
      key: 'resourceName',
      ellipsis: true,
      render: (name: string, row) => (
        <div
          style={{ cursor: 'pointer', minWidth: 0 }}
          onClick={() => openUnitDetail(row)}
        >
          <div
            style={{
              fontWeight: 600,
              fontSize: 13.5,
              color: 'var(--alop-ink)',
              whiteSpace: 'nowrap',
              overflow: 'hidden',
              textOverflow: 'ellipsis',
            }}
            title={name}
          >
            {name}
          </div>
          <div className="alop-mono" style={{ color: 'var(--alop-ink-muted)', fontSize: 11.5 }}>
            {row.resourceCode}
            {row.cityName ? ` · ${row.cityName}` : ''}
            {row.districtName ? ` · ${row.districtName}` : ''}
          </div>
        </div>
      ),
    },
    {
      title: '所在城市',
      dataIndex: 'cityName',
      key: 'cityName',
      width: 86,
      render: (val?: string | null, row?: RentableResourceRow) => {
        const label = val || (row?.cityCode ? CITY_NAME_BY_CODE[row.cityCode] || row.cityCode : '');
        return label ? <Tag color="geekblue">{label}</Tag> : <span style={{ color: 'var(--alop-ink-muted)' }}>-</span>;
      },
    },
    {
      title: '业态类型',
      dataIndex: 'resourceType',
      key: 'resourceType',
      width: 102,
      render: (val: string) => <Tag>{RESOURCE_TYPE_LABEL[val] || val}</Tag>,
    },
    {
      title: '月租挂牌价',
      dataIndex: 'monthlyRent',
      key: 'monthlyRent',
      width: 118,
      align: 'right',
      render: (val?: number | null) =>
        val != null ? (
          <span className="alop-mono" style={{ fontWeight: 700, color: 'var(--alop-accent-ink)' }}>
            ¥{Number(val).toLocaleString('zh-CN')}/月
          </span>
        ) : (
          <span style={{ color: 'var(--alop-ink-muted)', fontSize: 12 }}>未定价</span>
        ),
    },
    {
      title: '朝向',
      dataIndex: 'orientation',
      key: 'orientation',
      width: 92,
      render: (val?: string | null) =>
        val ? <Tag color="cyan">{ORIENTATION_LABEL[val] || val}</Tag> : <span style={{ color: 'var(--alop-ink-muted)' }}>-</span>,
    },
    {
      title: '交通距离',
      dataIndex: 'distanceMeters',
      key: 'distanceMeters',
      width: 124,
      render: (val?: number | null, row?: RentableResourceRow) =>
        val != null ? (
          <span className="alop-mono" title={row?.nearbyLandmark || ''}>
            {val >= 1000 ? `${(val / 1000).toFixed(1)} km` : `${val} m`}
          </span>
        ) : (
          <span style={{ color: 'var(--alop-ink-muted)' }}>-</span>
        ),
    },
    {
      title: '面积',
      dataIndex: 'area',
      key: 'area',
      width: 92,
      align: 'right',
      render: (val?: number) => (
        <span className="alop-mono">{val !== undefined ? `${Number(val).toFixed(1)} ㎡` : '-'}</span>
      ),
    },
    {
      title: '状态',
      dataIndex: 'physicalStatus',
      key: 'physicalStatus',
      width: 82,
      render: (val?: string) => {
        const meta = PHYSICAL_STATUS_META[val || 'AVAILABLE'] || { label: val || '可租', color: 'default' };
        return <Tag color={meta.color}>{meta.label}</Tag>;
      },
    },
    {
      title: '操作',
      key: 'action',
      width: 152,
      align: 'right',
      render: (_, row) => (
        <div style={{ display: 'inline-flex', gap: 6 }}>
          <button
            type="button"
            style={{ height: 28, padding: '0 10px', fontSize: 12 }}
            onClick={() => openUnitDetail(row)}
          >
            详情
          </button>
          <button
            type="button"
            className="alop-action-primary"
            style={{ height: 28, padding: '0 10px', fontSize: 12 }}
            onClick={() => {
              setResourceUnit(String(row.resourceUnitId), row.resourceCode);
              onNavigateCrm?.();
            }}
          >
            <span>去预订</span>
            <ArrowRight size={12} />
          </button>
        </div>
      ),
    },
  ];

  return (
    <section className="alop-custom-view" style={{ display: 'flex', flexDirection: 'column', gap: 18 }}>
      <DataScopeStrip label="当前资产数据权限域" data={scopedAssetInfo} unit="栋" />
      {/* Unified Flat Metric Strip */}
      <div className="alop-metrics-bar">
        <div className="alop-metric-cell">
          <span className="alop-metric-label">在租房源单元</span>
          <span className="alop-metric-value">{resources.length}</span>
          <span className="alop-metric-note">当前租户已上架可租单元</span>
        </div>
        <div className="alop-metric-cell">
          <span className="alop-metric-label">挂网可租总面积</span>
          <span className="alop-metric-value">{totalArea.toLocaleString('zh-CN', { minimumFractionDigits: 1, maximumFractionDigits: 1 })} ㎡</span>
          <span className="alop-metric-note">按单元计费面积汇总</span>
        </div>
        <div className="alop-metric-cell">
          <span className="alop-metric-label">活跃排期预订</span>
          <span className="alop-metric-value">{reservationCount}</span>
          <span className="alop-metric-note">档期冲突锁保护中</span>
        </div>
        <div className="alop-metric-cell">
          <span className="alop-metric-label">可立即起租比例</span>
          <span className="alop-metric-value">{availableRate}%</span>
          <span className="alop-metric-note">{availableCount} / {resources.length} 套处于可租状态</span>
        </div>
      </div>

      {/* Portfolio Type Distribution Strip (Swiss Data Viz) */}
      {typeDistribution.length > 0 && (
        <div className="alop-dist-panel">
          <div className="alop-dist-head">
            <span className="alop-dist-title">业态结构分布</span>
            <span className="alop-dist-sub">
              共 {resources.length} 个单元 · 计费面积{' '}
              {totalArea.toLocaleString('zh-CN', { minimumFractionDigits: 1, maximumFractionDigits: 1 })} ㎡
            </span>
          </div>
          <div className="alop-dist-bar" role="img" aria-label="房源业态分布比例条">
            {typeDistribution.map((seg) => (
              <div
                key={seg.type}
                className="alop-dist-seg"
                style={{ width: `${Math.max(seg.pct, 4)}%`, background: seg.color }}
                title={`${seg.label}: ${seg.count} 套 (${seg.pct}%)`}
              />
            ))}
          </div>
          <div className="alop-dist-legend">
            {typeDistribution.map((seg) => (
              <span key={seg.type} className="alop-dist-item">
                <span className="alop-dist-swatch" style={{ background: seg.color }} aria-hidden="true" />
                <span>{seg.label}</span>
                <strong className="alop-mono">
                  {seg.count} ({seg.pct}%)
                </strong>
              </span>
            ))}
          </div>
        </div>
      )}

      {/* Primary Inventory Surface */}
      <div className="alop-panel">
        <div className="alop-toolbar">
          <div className="alop-toolbar-left">
            <h2 className="alop-page-h2">房源资产台账</h2>
            <div className="alop-search-box">
              <MagnifyingGlass size={14} />
              <input
                value={keyword}
                onChange={(e) => setKeyword(e.target.value)}
                placeholder="搜索房源名称、编码、城市或商圈"
                aria-label="搜索房源"
              />
            </div>
            <select
              aria-label="按城市筛选房源"
              value={cityFilter}
              onChange={(e) => setCityFilter(e.target.value)}
              style={{
                height: 32,
                padding: '0 10px',
                borderRadius: 8,
                border: '1px solid var(--alop-border)',
                background: 'var(--alop-surface)',
                color: 'var(--alop-ink)',
                fontSize: 13,
              }}
            >
              <option value="ALL">全部城市</option>
              {CITY_OPTIONS.map((c) => {
                const stat = cityStats.find((s) => s.cityCode === c.code || s.cityName === c.name);
                return (
                  <option key={c.code} value={c.code}>
                    {c.name}
                    {stat ? ` (${stat.listingCount})` : ''}
                  </option>
                );
              })}
            </select>
            <Segmented
              size="middle"
              value={typeFilter}
              onChange={(val) => setTypeFilter(String(val))}
              options={[
                { label: '全部', value: 'ALL' },
                { label: '办公单元', value: 'OFFICE_UNIT' },
                { label: '其他业态', value: 'OTHER' },
              ]}
            />
          </div>

          <div className="alop-toolbar-right">
            {viewMode === 'buildings' && (
              <select
                aria-label="按部门筛选楼栋资产"
                value={orgFilter}
                onChange={(e) => setOrgFilter(e.target.value)}
                style={{
                  height: 32,
                  padding: '0 10px',
                  borderRadius: 8,
                  border: '1px solid var(--alop-border)',
                  background: 'var(--alop-surface)',
                  color: 'var(--alop-ink)',
                  fontSize: 13,
                }}
              >
                <option value="ALL">全部授权部门</option>
                {distinctBuildingOrgIds.map((oid) => (
                  <option key={oid} value={String(oid)}>
                    部门 #{oid}
                  </option>
                ))}
              </select>
            )}
            <Segmented
              size="middle"
              value={viewMode}
              onChange={(val) => setViewMode(val as 'table' | 'gallery' | 'buildings')}
              options={[
                {
                  label: (
                    <span style={{ display: 'inline-flex', alignItems: 'center', gap: 4 }}>
                      <ListBullets size={14} /> 列表
                    </span>
                  ),
                  value: 'table',
                },
                {
                  label: (
                    <span style={{ display: 'inline-flex', alignItems: 'center', gap: 4 }}>
                      <SquaresFour size={14} /> 画廊
                    </span>
                  ),
                  value: 'gallery',
                },
                {
                  label: (
                    <span style={{ display: 'inline-flex', alignItems: 'center', gap: 4 }}>
                      楼栋（部门域）
                    </span>
                  ),
                  value: 'buildings',
                },
              ]}
            />
            <button
              type="button"
              onClick={() => {
                void loadLiveOverview();
                void loadScopedAssets();
              }}
              disabled={loadingTable}
            >
              <ArrowClockwise size={14} />
              <span>刷新</span>
            </button>
            <PermissionGuard code="asset:edit">
              <button
                type="button"
                className="alop-action-primary"
                onClick={() => setCreateDrawerOpen(true)}
              >
                <Plus size={15} weight="bold" />
                <span>新建资产</span>
              </button>
            </PermissionGuard>
          </div>
        </div>

        {viewMode === 'buildings' ? (
          <Table<ScopedAssetItem>
            size="middle"
            rowKey={(r) => String(r.id)}
            columns={buildingColumns}
            dataSource={filteredBuildings}
            loading={loadingTable}
            pagination={{ pageSize: 8, hideOnSinglePage: true }}
            locale={{
              emptyText: (
                <Empty
                  image={Empty.PRESENTED_IMAGE_SIMPLE}
                  description="当前授权部门域下无匹配的楼栋资产"
                />
              ),
            }}
          />
        ) : viewMode === 'table' ? (
          <Table<RentableResourceRow>
            size="middle"
            rowKey={(r) => String(r.resourceUnitId)}
            columns={columns}
            dataSource={filteredResources}
            loading={loadingTable}
            pagination={{ pageSize: 8, hideOnSinglePage: true }}
            locale={{
              emptyText: (
                <Empty
                  image={Empty.PRESENTED_IMAGE_SIMPLE}
                  description="没有匹配的房源单元，可调整关键词或点击右上角新建资产"
                />
              ),
            }}
          />
        ) : (
          <div className="alop-gallery-grid">
            {filteredResources.length === 0 ? (
              <div style={{ gridColumn: '1 / -1', padding: '32px 0' }}>
                <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无匹配房源" />
              </div>
            ) : (
              filteredResources.map((row, idx) => {
                const statusMeta = PHYSICAL_STATUS_META[row.physicalStatus || 'AVAILABLE'] || {
                  label: row.physicalStatus || '可租',
                  color: 'green',
                };
                return (
                  <div key={String(row.resourceUnitId)} className="alop-prop-card">
                    <img
                      className="alop-prop-photo"
                      src={idx % 2 === 0 ? '/images/miniapp-hero-loft.jpg' : '/images/admin-login-hero.jpg'}
                      alt={row.resourceName}
                      loading="lazy"
                    />
                    <div className="alop-prop-body">
                      <div className="alop-prop-head">
                        <div className="alop-prop-name">{row.resourceName}</div>
                        <Tag color={statusMeta.color} style={{ margin: 0 }}>
                          {statusMeta.label}
                        </Tag>
                      </div>
                      <div className="alop-prop-meta">
                        {row.cityName ? `${row.cityName} · ` : ''}
                        {row.resourceCode} · {RESOURCE_TYPE_LABEL[row.resourceType] || row.resourceType}
                        {row.orientation ? ` · ${ORIENTATION_LABEL[row.orientation] || row.orientation}` : ''}
                        {row.distanceMeters != null ? ` · 距地铁 ${row.distanceMeters}m` : ''}
                      </div>
                      <div className="alop-prop-foot">
                        <span className="alop-mono" style={{ fontWeight: 700, color: 'var(--alop-accent-ink)' }}>
                          {row.monthlyRent != null
                            ? `¥${Number(row.monthlyRent).toLocaleString('zh-CN')}/月`
                            : `${row.area !== undefined ? `${Number(row.area).toFixed(1)} ㎡` : '-'}`}
                        </span>
                        <button
                          type="button"
                          className="alop-action-primary"
                          style={{ height: 28, padding: '0 10px', fontSize: 12 }}
                          onClick={() => {
                            setResourceUnit(String(row.resourceUnitId), row.resourceCode);
                            onNavigateCrm?.();
                          }}
                        >
                          <span>去预订</span>
                          <ArrowRight size={12} />
                        </button>
                      </div>
                    </div>
                  </div>
                );
              })
            )}
          </div>
        )}
      </div>

      {/* Guided 3-Step Asset Onboarding & Listing Publishing Drawer */}
      <Drawer
        title="新建楼栋资产与房源上架"
        open={createDrawerOpen}
        onClose={() => setCreateDrawerOpen(false)}
        width={560}
        destroyOnClose={false}
      >
        <div className="alop-form-stack" style={{ gap: 18 }}>
          <Steps
            size="small"
            current={wizardStep}
            items={[
              { title: '录入草稿', description: assetId ? `#${assetId}` : '填写资产信息' },
              { title: '审批生效', description: assetStatus === 'ACTIVE' ? '已生效' : '激活状态' },
              { title: '发布房源', description: resourceCode || '价格/朝向/距离' },
            ]}
          />

          <div className="alop-form-row-2">
            <div className="alop-inline-field">
              <label htmlFor="drawer-asset-code">资产编码</label>
              <input
                id="drawer-asset-code"
                className="alop-input"
                value={assetCode}
                onChange={(e) => setAssetCode(e.target.value)}
                placeholder="例如 BLDG-01"
              />
            </div>

            <div className="alop-inline-field">
              <label htmlFor="drawer-asset-name">资产名称</label>
              <input
                id="drawer-asset-name"
                className="alop-input"
                value={assetName}
                onChange={(e) => setAssetName(e.target.value)}
                placeholder="例如 北门商务中心 A 座"
              />
            </div>
          </div>

          <div
            style={{
              padding: '14px 16px',
              borderRadius: 10,
              background: 'var(--alop-surface-subtle)',
              border: '1px solid var(--alop-border)',
              display: 'flex',
              flexDirection: 'column',
              gap: 12,
            }}
          >
            <div style={{ fontSize: 12.5, fontWeight: 700, color: 'var(--alop-ink)' }}>
              挂牌房源参数（同步开放至用户端城市 · 价格 · 朝向 · 距离筛选）
            </div>

            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="drawer-city">所在城市</label>
                <select
                  id="drawer-city"
                  value={cityCode}
                  onChange={(e) => handlePublishCityChange(e.target.value)}
                >
                  {CITY_OPTIONS.map((c) => (
                    <option key={c.code} value={c.code}>
                      {c.name} ({c.code})
                    </option>
                  ))}
                </select>
              </div>
              <div className="alop-inline-field">
                <label htmlFor="drawer-district">所在商圈</label>
                <input
                  id="drawer-district"
                  className="alop-input"
                  value={districtName}
                  onChange={(e) => setDistrictName(e.target.value)}
                  placeholder="例如 静安核心商圈"
                />
              </div>
            </div>

            <div className="alop-form-row-3">
              <div className="alop-inline-field">
                <label htmlFor="drawer-unit-type">业态类型</label>
                <select id="drawer-unit-type" value={unitType} onChange={(e) => setUnitType(e.target.value)}>
                  <option value="APARTMENT_UNIT">长租公寓</option>
                  <option value="OFFICE_UNIT">办公单元</option>
                  <option value="RETAIL_SHOP">沿街商铺</option>
                  <option value="PARKING_SPACE">专属车位</option>
                </select>
              </div>
              <div className="alop-inline-field">
                <label htmlFor="drawer-unit-area">计费面积 (㎡)</label>
                <input
                  id="drawer-unit-area"
                  className="alop-input"
                  value={unitArea}
                  onChange={(e) => setUnitArea(e.target.value)}
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="drawer-unit-cap">核定容量 (人)</label>
                <input
                  id="drawer-unit-cap"
                  className="alop-input"
                  value={unitCapacity}
                  onChange={(e) => setUnitCapacity(e.target.value)}
                />
              </div>
            </div>

            <div className="alop-form-row-3">
              <div className="alop-inline-field">
                <label htmlFor="drawer-rent">月租挂牌价 (元/月)</label>
                <input
                  id="drawer-rent"
                  className="alop-input"
                  value={monthlyRent}
                  onChange={(e) => setMonthlyRent(e.target.value)}
                  placeholder="例如 5200"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="drawer-orientation">房源朝向</label>
                <select
                  id="drawer-orientation"
                  value={orientation}
                  onChange={(e) => setOrientation(e.target.value)}
                >
                  {ORIENTATION_OPTIONS.map((o) => (
                    <option key={o.code} value={o.code}>
                      {o.label} ({o.code})
                    </option>
                  ))}
                </select>
              </div>
              <div className="alop-inline-field">
                <label htmlFor="drawer-distance">距地铁/地标 (米)</label>
                <input
                  id="drawer-distance"
                  className="alop-input"
                  value={distanceMeters}
                  onChange={(e) => setDistanceMeters(e.target.value)}
                  placeholder="例如 350"
                />
              </div>
            </div>

            <div className="alop-inline-field">
              <label htmlFor="drawer-landmark">临近地铁站 / 地标</label>
              <input
                id="drawer-landmark"
                className="alop-input"
                value={nearbyLandmark}
                onChange={(e) => setNearbyLandmark(e.target.value)}
                placeholder="例如 2号线静安寺站"
              />
            </div>

            <GeoAddressResolver
              defaultCity={cityCode}
              onResolved={(res) => {
                if (res.longitude != null) setLongitude(String(res.longitude));
                if (res.latitude != null) setLatitude(String(res.latitude));
                if (res.district) setDistrictName(res.district);
                if (res.formattedAddress && !nearbyLandmark.trim()) setNearbyLandmark(res.formattedAddress);
              }}
            />

            <div className="alop-form-row-2">
              <div className="alop-inline-field">
                <label htmlFor="drawer-lng">经度 Longitude（用于定位距离计算）</label>
                <input
                  id="drawer-lng"
                  className="alop-input"
                  value={longitude}
                  onChange={(e) => setLongitude(e.target.value)}
                  placeholder="121.4450000"
                />
              </div>
              <div className="alop-inline-field">
                <label htmlFor="drawer-lat">纬度 Latitude（用于定位距离计算）</label>
                <input
                  id="drawer-lat"
                  className="alop-input"
                  value={latitude}
                  onChange={(e) => setLatitude(e.target.value)}
                  placeholder="31.2240000"
                />
              </div>
            </div>

            <div className="alop-inline-field">
              <label htmlFor="drawer-highlights">房源亮点标签（逗号分隔）</label>
              <input
                id="drawer-highlights"
                className="alop-input"
                value={highlights}
                onChange={(e) => setHighlights(e.target.value)}
                placeholder="拎包入住,全景落地窗,近地铁"
              />
            </div>
          </div>

          <div className="alop-btn-row">
            <PermissionGuard code="asset:edit">
              <button
                type="button"
                className="alop-btn-primary"
                onClick={handleCreateAsset}
                disabled={submitting}
              >
                <Plus size={15} weight="bold" />
                <span>创建资产草稿</span>
              </button>
            </PermissionGuard>
            <PermissionGuard code="asset:approve">
              <button
                type="button"
                className="alop-btn-ghost"
                onClick={handleSubmitAsset}
                disabled={!assetId || submitting}
              >
                <CheckCircle size={15} />
                <span>提交审批生效</span>
              </button>
            </PermissionGuard>
            <PermissionGuard code="asset:edit">
              <button
                type="button"
                className="alop-btn-ghost"
                onClick={handleCreateResourceUnit}
                disabled={!assetId || submitting}
              >
                <Cube size={15} />
                <span>拆分可租单元</span>
              </button>
            </PermissionGuard>
          </div>

          {resourceUnitId && (
            <div
              style={{
                padding: '12px 14px',
                borderRadius: 8,
                background: 'var(--alop-accent-soft)',
                border: '1px solid var(--alop-accent-border)',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                gap: 10,
              }}
            >
              <span style={{ fontSize: 13, fontWeight: 600, color: 'var(--alop-accent-ink)' }}>
                单元 {resourceCode} 已上架就绪
              </span>
              <div style={{ display: 'flex', gap: 8 }}>
                <button type="button" className="alop-btn-ghost" onClick={resetWizard}>
                  继续录入
                </button>
                <button
                  type="button"
                  className="alop-btn-primary"
                  style={{ height: 34 }}
                  onClick={() => {
                    setCreateDrawerOpen(false);
                    onNavigateCrm?.();
                  }}
                >
                  <span>前往预订</span>
                  <ArrowRight size={14} />
                </button>
              </div>
            </div>
          )}

          {lastResponse && (
            <div>
              <button
                type="button"
                className="alop-btn-ghost"
                style={{ height: 30, fontSize: 12 }}
                onClick={() => setShowRawJson((v) => !v)}
              >
                {showRawJson ? '收起接口报文' : '查看接口报文'}
              </button>
              {showRawJson && <pre className="alop-debug-pre">{lastResponse}</pre>}
            </div>
          )}
        </div>
      </Drawer>

      {/* Unit Detail & Listing Profile Editor Drawer */}
      <Drawer
        title={selectedUnit ? selectedUnit.resourceName : '房源详情'}
        open={Boolean(selectedUnit)}
        onClose={() => setSelectedUnit(null)}
        width={500}
      >
        {selectedUnit && (
          <div className="alop-form-stack" style={{ gap: 16 }}>
            <img
              src="/images/miniapp-hero-loft.jpg"
              alt={selectedUnit.resourceName}
              style={{ width: '100%', height: 196, objectFit: 'cover', borderRadius: 10 }}
            />
            <Descriptions column={2} bordered size="small">
              <Descriptions.Item label="房源编码">
                <span className="alop-mono">{selectedUnit.resourceCode}</span>
              </Descriptions.Item>
              <Descriptions.Item label="所在城市">
                {selectedUnit.cityName ||
                  (selectedUnit.cityCode ? CITY_NAME_BY_CODE[selectedUnit.cityCode] || selectedUnit.cityCode : '未配置')}
              </Descriptions.Item>
              <Descriptions.Item label="业态类型">
                {RESOURCE_TYPE_LABEL[selectedUnit.resourceType] || selectedUnit.resourceType}
              </Descriptions.Item>
              <Descriptions.Item label="计费面积">
                {selectedUnit.area !== undefined ? `${Number(selectedUnit.area).toFixed(1)} ㎡` : '-'}
              </Descriptions.Item>
              <Descriptions.Item label="核定容量">
                {selectedUnit.capacity !== undefined ? `${selectedUnit.capacity} 人` : '-'}
              </Descriptions.Item>
              <Descriptions.Item label="月租挂牌价">
                <span className="alop-mono">
                  {selectedUnit.monthlyRent != null ? `¥${selectedUnit.monthlyRent}/月` : '未配置'}
                </span>
              </Descriptions.Item>
              <Descriptions.Item label="朝向 / 距离">
                {selectedUnit.orientation ? ORIENTATION_LABEL[selectedUnit.orientation] || selectedUnit.orientation : '-'}
                {selectedUnit.distanceMeters != null ? ` · ${selectedUnit.distanceMeters}m` : ''}
              </Descriptions.Item>
            </Descriptions>

            <PermissionGuard code="asset:edit">
              <div
                style={{
                  padding: '14px 16px',
                  borderRadius: 10,
                  background: 'var(--alop-surface-subtle)',
                  border: '1px solid var(--alop-border)',
                  display: 'flex',
                  flexDirection: 'column',
                  gap: 10,
                }}
              >
                <div style={{ fontSize: 13, fontWeight: 700, color: 'var(--alop-ink)' }}>
                  编辑挂牌参数（城市 · 价格 · 朝向 · 距离）
                </div>
                <div className="alop-form-row-2">
                  <div className="alop-inline-field">
                    <label htmlFor="edit-city">所在城市</label>
                    <select
                      id="edit-city"
                      value={editCityCode}
                      onChange={(e) => setEditCityCode(e.target.value)}
                    >
                      {CITY_OPTIONS.map((c) => (
                        <option key={c.code} value={c.code}>
                          {c.name} ({c.code})
                        </option>
                      ))}
                    </select>
                  </div>
                  <div className="alop-inline-field">
                    <label htmlFor="edit-district">所在商圈</label>
                    <input
                      id="edit-district"
                      className="alop-input"
                      value={editDistrict}
                      onChange={(e) => setEditDistrict(e.target.value)}
                    />
                  </div>
                </div>
                <div className="alop-form-row-3">
                  <div className="alop-inline-field">
                    <label htmlFor="edit-rent">月租 (元/月)</label>
                    <input
                      id="edit-rent"
                      className="alop-input"
                      value={editRent}
                      onChange={(e) => setEditRent(e.target.value)}
                      placeholder="5200"
                    />
                  </div>
                  <div className="alop-inline-field">
                    <label htmlFor="edit-ori">朝向</label>
                    <select
                      id="edit-ori"
                      value={editOrientation}
                      onChange={(e) => setEditOrientation(e.target.value)}
                    >
                      {ORIENTATION_OPTIONS.map((o) => (
                        <option key={o.code} value={o.code}>
                          {o.label}
                        </option>
                      ))}
                    </select>
                  </div>
                  <div className="alop-inline-field">
                    <label htmlFor="edit-dist">距离 (米)</label>
                    <input
                      id="edit-dist"
                      className="alop-input"
                      value={editDistance}
                      onChange={(e) => setEditDistance(e.target.value)}
                      placeholder="300"
                    />
                  </div>
                </div>
                <div className="alop-inline-field">
                  <label htmlFor="edit-landmark">临近地铁 / 地标</label>
                  <input
                    id="edit-landmark"
                    className="alop-input"
                    value={editLandmark}
                    onChange={(e) => setEditLandmark(e.target.value)}
                  />
                </div>
                <div className="alop-form-row-2">
                  <div className="alop-inline-field">
                    <label htmlFor="edit-lng">经度 Longitude</label>
                    <input
                      id="edit-lng"
                      className="alop-input"
                      value={editLongitude}
                      onChange={(e) => setEditLongitude(e.target.value)}
                      placeholder="121.4450000"
                    />
                  </div>
                  <div className="alop-inline-field">
                    <label htmlFor="edit-lat">纬度 Latitude</label>
                    <input
                      id="edit-lat"
                      className="alop-input"
                      value={editLatitude}
                      onChange={(e) => setEditLatitude(e.target.value)}
                      placeholder="31.2240000"
                    />
                  </div>
                </div>
                <div className="alop-inline-field">
                  <label htmlFor="edit-hl">亮点标签（逗号分隔）</label>
                  <input
                    id="edit-hl"
                    className="alop-input"
                    value={editHighlights}
                    onChange={(e) => setEditHighlights(e.target.value)}
                  />
                </div>
                <button
                  type="button"
                  className="alop-btn-ghost"
                  disabled={savingProfile}
                  onClick={handleSaveListingProfile}
                >
                  <FloppyDisk size={15} />
                  <span>{savingProfile ? '保存中...' : '保存挂牌参数'}</span>
                </button>
              </div>
            </PermissionGuard>

            <div
              style={{
                padding: '14px 16px',
                borderRadius: 10,
                background: 'var(--alop-surface-subtle)',
                border: '1px solid var(--alop-border)',
                display: 'flex',
                flexDirection: 'column',
                gap: 10,
              }}
            >
              <div style={{ fontSize: 13, fontWeight: 700, color: 'var(--alop-ink)' }}>
                房源归属单位与证书台账
              </div>

              {ownershipUnits.length === 0 ? (
                <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>暂未绑定归属单位</div>
              ) : (
                ownershipUnits.map((o) => (
                  <div
                    key={String(o.id)}
                    style={{
                      display: 'flex',
                      justifyContent: 'space-between',
                      alignItems: 'center',
                      fontSize: 12.5,
                      padding: '6px 10px',
                      borderRadius: 6,
                      background: 'var(--alop-surface)',
                      border: '1px solid var(--alop-border)',
                    }}
                  >
                    <span>
                      {o.ownerUnitName}
                      {o.isPrimary && <Tag color="blue" style={{ marginLeft: 6 }}>主归属</Tag>}
                    </span>
                    <span className="alop-mono" style={{ fontWeight: 600 }}>
                      {Number(o.ownershipRatio).toFixed(0)}%
                    </span>
                  </div>
                ))
              )}

              <PermissionGuard code="asset:edit">
                <div style={{ display: 'flex', gap: 6 }}>
                  <input
                    className="alop-input"
                    style={{ flex: 1 }}
                    placeholder="归属单位名称"
                    value={newOwnerName}
                    onChange={(e) => setNewOwnerName(e.target.value)}
                  />
                  <input
                    className="alop-input"
                    style={{ width: 72 }}
                    placeholder="占比%"
                    value={newOwnerRatio}
                    onChange={(e) => setNewOwnerRatio(e.target.value)}
                  />
                  <button
                    type="button"
                    className="alop-btn-ghost"
                    disabled={savingGov}
                    onClick={handleAddOwnershipUnit}
                  >
                    绑定
                  </button>
                </div>
              </PermissionGuard>

              <div style={{ height: 1, background: 'var(--alop-border)', margin: '2px 0' }} />

              {certificates.length === 0 ? (
                <div style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>暂未登记房源证书</div>
              ) : (
                certificates.map((c) => {
                  const enc = ENCUMBRANCE_META[c.encumbranceStatus] || { label: c.encumbranceStatus, color: 'default' };
                  return (
                    <div
                      key={String(c.id)}
                      style={{
                        display: 'flex',
                        justifyContent: 'space-between',
                        alignItems: 'center',
                        gap: 8,
                        fontSize: 12,
                        padding: '6px 10px',
                        borderRadius: 6,
                        background: 'var(--alop-surface)',
                        border: '1px solid var(--alop-border)',
                      }}
                    >
                      <div style={{ minWidth: 0 }}>
                        <div style={{ fontWeight: 600 }}>{CERT_TYPE_LABEL[c.certType] || c.certType}</div>
                        <div className="alop-mono" style={{ color: 'var(--alop-ink-muted)', fontSize: 11.5 }}>
                          {c.certNo}
                          {c.expireDate ? ` · 有效期至 ${c.expireDate}` : ''}
                        </div>
                      </div>
                      <Tag color={enc.color} style={{ margin: 0 }}>{enc.label}</Tag>
                    </div>
                  );
                })
              )}

              <PermissionGuard code="asset:edit">
                <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                  <div style={{ display: 'flex', gap: 6 }}>
                    <select
                      value={newCertType}
                      onChange={(e) => setNewCertType(e.target.value)}
                      style={{ width: 120 }}
                    >
                      {Object.entries(CERT_TYPE_LABEL).map(([k, lbl]) => (
                        <option key={k} value={k}>{lbl}</option>
                      ))}
                    </select>
                    <input
                      className="alop-input"
                      style={{ flex: 1 }}
                      placeholder="证书编号"
                      value={newCertNo}
                      onChange={(e) => setNewCertNo(e.target.value)}
                    />
                  </div>
                  <div style={{ display: 'flex', gap: 6 }}>
                    <input
                      className="alop-input"
                      type="date"
                      style={{ flex: 1 }}
                      value={newCertExpire}
                      onChange={(e) => setNewCertExpire(e.target.value)}
                    />
                    <button
                      type="button"
                      className="alop-btn-ghost"
                      disabled={savingGov}
                      onClick={handleAddCertificate}
                    >
                      登记证书
                    </button>
                  </div>
                </div>
              </PermissionGuard>
            </div>

            <button
              type="button"
              className="alop-btn-primary"
              onClick={() => {
                setResourceUnit(String(selectedUnit.resourceUnitId), selectedUnit.resourceCode);
                setSelectedUnit(null);
                onNavigateCrm?.();
              }}
            >
              <span>选中此房源前往预订锁房</span>
              <ArrowRight size={15} />
            </button>
          </div>
        )}
      </Drawer>

      <ResourceMediaStudio />
    </section>
  );
};
