import { apiRequest } from '@/api/client';

export interface MediaItemView {
  id: number;
  resourceUnitId: number;
  fileId?: number | null;
  mediaType: 'IMAGE' | 'FLOOR_PLAN' | 'VIDEO' | 'VR';
  roomTag: string;
  publicUrl: string;
  thumbUrl?: string | null;
  isCover: boolean;
  sortOrder: number;
  caption?: string | null;
  channel?: string | null;
  watermarked: boolean;
}

export const resourceMediaApi = {
  listResourceMedia: (resourceUnitId: number) =>
    apiRequest<{ items: MediaItemView[] }>(`/api/admin/v1/resources/${resourceUnitId}/media`, {
      method: 'GET',
    }),
  listListingMedia: (resourceUnitId: number, channel = 'MINIAPP') =>
    apiRequest<{ items: MediaItemView[] }>(
      `/api/admin/v1/listings/${resourceUnitId}/media?channel=${encodeURIComponent(channel)}`,
      { method: 'GET' },
    ),
  addMedia: (
    resourceUnitId: number,
    payload: {
      assetId: number;
      fileId?: number | null;
      mediaType: string;
      roomTag: string;
      publicUrl: string;
      thumbUrl?: string | null;
      isCover?: boolean;
      caption?: string;
    },
  ) =>
    apiRequest<MediaItemView>(`/api/admin/v1/resources/${resourceUnitId}/media`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  setCover: (resourceUnitId: number, mediaId: number) =>
    apiRequest<{ items: MediaItemView[] }>(
      `/api/admin/v1/resources/${resourceUnitId}/media/${mediaId}/cover`,
      { method: 'POST' },
    ),
  reorder: (
    resourceUnitId: number,
    items: Array<{ mediaId: number; sortOrder: number; roomTag?: string; caption?: string | null }>,
  ) =>
    apiRequest<{ items: MediaItemView[] }>(`/api/admin/v1/resources/${resourceUnitId}/media/reorder`, {
      method: 'PUT',
      body: JSON.stringify({ items }),
    }),
  remove: (resourceUnitId: number, mediaId: number) =>
    apiRequest<{ items: MediaItemView[] }>(`/api/admin/v1/resources/${resourceUnitId}/media/${mediaId}`, {
      method: 'DELETE',
    }),
  publishToListing: (
    resourceUnitId: number,
    payload: { listingId: number; channel: string; watermarked: boolean },
  ) =>
    apiRequest<{ items: MediaItemView[] }>(
      `/api/admin/v1/resources/${resourceUnitId}/media/publish-listing`,
      { method: 'POST', body: JSON.stringify(payload) },
    ),
};
