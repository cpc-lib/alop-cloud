import { reverseGeocode } from '@/api/geo'

export interface CitySelection {
  code: string
  name: string
  latitude: number
  longitude: number
}

export interface UserLocation {
  label: string
  address: string
  latitude: number
  longitude: number
  cityCode?: string
  cityName?: string
  source: 'GPS' | 'PRESET' | 'CUSTOM'
}

export interface LandmarkPreset {
  cityCode: string
  cityName: string
  label: string
  address: string
  latitude: number
  longitude: number
}

const LOCATION_STORAGE_KEY = 'alop_user_location'
const CITY_STORAGE_KEY = 'alop_selected_city'

export const CITY_OPTIONS: CitySelection[] = [
  { code: 'SHANGHAI', name: '上海', latitude: 31.224, longitude: 121.445 },
  { code: 'BEIJING', name: '北京', latitude: 39.9088, longitude: 116.4618 },
  { code: 'SHENZHEN', name: '深圳', latitude: 22.5405, longitude: 113.9435 },
  { code: 'HANGZHOU', name: '杭州', latitude: 30.251, longitude: 120.213 },
  { code: 'GUANGZHOU', name: '广州', latitude: 23.119, longitude: 113.3245 },
  { code: 'CHENGDU', name: '成都', latitude: 30.5728, longitude: 104.0668 }
]

export const LANDMARK_PRESETS: LandmarkPreset[] = [
  // 上海
  { cityCode: 'SHANGHAI', cityName: '上海', label: '静安寺', address: '上海市静安区静安寺商圈', latitude: 31.224, longitude: 121.445 },
  { cityCode: 'SHANGHAI', cityName: '上海', label: '陕西南路', address: '上海市黄浦区淮海中路陕西南路', latitude: 31.216, longitude: 121.458 },
  { cityCode: 'SHANGHAI', cityName: '上海', label: '人民广场', address: '上海市黄浦区人民广场', latitude: 31.232, longitude: 121.475 },
  { cityCode: 'SHANGHAI', cityName: '上海', label: '徐家汇', address: '上海市徐汇区徐家汇中心', latitude: 31.195, longitude: 121.437 },
  { cityCode: 'SHANGHAI', cityName: '上海', label: '徐汇滨江', address: '上海市徐汇区龙华中路滨江', latitude: 31.186, longitude: 121.461 },
  { cityCode: 'SHANGHAI', cityName: '上海', label: '前滩商圈', address: '上海市浦东新区前滩太古里', latitude: 31.153, longitude: 121.48 },
  { cityCode: 'SHANGHAI', cityName: '上海', label: '漕河泾', address: '上海市徐汇区漕河泾开发区', latitude: 31.171, longitude: 121.402 },
  // 北京
  { cityCode: 'BEIJING', cityName: '北京', label: '国贸CBD', address: '北京市朝阳区国贸中心', latitude: 39.9088, longitude: 116.4618 },
  { cityCode: 'BEIJING', cityName: '北京', label: '望京SOHO', address: '北京市朝阳区望京核心区', latitude: 39.9968, longitude: 116.4806 },
  { cityCode: 'BEIJING', cityName: '北京', label: '中关村', address: '北京市海淀区中关村广场', latitude: 39.9834, longitude: 116.3164 },
  { cityCode: 'BEIJING', cityName: '北京', label: '金融街', address: '北京市西城区金融街', latitude: 39.9142, longitude: 116.3622 },
  // 深圳
  { cityCode: 'SHENZHEN', cityName: '深圳', label: '南山科技园', address: '深圳市南山区高新园', latitude: 22.5405, longitude: 113.9435 },
  { cityCode: 'SHENZHEN', cityName: '深圳', label: '福田CBD', address: '深圳市福田区购物公园', latitude: 22.5345, longitude: 114.0545 },
  { cityCode: 'SHENZHEN', cityName: '深圳', label: '后海中心', address: '深圳市南山区后海海岸城', latitude: 22.517, longitude: 113.937 },
  // 杭州
  { cityCode: 'HANGZHOU', cityName: '杭州', label: '钱江新城', address: '杭州市上城区市民中心', latitude: 30.251, longitude: 120.213 },
  { cityCode: 'HANGZHOU', cityName: '杭州', label: '未来科技城', address: '杭州市余杭区创景路', latitude: 30.2815, longitude: 120.004 },
  { cityCode: 'HANGZHOU', cityName: '杭州', label: '武林广场', address: '杭州市拱墅区武林商圈', latitude: 30.271, longitude: 120.163 },
  // 广州
  { cityCode: 'GUANGZHOU', cityName: '广州', label: '珠江新城', address: '广州市天河区珠江新城', latitude: 23.119, longitude: 113.3245 },
  { cityCode: 'GUANGZHOU', cityName: '广州', label: '琶洲CBD', address: '广州市海珠区琶洲西区', latitude: 23.103, longitude: 113.368 },
  // 成都
  { cityCode: 'CHENGDU', cityName: '成都', label: '高新金融城', address: '成都市高新区交子公园', latitude: 30.5728, longitude: 104.0668 },
  { cityCode: 'CHENGDU', cityName: '成都', label: '太古里春熙路', address: '成都市锦江区春熙路', latitude: 30.654, longitude: 104.081 }
]

export function findCityByCodeOrName(input?: string | null): CitySelection | null {
  if (!input) return null
  const raw = input.trim().replace(/市$/, '')
  if (!raw) return null
  const upper = raw.toUpperCase()
  return CITY_OPTIONS.find((c) => c.code === upper || c.name === raw) || null
}

