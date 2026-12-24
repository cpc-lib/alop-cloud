import { findCityByCodeOrName, haversineMeters } from '@/utils/userLocation'

export interface PublicResourceItem {
  resourceUnitId: number
  assetId: number
  resourceCode: string
  resourceName: string
  resourceType: string
  area: number
  capacity: number
  rentable: boolean
  sellable: boolean
  physicalStatus: string
  saleStatus: string
  cityCode: string
  cityName: string
  monthlyRent: number
  orientation: string
  distanceMeters: number
  distanceFromUserMeters?: number
  distanceSource?: 'USER_LOCATION' | 'LANDMARK'
  referenceLocation?: string
  nearbyLandmark: string
  districtName: string
  longitude: number
  latitude: number
  highlights: string[]
  coverImage?: string
  isShowcase?: boolean
}

export interface CityStatOption {
  cityCode: string
  cityName: string
  listingCount: number
}

export const PUBLIC_SHOWCASE_RESOURCES: PublicResourceItem[] = [
  // 上海 (8)
  {
    resourceUnitId: 9001,
    assetId: 101,
    resourceCode: 'APT-A802',
    resourceName: '云杉雅寓 · 朝南阳光一居 Loft',
    resourceType: 'APARTMENT_UNIT',
    area: 58.5,
    capacity: 2,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'SHANGHAI',
    cityName: '上海',
    monthlyRent: 5200,
    orientation: 'SOUTH',
    distanceMeters: 300,
    nearbyLandmark: '2号线静安寺站',
    districtName: '静安核心',
    longitude: 121.445,
    latitude: 31.224,
    highlights: ['拎包入住', '全景落地窗', '民水民电'],
    coverImage: '/static/images/listing-apartment.jpg',
    isShowcase: true
  },
  {
    resourceUnitId: 9007,
    assetId: 106,
    resourceCode: 'APT-F1108',
    resourceName: '梧桐里设计公寓 · 淮海路东南轻奢一居',
    resourceType: 'APARTMENT_UNIT',
    area: 66.0,
    capacity: 2,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'SHANGHAI',
    cityName: '上海',
    monthlyRent: 6400,
    orientation: 'SOUTHEAST',
    distanceMeters: 380,
    nearbyLandmark: '10号线陕西南路站',
    districtName: '淮海中路',
    longitude: 121.458,
    latitude: 31.216,
    highlights: ['设计师精装', '可养宠', '步行至地铁 5 分钟'],
    coverImage: '/static/images/miniapp-hero-loft.jpg',
    isShowcase: true
  },
  {
    resourceUnitId: 9008,
    assetId: 107,
    resourceCode: 'APT-G903',
    resourceName: '长乐雅居 · 法租界朝南阳光两居',
    resourceType: 'APARTMENT_UNIT',
    area: 82.0,
    capacity: 3,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'SHANGHAI',
    cityName: '上海',
    monthlyRent: 7600,
    orientation: 'SOUTH',
    distanceMeters: 520,
    nearbyLandmark: '1号线常熟路站',
    districtName: '衡复风貌区',
    longitude: 121.451,
    latitude: 31.212,
    highlights: ['法式阳台', '全屋地暖', '安静小区'],
    coverImage: '/static/images/listing-apartment.jpg',
    isShowcase: true
  },
  {
    resourceUnitId: 9005,
    assetId: 104,
    resourceCode: 'APT-D405',
    resourceName: '青禾青年公寓 · 精装朝东独立单间',
    resourceType: 'APARTMENT_UNIT',
    area: 36.0,
    capacity: 1,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'SHANGHAI',
    cityName: '上海',
    monthlyRent: 3400,
    orientation: 'EAST',
    distanceMeters: 420,
    nearbyLandmark: '9号线漕河泾站',
    districtName: '漕河泾科创园',
    longitude: 121.402,
    latitude: 31.171,
    highlights: ['独立卫浴', '智能门锁', '免费健身房'],
    coverImage: '/static/images/miniapp-hero-loft.jpg',
    isShowcase: true
  },
  {
    resourceUnitId: 9006,
    assetId: 105,
    resourceCode: 'APT-E1602',
    resourceName: '滨江悦府 · 南北通透精装两居',
    resourceType: 'APARTMENT_UNIT',
    area: 96.0,
    capacity: 4,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'SHANGHAI',
    cityName: '上海',
    monthlyRent: 8600,
    orientation: 'NORTH_SOUTH',
    distanceMeters: 850,
    nearbyLandmark: '11号线龙华站',
    districtName: '徐汇滨江',
    longitude: 121.456,
    latitude: 31.176,
    highlights: ['南北通透', '双阳台江景', '全套品牌家电'],
    coverImage: '/static/images/listing-apartment.jpg',
    isShowcase: true
  },
  {
    resourceUnitId: 9002,
    assetId: 102,
    resourceCode: 'SUITE-B1201',
    resourceName: '北门商务中心 A 座 · 12F 东南采光办公套间',
    resourceType: 'OFFICE_UNIT',
    area: 145.0,
    capacity: 18,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'SHANGHAI',
    cityName: '上海',
    monthlyRent: 18800,
    orientation: 'SOUTHEAST',
    distanceMeters: 480,
    nearbyLandmark: '12号线龙华中路站',
    districtName: '徐汇滨江商务区',
    longitude: 121.461,
    latitude: 31.186,
    highlights: ['精装带家具', '双面采光', '可注册公司'],
    coverImage: '/static/images/listing-office.jpg',
    isShowcase: true
  },
  {
    resourceUnitId: 9003,
    assetId: 103,
    resourceCode: 'SHOP-C103',
    resourceName: '星悦里商业街 · 1F 朝南拱窗临街铺',
    resourceType: 'RETAIL_SHOP',
    area: 86.0,
    capacity: 25,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'SHANGHAI',
    cityName: '上海',
    monthlyRent: 14500,
    orientation: 'SOUTH',
    distanceMeters: 620,
    nearbyLandmark: '8号线东方体育中心站',
    districtName: '前滩商圈',
    longitude: 121.48,
    latitude: 31.153,
    highlights: ['4.8m 挑高', '独立外摆区', '支持咖啡轻餐'],
    coverImage: '/static/images/listing-shop.jpg',
    isShowcase: true
  },
  {
    resourceUnitId: 9004,
    assetId: 102,
    resourceCode: 'PARK-P208',
    resourceName: '地下 B2 专属新能源充电车位',
    resourceType: 'PARKING_SPACE',
    area: 15.0,
    capacity: 1,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'SHANGHAI',
    cityName: '上海',
    monthlyRent: 680,
    orientation: 'NORTH',
    distanceMeters: 150,
    nearbyLandmark: '北门中心 A 座电梯口',
    districtName: '北门中心地库',
    longitude: 121.461,
    latitude: 31.186,
    highlights: ['7kW 独立充电桩', '固定车位', '24h 门禁'],
    coverImage: '/static/images/listing-parking.jpg',
    isShowcase: true
  },
  // 北京 (3)
  {
    resourceUnitId: 9101,
    assetId: 201,
    resourceCode: 'BJ-GM1806',
    resourceName: '国贸天际公寓 · 朝南 CBD 景观一居',
    resourceType: 'APARTMENT_UNIT',
    area: 64.0,
    capacity: 2,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'BEIJING',
    cityName: '北京',
    monthlyRent: 6800,
    orientation: 'SOUTH',
    distanceMeters: 320,
    nearbyLandmark: '10号线国贸站',
    districtName: '国贸CBD',
    longitude: 116.4618,
    latitude: 39.9088,
    highlights: ['高层城市夜景', '集中供暖', '国贸直达'],
    coverImage: '/static/images/listing-apartment.jpg',
    isShowcase: true
  },
  {
    resourceUnitId: 9102,
    assetId: 202,
    resourceCode: 'BJ-SJ601',
    resourceName: '双井悦舍 · 朝南阳光轻奢一居',
    resourceType: 'APARTMENT_UNIT',
    area: 56.0,
    capacity: 2,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'BEIJING',
    cityName: '北京',
    monthlyRent: 5900,
    orientation: 'SOUTH',
    distanceMeters: 380,
    nearbyLandmark: '10号线双井站',
    districtName: '双井商圈',
    longitude: 116.462,
    latitude: 39.8965,
    highlights: ['精装拎包', '可短租', '近富力城'],
    coverImage: '/static/images/miniapp-hero-loft.jpg',
    isShowcase: true
  },
  {
    resourceUnitId: 9103,
    assetId: 203,
    resourceCode: 'BJ-WJ902',
    resourceName: '望京智汇中心 · 16F 东南采光科技办公间',
    resourceType: 'OFFICE_UNIT',
    area: 168.0,
    capacity: 22,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'BEIJING',
    cityName: '北京',
    monthlyRent: 21600,
    orientation: 'SOUTHEAST',
    distanceMeters: 460,
    nearbyLandmark: '15号线望京东站',
    districtName: '望京SOHO',
    longitude: 116.4806,
    latitude: 39.9968,
    highlights: ['整层精装', '独立会议室', '双地铁'],
    coverImage: '/static/images/listing-office.jpg',
    isShowcase: true
  },
  // 深圳 (2)
  {
    resourceUnitId: 9201,
    assetId: 301,
    resourceCode: 'SZ-NS1205',
    resourceName: '南山云谷公寓 · 高新园朝南极简一居',
    resourceType: 'APARTMENT_UNIT',
    area: 52.0,
    capacity: 2,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'SHENZHEN',
    cityName: '深圳',
    monthlyRent: 5600,
    orientation: 'SOUTH',
    distanceMeters: 280,
    nearbyLandmark: '1号线高新园站',
    districtName: '南山科技园',
    longitude: 113.9435,
    latitude: 22.5405,
    highlights: ['步行上班', '全屋智能家居', '独立阳台'],
    coverImage: '/static/images/listing-apartment.jpg',
    isShowcase: true
  },
  {
    resourceUnitId: 9202,
    assetId: 302,
    resourceCode: 'SZ-FT2201',
    resourceName: '福田星河雅苑 · 南北通透高层两居',
    resourceType: 'APARTMENT_UNIT',
    area: 89.0,
    capacity: 3,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'SHENZHEN',
    cityName: '深圳',
    monthlyRent: 9400,
    orientation: 'NORTH_SOUTH',
    distanceMeters: 350,
    nearbyLandmark: '3号线购物公园站',
    districtName: '福田CBD',
    longitude: 114.0545,
    latitude: 22.5345,
    highlights: ['南北通透', '双公园景观', '品质物业'],
    coverImage: '/static/images/miniapp-hero-loft.jpg',
    isShowcase: true
  },
  // 杭州 (2)
  {
    resourceUnitId: 9301,
    assetId: 401,
    resourceCode: 'HZ-QJ1508',
    resourceName: '钱江映月公馆 · 朝南一线江景一居',
    resourceType: 'APARTMENT_UNIT',
    area: 62.0,
    capacity: 2,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'HANGZHOU',
    cityName: '杭州',
    monthlyRent: 4900,
    orientation: 'SOUTH',
    distanceMeters: 360,
    nearbyLandmark: '4号线市民中心站',
    districtName: '钱江新城',
    longitude: 120.213,
    latitude: 30.251,
    highlights: ['钱塘江景', '全景飘窗', '近万象城'],
    coverImage: '/static/images/listing-apartment.jpg',
    isShowcase: true
  },
  {
    resourceUnitId: 9302,
    assetId: 402,
    resourceCode: 'HZ-WL806',
    resourceName: '未来云栖公寓 · 东南精装一居 Loft',
    resourceType: 'APARTMENT_UNIT',
    area: 48.0,
    capacity: 2,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'HANGZHOU',
    cityName: '杭州',
    monthlyRent: 3800,
    orientation: 'SOUTHEAST',
    distanceMeters: 420,
    nearbyLandmark: '5号线创景路站',
    districtName: '未来科技城',
    longitude: 120.004,
    latitude: 30.2815,
    highlights: ['双层复式', '免费健身区', '可办居住证'],
    coverImage: '/static/images/miniapp-hero-loft.jpg',
    isShowcase: true
  },
  // 成都 (1)
  {
    resourceUnitId: 9401,
    assetId: 501,
    resourceCode: 'CD-JR1002',
    resourceName: '交子悦居 · 金融城朝南精装两居',
    resourceType: 'APARTMENT_UNIT',
    area: 84.0,
    capacity: 3,
    rentable: true,
    sellable: false,
    physicalStatus: 'AVAILABLE',
    saleStatus: 'NOT_FOR_SALE',
    cityCode: 'CHENGDU',
    cityName: '成都',
    monthlyRent: 3600,
    orientation: 'SOUTH',
    distanceMeters: 310,
    nearbyLandmark: '1号线金融城站',
    districtName: '高新金融城',
    longitude: 104.0668,
    latitude: 30.5728,
    highlights: ['交子双塔夜景', '民水民电', '可养宠'],
    coverImage: '/static/images/listing-apartment.jpg',
    isShowcase: true
  }
]

