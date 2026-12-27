import { request } from '@/utils/request'

export interface GeoResult {
  status: 'OK' | 'CACHE_HIT' | 'NOT_CONFIGURED' | 'QUOTA_EXCEEDED' | 'PROVIDER_ERROR'
  provider: string
  mode: 'PLATFORM_MANAGED' | 'TENANT_DIRECT'
  formattedAddress?: string | null
  province?: string | null
  city?: string | null
  cityCode?: string | null
  district?: string | null
  township?: string | null
  adcode?: string | null
  street?: string | null
  streetNumber?: string | null
  longitude?: number | null
  latitude?: number | null
  level?: string | null
  message?: string | null
}

export function reverseGeocode(lat: number, lng: number, radius = 1000) {
  return request<GeoResult>({
    url: `/api/app/v1/geo/regeo?lat=${encodeURIComponent(lat)}&lng=${encodeURIComponent(lng)}&radius=${radius}`,
    method: 'GET'
  })
}

export interface PoiItem {
  name: string | null
  type: string | null
  address: string | null
  distanceMeters: number
  longitude: number | null
  latitude: number | null
}

export interface PoiAroundResult {
  status: 'OK' | 'CACHE_HIT' | 'NOT_CONFIGURED' | 'QUOTA_EXCEEDED' | 'PROVIDER_ERROR'
  provider: string
  mode: 'PLATFORM_MANAGED' | 'TENANT_DIRECT'
  category: string
  items: PoiItem[]
  message?: string | null
}

export function fetchPoiAround(
  lat: number,
  lng: number,
  category: 'subway' | 'mall' | 'hospital' | 'school' = 'subway',
  radius = 2000
) {
  return request<PoiAroundResult>({
    url: `/api/app/v1/geo/poi-around?lat=${encodeURIComponent(lat)}&lng=${encodeURIComponent(lng)}&category=${encodeURIComponent(category)}&radius=${radius}`,
    method: 'GET'
  })
}