export function getLandmarksForCity(cityCode?: string | null): LandmarkPreset[] {
  if (!cityCode) {
    return LANDMARK_PRESETS.filter((p) =>
      ['静安寺', '陕西南路', '国贸CBD', '南山科技园', '钱江新城', '珠江新城', '高新金融城'].includes(p.label)
    )
  }
  const upper = cityCode.trim().toUpperCase()
  const list = LANDMARK_PRESETS.filter((p) => p.cityCode === upper)
  return list.length > 0 ? list : LANDMARK_PRESETS.slice(0, 7)
}

export function getSavedCity(): CitySelection | null {
  try {
    const raw = uni.getStorageSync(CITY_STORAGE_KEY)
    if (!raw || typeof raw !== 'object' || !raw.code || !raw.name) return null
    return raw as CitySelection
  } catch {
    return null
  }
}

export function saveCity(city: CitySelection): void {
  uni.setStorageSync(CITY_STORAGE_KEY, city)
}

export function clearCity(): void {
  uni.removeStorageSync(CITY_STORAGE_KEY)
}

export function getSavedUserLocation(): UserLocation | null {
  try {
    const raw = uni.getStorageSync(LOCATION_STORAGE_KEY)
    if (!raw || typeof raw !== 'object') return null
    if (typeof raw.latitude !== 'number' || typeof raw.longitude !== 'number') return null
    return raw as UserLocation
  } catch {
    return null
  }
}

export function saveUserLocation(loc: UserLocation): void {
  uni.setStorageSync(LOCATION_STORAGE_KEY, loc)
}

export function clearUserLocation(): void {
  uni.removeStorageSync(LOCATION_STORAGE_KEY)
}

export function matchLandmarkByAddress(input: string, preferredCityCode?: string | null): LandmarkPreset | null {
  const q = input.trim().toLowerCase()
  if (!q) return null
  const pool = preferredCityCode
    ? [
        ...LANDMARK_PRESETS.filter((p) => p.cityCode === preferredCityCode.toUpperCase()),
        ...LANDMARK_PRESETS.filter((p) => p.cityCode !== preferredCityCode.toUpperCase())
      ]
    : LANDMARK_PRESETS
  return (
    pool.find((p) => {
      const lbl = p.label.toLowerCase()
      const addr = p.address.toLowerCase()
      return lbl.includes(q) || addr.includes(q) || q.includes(lbl)
    }) || null
  )
}

export function formatDistance(meters?: number | null): string {
  if (meters === null || meters === undefined || !Number.isFinite(Number(meters))) return ''
  const m = Math.round(Number(meters))
  if (m >= 1000) {
    const km = m / 1000
    const formatted = km >= 10 || m % 1000 === 0 ? km.toFixed(0) : km.toFixed(1)
    return `${formatted}km`
  }
  return `${m}m`
}

export function haversineMeters(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const R = 6_371_000
  const toRad = (deg: number) => (deg * Math.PI) / 180
  const dLat = toRad(lat2 - lat1)
  const dLon = toRad(lon2 - lon1)
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2)
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
  return Math.round(R * c)
}

/** Attempt native/H5 geolocation and auto-detect nearest city & landmark. */
export function requestCurrentLocation(): Promise<UserLocation> {
  return new Promise((resolve, reject) => {
    uni.getLocation({
      type: 'gcj02',
      success: async (res) => {
        const lat = Number(res.latitude)
        const lng = Number(res.longitude)
        let nearest = LANDMARK_PRESETS[0]
        let bestDist = Infinity
        for (const p of LANDMARK_PRESETS) {
          const d = haversineMeters(lat, lng, p.latitude, p.longitude)
          if (d < bestDist) {
            bestDist = d
            nearest = p
          }
        }
        let cityMatch = bestDist <= 50_000 ? findCityByCodeOrName(nearest.cityCode) : null
        let label = bestDist <= 3000 ? `${nearest.label}附近` : cityMatch ? `${cityMatch.name}当前位置` : '当前位置'
        let address = `${label} (${lat.toFixed(4)}, ${lng.toFixed(4)})`

        // Prefer backend AMap georegeo (alop-infra) when configured; fail-safe fallback to preset landmarks.
        try {
          const geo = await reverseGeocode(lat, lng)
          if (geo && (geo.status === 'OK' || geo.status === 'CACHE_HIT')) {
            if (geo.city) {
              const matched = findCityByCodeOrName(geo.city.replace(/市$/, ''))
              if (matched) cityMatch = matched
            }
            const shortLabel = [geo.district, geo.township || geo.street].filter(Boolean).join('·')
            if (shortLabel) label = shortLabel
            if (geo.formattedAddress) address = geo.formattedAddress
          }
        } catch {
          // Unauthenticated or unconfigured key — keep landmark preset fallback.
        }

        if (cityMatch) {
          saveCity(cityMatch)
        }
        const loc: UserLocation = {
          label,
          address,
          latitude: Number(lat.toFixed(6)),
          longitude: Number(lng.toFixed(6)),
          cityCode: cityMatch?.code,
          cityName: cityMatch?.name,
          source: 'GPS'
        }
        saveUserLocation(loc)
        resolve(loc)
      },
      fail: () => {
        reject(new Error('未能获取设备定位权限，请直接选择城市商圈或手动输入地址设置位置'))
      }
    })
  })
}
