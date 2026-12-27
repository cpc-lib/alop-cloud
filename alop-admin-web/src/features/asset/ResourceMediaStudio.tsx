import React, { useCallback, useEffect, useState } from 'react';
import { App as AntApp, Empty, Select, Space, Switch, Tag } from 'antd';
import {
  ArrowClockwise,
  ArrowsDownUp,
  CloudArrowUp,
  Image as ImageIcon,
  Plus,
  RocketLaunch,
  Star,
  Trash,
} from '@phosphor-icons/react';
import { fileCenterApi } from '@/api/integrationFile';
import { resourceMediaApi, type MediaItemView } from '@/api/media';
import { PermissionGuard } from '@/permissions/PermissionProvider';

const ROOM_TAG_OPTIONS = [
  { value: 'LIVING', label: '客厅 / 主空间' },
  { value: 'BEDROOM', label: '卧室' },
  { value: 'KITCHEN', label: '厨房' },
  { value: 'BATHROOM', label: '卫浴' },
  { value: 'EXTERIOR', label: '外立面 / 小区' },
  { value: 'LOBBY', label: '大堂 / 公区' },
  { value: 'FLOOR_PLAN', label: '户型图' },
  { value: 'SHOPFRONT', label: '门头 / 临街' },
  { value: 'PARKING', label: '车位实景' },
];

const MEDIA_TYPE_OPTIONS = [
  { value: 'IMAGE', label: '实景图 (IMAGE)' },
  { value: 'FLOOR_PLAN', label: '户型图 (FLOOR_PLAN)' },
  { value: 'VIDEO', label: '视频 (VIDEO)' },
  { value: 'VR', label: 'VR 全景 (VR)' },
];

const CHANNEL_OPTIONS = [
  { value: 'MINIAPP', label: '小程序 / H5 (MINIAPP)' },
  { value: 'WEB', label: 'PC 官网 (WEB)' },
  { value: 'BROKER', label: '经纪人渠道 (BROKER)' },
];

const ROOM_TAG_LABEL: Record<string, string> = Object.fromEntries(
  ROOM_TAG_OPTIONS.map((o) => [o.value, o.label]),
);

const DEMO_RESOURCES = [
  { value: 9001, label: '#9001 · APT-A802 云杉雅寓 Loft' },
  { value: 9002, label: '#9002 · SUITE-B1201 中环办公' },
  { value: 9003, label: '#9003 · SHOP-C103 梧桐里旺铺' },
  { value: 9004, label: '#9004 · PARK-P208 充电车位' },
];

async function computeSha256Hex(file: File): Promise<string | undefined> {
  try {
    const buf = await file.arrayBuffer();
    const digest = await crypto.subtle.digest('SHA-256', buf);
    return Array.from(new Uint8Array(digest))
      .map((b) => b.toString(16).padStart(2, '0'))
      .join('');
  } catch {
    return undefined;
  }
}