export function getShowcaseCities(): CityStatOption[] {
  const map = new Map<string, CityStatOption>()
  for (const r of PUBLIC_SHOWCASE_RESOURCES) {
    const existing = map.get(r.cityCode)
    if (existing) {
      existing.listingCount += 1
    } else {
      map.set(r.cityCode, { cityCode: r.cityCode, cityName: r.cityName, listingCount: 1 })
    }
  }
  return Array.from(map.values()).sort((a, b) => b.listingCount - a.listingCount)
}

export function filterShowcaseResources(params?: Record<string, any>): PublicResourceItem[] {
  const kw = String(params?.keyword || '').trim().toLowerCase()
  const type = String(params?.resourceType || '').trim()
  const rawCity = String(params?.city || params?.cityCode || '').trim()
  const cityNorm = rawCity ? rawCity.replace(/市$/, '') : ''
  const cityPreset = cityNorm ? findCityByCodeOrName(cityNorm) : null

  const priceMin = params?.priceMin !== undefined && params?.priceMin !== '' ? Number(params.priceMin) : null
  const priceMax = params?.priceMax !== undefined && params?.priceMax !== '' ? Number(params.priceMax) : null
  const minDist =
    params?.minDistanceMeters !== undefined && params?.minDistanceMeters !== ''
      ? Number(params.minDistanceMeters)
      : null
  const maxDist =
    params?.maxDistanceMeters !== undefined && params?.maxDistanceMeters !== ''
      ? Number(params.maxDistanceMeters)
      : null
  const userLat = params?.userLat !== undefined && params?.userLat !== '' ? Number(params.userLat) : null
  const userLng = params?.userLng !== undefined && params?.userLng !== '' ? Number(params.userLng) : null
  const locationAddress = String(params?.locationAddress || '').trim()
  const useGeo = userLat !== null && userLng !== null && Number.isFinite(userLat) && Number.isFinite(userLng)

  const orientations = String(params?.orientation || '')
    .split(',')
    .map((s) => s.trim().toUpperCase())
    .filter(Boolean)
  const sortBy = String(params?.sortBy || 'DEFAULT').toUpperCase()

  const mapped = PUBLIC_SHOWCASE_RESOURCES.map((item) => {
    if (!useGeo) {
      return { ...item, distanceSource: 'LANDMARK' as const }
    }
    const dist = haversineMeters(userLat!, userLng!, item.latitude, item.longitude)
    return {
      ...item,
      distanceMeters: dist,
      distanceFromUserMeters: dist,
      distanceSource: 'USER_LOCATION' as const,
      referenceLocation: locationAddress || '定位点'
    }
  })

  const filtered = mapped.filter((item) => {
    if (type && item.resourceType !== type) return false
    if (cityNorm) {
      const targetCode = cityPreset?.code || cityNorm.toUpperCase()
      const targetName = cityPreset?.name || cityNorm
      if (item.cityCode.toUpperCase() !== targetCode && item.cityName !== targetName) {
        return false
      }
    }
    if (priceMin !== null && Number.isFinite(priceMin) && item.monthlyRent < priceMin) return false
    if (priceMax !== null && Number.isFinite(priceMax) && item.monthlyRent > priceMax) return false
    if (orientations.length > 0 && !orientations.includes(item.orientation.toUpperCase())) return false
    if (minDist !== null && Number.isFinite(minDist) && item.distanceMeters < minDist) return false
    if (maxDist !== null && Number.isFinite(maxDist) && item.distanceMeters > maxDist) return false
    if (kw) {
      const hay =
        `${item.resourceName} ${item.resourceCode} ${item.cityName} ${item.districtName} ${item.nearbyLandmark} ${item.highlights.join(' ')}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })

  if (sortBy === 'PRICE_ASC') {
    filtered.sort((a, b) => a.monthlyRent - b.monthlyRent)
  } else if (sortBy === 'PRICE_DESC') {
    filtered.sort((a, b) => b.monthlyRent - a.monthlyRent)
  } else if (sortBy === 'DISTANCE_ASC') {
    filtered.sort((a, b) => a.distanceMeters - b.distanceMeters)
  } else if (sortBy === 'AREA_DESC') {
    filtered.sort((a, b) => b.area - a.area)
  }
  return filtered
}
