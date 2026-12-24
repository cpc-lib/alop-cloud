import {
  filterShowcaseResources,
  getShowcaseCities,
  PUBLIC_SHOWCASE_RESOURCES,
  type CityStatOption
} from '@/data/publicShowcase'
import { request } from '@/utils/request'
import { getToken } from '@/utils/token'

export const listPublicResources = (params?: Record<string, any>) =>
  request<any>({
    url: '/api/app/v1/public/resources',
    method: 'GET',
    data: params,
    allowAnonymous: true
  })

export const listPublicCities = () =>
  request<any>({
    url: '/api/app/v1/public/resources/cities',
    method: 'GET',
    allowAnonymous: true
  })

export const getPublicResource = (id: string | number) =>
  request<any>({
    url: `/api/app/v1/public/resources/detail?id=${encodeURIComponent(String(id))}`,
    method: 'GET',
    allowAnonymous: true
  })

export async function listCities(): Promise<CityStatOption[]> {
  if (getToken()) {
    try {
      const res = await request<any>({
        url: '/api/app/v1/resources/cities',
        method: 'GET',
        allowAnonymous: true
      })
      if (Array.isArray(res) && res.length > 0) return res
    } catch {
      // fall through to public catalog
    }
  }
  try {
    const pub = await listPublicCities()
    if (Array.isArray(pub) && pub.length > 0) return pub
  } catch {
    // offline / local standalone preview fallback
  }
  return getShowcaseCities()
}

export async function listResources(params?: Record<string, any>): Promise<any[]> {
  if (getToken()) {
    try {
      const res = await request<any>({
        url: '/api/app/v1/resources',
        method: 'GET',
        data: params,
        allowAnonymous: true
      })
      if (Array.isArray(res)) return res
    } catch {
      // fall through to public catalog
    }
  }
  try {
    const pub = await listPublicResources(params)
    if (Array.isArray(pub)) return pub
  } catch {
    // offline / local standalone preview fallback
  }
  return filterShowcaseResources(params)
}

export async function getResource(id: string | number): Promise<any> {
  if (getToken()) {
    try {
      return await request<any>({
        url: `/api/app/v1/resources/${id}`,
        method: 'GET',
        allowAnonymous: true
      })
    } catch {
      // fall through to public catalog
    }
  }
  try {
    return await getPublicResource(id)
  } catch {
    const found = PUBLIC_SHOWCASE_RESOURCES.find((r) => String(r.resourceUnitId) === String(id))
    if (found) return found
    throw new Error('暂未找到该房源信息')
  }
}
