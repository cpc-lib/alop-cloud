import { apiRequest } from '@/api/client';

export interface GeoResult {
  status: 'OK' | 'CACHE_HIT' | 'NOT_CONFIGURED' | 'QUOTA_EXCEEDED' | 'PROVIDER_ERROR';
  provider: string;
  mode: 'PLATFORM_MANAGED' | 'TENANT_DIRECT';
  formattedAddress?: string | null;
  province?: string | null;
  city?: string | null;
  cityCode?: string | null;
  district?: string | null;
  township?: string | null;
  adcode?: string | null;
  street?: string | null;
  streetNumber?: string | null;
  longitude?: number | null;
  latitude?: number | null;
  level?: string | null;
  message?: string | null;
}

export interface GeoUsageView {
  tenantId: number;
  period: string;
  mode: 'PLATFORM_MANAGED' | 'TENANT_DIRECT';
  configured: boolean;
  usedCount: number;
  monthlyQuota: number;
  cacheSize: number;
}

export interface GeoConfigView {
  tenantId: number;
  mode: 'PLATFORM_MANAGED' | 'TENANT_DIRECT';
  provider: string;
  credentialRef?: string | null;
  monthlyQuota: number;
  status: string;
  version: number;
  tenantDirectActive: boolean;
  platformFallbackConfigured: boolean;
}

export interface UpsertGeoConfigCmd {
  mode: 'PLATFORM_MANAGED' | 'TENANT_DIRECT';
  credentialRef?: string | null;
  monthlyQuota?: number;
  status?: string;
  expectedVersion?: number;
}

export const geoApi = {
  geocode: (address: string, city?: string) =>
    apiRequest<GeoResult>('/api/admin/v1/geo/geocode', {
      method: 'POST',
      body: JSON.stringify({ address, city }),
    }),
  reverseGeocode: (lat: number, lng: number, radius = 1000) =>
    apiRequest<GeoResult>(`/api/admin/v1/geo/regeo?lat=${lat}&lng=${lng}&radius=${radius}`, {
      method: 'GET',
    }),
  getUsage: () => apiRequest<GeoUsageView>('/api/admin/v1/geo/usage', { method: 'GET' }),
  getConfig: () => apiRequest<GeoConfigView>('/api/admin/v1/geo/config', { method: 'GET' }),
  updateConfig: (payload: UpsertGeoConfigCmd) =>
    apiRequest<GeoConfigView>('/api/admin/v1/geo/config', {
      method: 'PUT',
      body: JSON.stringify(payload),
    }),
};