export const ResourceMediaStudio: React.FC = () => {
  const { message } = AntApp.useApp();
  const [resourceUnitId, setResourceUnitId] = useState<number>(9001);
  const [channel, setChannel] = useState<string>('MINIAPP');
  const [watermarked, setWatermarked] = useState<boolean>(false);
  const [items, setItems] = useState<MediaItemView[]>([]);
  const [publishedCount, setPublishedCount] = useState<number>(0);
  const [busy, setBusy] = useState<boolean>(false);
  const [dragIndex, setDragIndex] = useState<number | null>(null);

  // Add form state
  const [mediaType, setMediaType] = useState<string>('IMAGE');
  const [roomTag, setRoomTag] = useState<string>('LIVING');
  const [publicUrl, setPublicUrl] = useState<string>('');
  const [caption, setCaption] = useState<string>('');

  const loadMedia = useCallback(
    async (rid = resourceUnitId, ch = channel, silent = false) => {
      setBusy(true);
      try {
        const [resMedia, listMedia] = await Promise.all([
          resourceMediaApi.listResourceMedia(rid),
          resourceMediaApi.listListingMedia(rid, ch).catch(() => ({ items: [] })),
        ]);
        const arr = Array.isArray(resMedia?.items) ? resMedia.items : [];
        setItems(arr);
        setPublishedCount(Array.isArray(listMedia?.items) ? listMedia.items.length : 0);
        if (!silent) message.success(`已加载 #${rid} 的 ${arr.length} 张媒体素材`);
      } catch (err) {
        if (!silent) message.error(err instanceof Error ? err.message : '加载房源图库失败');
      } finally {
        setBusy(false);
      }
    },
    [channel, message, resourceUnitId],
  );

  useEffect(() => {
    void loadMedia(resourceUnitId, channel, true);
  }, [channel, loadMedia, resourceUnitId]);

  const handleUploadFile = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setBusy(true);
    try {
      const sha256 = await computeSha256Hex(file);
      const initiated = await fileCenterApi.initiate({
        bucket: 'alop-listings-public',
        originalName: file.name,
        contentType: file.type || 'image/jpeg',
        sizeBytes: file.size,
        sha256,
      });
      const presigned = await fileCenterApi.presignUpload(initiated.id, file.type || 'image/jpeg');
      if (presigned?.configured && presigned.url) {
        const putResp = await fetch(presigned.url, {
          method: 'PUT',
          headers: { 'Content-Type': file.type || 'image/jpeg' },
          body: file,
        });
        if (!putResp.ok) {
          throw new Error(`直传 RustFS 失败 (HTTP ${putResp.status})`);
        }
      }
      await fileCenterApi.complete(initiated.id, initiated.version ?? 0, 'CLEAN');
      const finalUrl = presigned?.url
        ? presigned.url.split('?')[0]
        : `http://localhost:49000/alop-listings-public/${initiated.objectKey}`;
      await resourceMediaApi.addMedia(resourceUnitId, {
        assetId: 101,
        fileId: initiated.id,
        mediaType,
        roomTag,
        publicUrl: finalUrl,
        thumbUrl: finalUrl,
        caption: caption.trim() || file.name,
      });
      setCaption('');
      message.success('已上传至 RustFS 并登记到房源媒体库');
      void loadMedia(resourceUnitId, channel, true);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '上传失败（也可粘贴已发布图片 URL 直接添加）');
    } finally {
      setBusy(false);
      e.target.value = '';
    }
  };

  const handleAddByUrl = async () => {
    if (!publicUrl.trim()) {
      message.warning('请输入图片公开 URL');
      return;
    }
    setBusy(true);
    try {
      await resourceMediaApi.addMedia(resourceUnitId, {
        assetId: 101,
        mediaType,
        roomTag,
        publicUrl: publicUrl.trim(),
        thumbUrl: publicUrl.trim(),
        caption: caption.trim() || undefined,
      });
      setPublicUrl('');
      setCaption('');
      message.success('已添加媒体素材并同步封面快照');
      void loadMedia(resourceUnitId, channel, true);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '添加失败');
    } finally {
      setBusy(false);
    }
  };

  const handleDrop = async (targetIndex: number) => {
    if (dragIndex === null || dragIndex === targetIndex) {
      setDragIndex(null);
      return;
    }
    const next = [...items];
    const [moved] = next.splice(dragIndex, 1);
    next.splice(targetIndex, 0, moved);
    setItems(next);
    setDragIndex(null);
    setBusy(true);
    try {
      const resp = await resourceMediaApi.reorder(
        resourceUnitId,
        next.map((it, idx) => ({
          mediaId: it.id,
          sortOrder: idx + 1,
          roomTag: it.roomTag,
          caption: it.caption,
        })),
      );
      setItems(Array.isArray(resp?.items) ? resp.items : next);
      message.success('已保存拖拽排序并同步挂网快照');
    } catch (err) {
      message.error(err instanceof Error ? err.message : '保存排序失败');
      void loadMedia(resourceUnitId, channel, true);
    } finally {
      setBusy(false);
    }
  };

  const handlePublishChannel = async () => {
    setBusy(true);
    try {
      const resp = await resourceMediaApi.publishToListing(resourceUnitId, {
        listingId: resourceUnitId,
        channel,
        watermarked,
      });
      setPublishedCount(Array.isArray(resp?.items) ? resp.items.length : 0);
      message.success(`已发布 ${channel} 渠道挂网图集（${watermarked ? '含水印' : '原图'}）`);
    } catch (err) {
      message.error(err instanceof Error ? err.message : '发布挂网图集失败');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="alop-panel" style={{ marginTop: 16 }}>
      <div className="alop-toolbar">
        <div>
          <h2 className="alop-page-h2" style={{ display: 'inline-flex', alignItems: 'center', gap: 8 }}>
            <ImageIcon size={18} weight="duotone" />
            房源图库与多渠道挂网工作台（RustFS）
          </h2>
          <p className="alop-panel-subtitle">
            支持 <strong>resource_media</strong> 私有图库维护、拖拽排序、设为封面，以及一键发布至{' '}
            <strong>listing_media</strong> 多渠道快照（同步更新封面 URL 与 ES）。
          </p>
        </div>
        <Space size={8} wrap>
          <Select
            value={resourceUnitId}
            style={{ width: 250 }}
            onChange={(v) => setResourceUnitId(v)}
            options={DEMO_RESOURCES}
          />
          <Select
            value={channel}
            style={{ width: 200 }}
            onChange={(v) => setChannel(v)}
            options={CHANNEL_OPTIONS}
          />
          <button type="button" disabled={busy} onClick={() => void loadMedia(resourceUnitId, channel, false)}>
            <ArrowClockwise size={14} aria-hidden="true" />
            <span>刷新</span>
          </button>
        </Space>
      </div>

      {/* Add / Upload bar */}
      <PermissionGuard code="asset:edit">
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: '150px 150px 1fr 180px auto auto',
            gap: 8,
            marginBottom: 14,
            alignItems: 'center',
          }}
        >
          <Select value={mediaType} onChange={setMediaType} options={MEDIA_TYPE_OPTIONS} />
          <Select value={roomTag} onChange={setRoomTag} options={ROOM_TAG_OPTIONS} />
          <input
            className="alop-input"
            value={publicUrl}
            onChange={(e) => setPublicUrl(e.target.value)}
            placeholder="粘贴 RustFS / CDN 图片 URL"
          />
          <input
            className="alop-input"
            value={caption}
            onChange={(e) => setCaption(e.target.value)}
            placeholder="图片说明（可选）"
          />
          <button type="button" className="alop-action-primary" disabled={busy} onClick={() => void handleAddByUrl()}>
            <Plus size={14} weight="bold" aria-hidden="true" />
            <span>添加 URL</span>
          </button>
          <label
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              gap: 6,
              padding: '6px 12px',
              borderRadius: 6,
              border: '1px solid var(--alop-border)',
              cursor: busy ? 'not-allowed' : 'pointer',
              fontSize: 13,
              whiteSpace: 'nowrap',
            }}
          >
            <CloudArrowUp size={15} aria-hidden="true" />
            <span>直传 RustFS</span>
            <input
              type="file"
              accept="image/*"
              disabled={busy}
              style={{ display: 'none' }}
              onChange={(e) => void handleUploadFile(e)}
            />
          </label>
        </div>
      </PermissionGuard>

      {/* Channel publish bar */}
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          padding: '8px 12px',
          marginBottom: 14,
          borderRadius: 8,
          background: 'rgba(15, 118, 110, 0.06)',
          border: '1px solid rgba(15, 118, 110, 0.16)',
        }}
      >
        <Space size={10}>
          <Tag color="cyan">当前渠道：{channel}</Tag>
          <span style={{ fontSize: 12, color: 'var(--alop-ink-muted)' }}>
            已发布快照：<strong>{publishedCount}</strong> 张 · 拖动卡片可直接调整顺序
          </span>
        </Space>
        <PermissionGuard code="asset:edit">
          <Space size={10}>
            <span style={{ fontSize: 12 }}>渠道水印</span>
            <Switch size="small" checked={watermarked} onChange={setWatermarked} />
            <button
              type="button"
              className="alop-action-primary"
              disabled={busy || items.length === 0}
              onClick={() => void handlePublishChannel()}
            >
              <RocketLaunch size={14} aria-hidden="true" />
              <span>发布至 {channel} 图集</span>
            </button>
          </Space>
        </PermissionGuard>
      </div>

      {/* Draggable media grid */}
      {items.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="该房源暂无图片素材，请上传或添加 URL" />
      ) : (
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(auto-fill, minmax(220px, 1fr))',
            gap: 12,
          }}
        >
          {items.map((item, idx) => (
            <div
              key={item.id}
              draggable
              onDragStart={() => setDragIndex(idx)}
              onDragOver={(e) => e.preventDefault()}
              onDrop={() => void handleDrop(idx)}
              style={{
                border: item.isCover ? '2px solid #0f766e' : '1px solid var(--alop-border)',
                borderRadius: 10,
                overflow: 'hidden',
                background: 'var(--alop-surface)',
                cursor: 'grab',
                opacity: dragIndex === idx ? 0.55 : 1,
                transition: 'opacity 0.15s ease',
              }}
            >
              <div style={{ position: 'relative', height: 132, background: '#f1f5f9' }}>
                <img
                  src={item.thumbUrl || item.publicUrl}
                  alt={item.caption || item.roomTag}
                  style={{ width: '100%', height: '100%', objectFit: 'cover', display: 'block' }}
                />
                <div style={{ position: 'absolute', top: 8, left: 8, display: 'flex', gap: 4 }}>
                  {item.isCover ? <Tag color="teal">封面</Tag> : null}
                  <Tag>{ROOM_TAG_LABEL[item.roomTag] ?? item.roomTag}</Tag>
                </div>
                <span
                  style={{
                    position: 'absolute',
                    top: 8,
                    right: 8,
                    background: 'rgba(15,23,42,0.65)',
                    color: '#fff',
                    fontSize: 11,
                    padding: '2px 6px',
                    borderRadius: 4,
                    display: 'inline-flex',
                    alignItems: 'center',
                    gap: 3,
                  }}
                >
                  <ArrowsDownUp size={11} />#{idx + 1}
                </span>
              </div>
              <div style={{ padding: '8px 10px' }}>
                <div
                  style={{
                    fontSize: 13,
                    fontWeight: 600,
                    overflow: 'hidden',
                    textOverflow: 'ellipsis',
                    whiteSpace: 'nowrap',
                    marginBottom: 6,
                  }}
                >
                  {item.caption || `${item.mediaType} · ${item.roomTag}`}
                </div>
                <PermissionGuard code="asset:edit">
                  <Space size={6}>
                    {!item.isCover ? (
                      <button
                        type="button"
                        disabled={busy}
                        onClick={async () => {
                          const resp = await resourceMediaApi.setCover(resourceUnitId, item.id);
                          setItems(Array.isArray(resp?.items) ? resp.items : []);
                          message.success('已设为封面并同步快照');
                        }}
                      >
                        <Star size={12} aria-hidden="true" />
                        <span>设为封面</span>
                      </button>
                    ) : null}
                    <button
                      type="button"
                      disabled={busy}
                      onClick={async () => {
                        const resp = await resourceMediaApi.remove(resourceUnitId, item.id);
                        setItems(Array.isArray(resp?.items) ? resp.items : []);
                        message.success('已移除图片');
                      }}
                    >
                      <Trash size={12} aria-hidden="true" />
                      <span>移除</span>
                    </button>
                  </Space>
                </PermissionGuard>
              </div>
            </div>
          ))}
        </div>
      )}
    </div>
  );
};
