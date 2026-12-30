<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { fetchPoiAround, type PoiItem } from '@/api/geo'
import { getResource } from '@/api/resource'
import { request } from '@/utils/request'
import { requireLogin } from '@/utils/authGuard'
import { formatDistance, getSavedUserLocation, haversineMeters } from '@/utils/userLocation'

const STATUS_LABEL: Record<string, string> = {
  AVAILABLE: '随时入住',
  OCCUPIED: '租期中',
  RENOVATING: '焕新装修',
  MAINTENANCE: '维护中',
  FROZEN: '暂不可租',
  NOT_FOR_SALE: '仅租赁',
  FOR_SALE: '租售皆宜'
}

const TYPE_LABEL: Record<string, string> = {
  OFFICE_UNIT: '办公空间',
  RETAIL_SHOP: '临街商铺',
  APARTMENT_UNIT: '品质公寓',
  PARKING_SPACE: '充电车位',
  MEETING_ROOM: '会议空间',
  WAREHOUSE: '仓储空间'
}

const ORIENTATION_LABEL: Record<string, string> = {
  SOUTH: '朝南',
  NORTH_SOUTH: '南北通透',
  SOUTHEAST: '东南',
  SOUTHWEST: '西南',
  EAST: '朝东',
  WEST: '朝西',
  NORTH: '朝北'
}

const resourceId = ref<string>('')
const detail = ref<any>(null)
const errorMessage = ref('')

const POI_TABS: Array<{ code: 'subway' | 'mall' | 'hospital' | 'school'; label: string }> = [
  { code: 'subway', label: '地铁' },
  { code: 'mall', label: '商超' },
  { code: 'hospital', label: '医院' },
  { code: 'school', label: '学校' }
]
const poiCategory = ref<'subway' | 'mall' | 'hospital' | 'school'>('subway')
const poiItems = ref<PoiItem[]>([])
const poiLoading = ref(false)
const poiCached = ref(false)

async function loadPoi(cat = poiCategory.value) {
  const lat = Number(detail.value?.latitude)
  const lng = Number(detail.value?.longitude)
  if (!Number.isFinite(lat) || !Number.isFinite(lng)) return
  poiCategory.value = cat
  poiLoading.value = true
  try {
    const res = await fetchPoiAround(lat, lng, cat, 2000)
    poiItems.value = Array.isArray(res?.items) ? res.items.slice(0, 6) : []
    poiCached.value = res?.status === 'CACHE_HIT'
  } catch {
    poiItems.value = []
    poiCached.value = false
  } finally {
    poiLoading.value = false
  }
}

function openPoiNav(poi: PoiItem) {
  const lat = Number(poi.latitude)
  const lng = Number(poi.longitude)
  if (!Number.isFinite(lat) || !Number.isFinite(lng)) return
  // #ifdef H5
  const name = encodeURIComponent(poi.name || '周边配套')
  window.open(`https://uri.amap.com/marker?position=${lng},${lat}&name=${name}&coordinate=gaode&callnative=1`, '_blank', 'noopener,noreferrer')
  // #endif
  // #ifndef H5
  uni.openLocation({ latitude: lat, longitude: lng, name: poi.name || '周边配套', address: poi.address || '' })
  // #endif
}

const formattedRent = computed(() => {
  const r = detail.value?.monthlyRent
  if (r === null || r === undefined || r === '') return ''
  const num = Number(r)
  return Number.isFinite(num) ? `¥${num.toLocaleString('zh-CN')} / 月` : ''
})

const orientationLabel = computed(() => {
  const o = detail.value?.orientation
  return o ? ORIENTATION_LABEL[o] || o : '待补充'
})

const userLocation = ref(getSavedUserLocation())

const distanceDisplay = computed(() => {
  if (
    userLocation.value &&
    detail.value?.latitude != null &&
    detail.value?.longitude != null
  ) {
    const meters = haversineMeters(
      userLocation.value.latitude,
      userLocation.value.longitude,
      Number(detail.value.latitude),
      Number(detail.value.longitude)
    )
    return formatDistance(meters)
  }
  const m = detail.value?.distanceMeters
  if (m === null || m === undefined || m === '') return '待补充'
  const num = Number(m)
  if (!Number.isFinite(num)) return '待补充'
  return formatDistance(num)
})

const distanceLabelTitle = computed(() =>
  userLocation.value && detail.value?.latitude != null && detail.value?.longitude != null
    ? `距${userLocation.value.label}`
    : '交通距离'
)

interface GalleryItem {
  id?: number
  mediaType?: string
  roomTag?: string
  publicUrl: string
  thumbUrl?: string
  isCover?: boolean
  caption?: string
}

const galleryItems = ref<GalleryItem[]>([])
const galleryFilter = ref<'ALL' | 'IMAGE' | 'FLOOR_PLAN'>('ALL')
const currentSlide = ref(0)

const filteredGallery = computed<GalleryItem[]>(() => {
  const fallback = String(detail.value?.coverUrl || detail.value?.coverImage || heroImage.value || '')
  const src: GalleryItem[] =
    galleryItems.value.length > 0
      ? galleryItems.value
      : [{ publicUrl: fallback, mediaType: 'IMAGE', roomTag: 'LIVING', caption: '' }]
  if (galleryFilter.value === 'ALL') return src
  const matched = src.filter((g) => (g.mediaType || 'IMAGE') === galleryFilter.value)
  return matched.length > 0 ? matched : src
})

async function loadMediaGallery(id: string) {
  try {
    const res = await request<{ items: GalleryItem[] }>({
      url: `/api/app/v1/public/resources/media?id=${encodeURIComponent(id)}&channel=MINIAPP`,
      method: 'GET',
      allowAnonymous: true
    })
    galleryItems.value = Array.isArray(res?.items) ? res.items.filter((x) => x.publicUrl) : []
  } catch {
    galleryItems.value = []
  }
}

const heroImage = computed(() => {
  if (detail.value?.coverUrl) return detail.value.coverUrl
  if (detail.value?.coverImage) return detail.value.coverImage
  switch (detail.value?.resourceType) {
    case 'APARTMENT_UNIT':
      return '/static/images/listing-apartment.jpg'
    case 'OFFICE_UNIT':
      return '/static/images/listing-office.jpg'
    case 'RETAIL_SHOP':
      return '/static/images/listing-shop.jpg'
    case 'PARKING_SPACE':
      return '/static/images/listing-parking.jpg'
    default:
      return '/static/images/listing-apartment.jpg'
  }
})

async function loadDetail(id: string) {
  if (!id) return
  errorMessage.value = ''
  try {
    detail.value = await getResource(id)
    void loadMediaGallery(id)
    if (detail.value?.latitude != null && detail.value?.longitude != null) {
      void loadPoi('subway')
    }
  } catch (err: any) {
    errorMessage.value = err?.message || '获取房源详情失败'
  }
}

function goBack() {
  const pages = getCurrentPages()
  if (pages.length > 1) {
    uni.navigateBack()
  } else {
    uni.switchTab({ url: '/pages/home/index' })
  }
}

function goViewing() {
  const url = `/pages/viewing/create?resourceUnitId=${resourceId.value}`
  if (!requireLogin(url)) return
  uni.navigateTo({ url })
}

function goReserve() {
  const url = `/pages/reservation/create?resourceUnitId=${resourceId.value}`
  if (!requireLogin(url)) return
  uni.navigateTo({ url })
}

function openAmapNavigation() {
  const lat = Number(detail.value?.latitude)
  const lng = Number(detail.value?.longitude)
  if (!Number.isFinite(lat) || !Number.isFinite(lng)) {
    uni.showToast({ title: '该房源暂无精确坐标', icon: 'none' })
    return
  }
  const name = encodeURIComponent(detail.value?.resourceName || detail.value?.nearbyLandmark || '房源位置')
  // #ifdef H5
  const url = `https://uri.amap.com/marker?position=${lng},${lat}&name=${name}&coordinate=gaode&callnative=1`
  window.open(url, '_blank', 'noopener,noreferrer')
  // #endif
  // #ifndef H5
  uni.openLocation({
    latitude: lat,
    longitude: lng,
    name: detail.value?.resourceName || '房源位置',
    address: detail.value?.nearbyLandmark || detail.value?.districtName || ''
  })
  // #endif
}

onLoad((query) => {
  if (query?.id) {
    resourceId.value = String(query.id)
    loadDetail(resourceId.value)
  }
})
</script>

<template>
  <view class="detail-page">
    <!-- Full-Bleed Multi-Photo Gallery Carousel -->
    <view class="hero-stage">
      <swiper
        class="hero-photo"
        :indicator-dots="false"
        :autoplay="false"
        :circular="filteredGallery.length > 1"
        @change="(e: any) => (currentSlide = e.detail.current)"
      >
        <swiper-item v-for="(pic, idx) in filteredGallery" :key="pic.id || idx">
          <image class="hero-photo" :src="pic.publicUrl" mode="aspectFill" />
        </swiper-item>
      </swiper>
      <view class="hero-scrim" />
      <view class="back-btn m-glass-back" @click="goBack">
        <image class="back-icon" src="/static/icons/back-white.png" mode="aspectFit" />
      </view>
      <view
        v-if="galleryItems.length > 1"
        style="position: absolute; bottom: 88rpx; right: 24rpx; z-index: 4; display: flex; align-items: center; gap: 10rpx;"
      >
        <view
          style="padding: 6rpx 16rpx; border-radius: 999rpx; background: rgba(15,23,42,0.58); color: #fff; font-size: 22rpx;"
          @click="galleryFilter = galleryFilter === 'ALL' ? 'IMAGE' : galleryFilter === 'IMAGE' ? 'FLOOR_PLAN' : 'ALL'; currentSlide = 0"
        >
          {{ galleryFilter === 'ALL' ? '全部' : galleryFilter === 'IMAGE' ? '实景' : '户型' }}
        </view>
        <view style="padding: 6rpx 16rpx; border-radius: 999rpx; background: rgba(15,23,42,0.58); color: #fff; font-size: 22rpx;">
          {{ currentSlide + 1 }} / {{ filteredGallery.length }}
        </view>
      </view>
    </view>

    <!-- Overlapping Rounded White Detail Sheet -->
    <view class="sheet">
      <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>

      <template v-if="detail">
        <view class="badge-line">
          <text class="m-badge">{{ TYPE_LABEL[detail.resourceType] || detail.resourceType }}</text>
          <text v-if="detail.prelisted" class="avail-text" style="color: #b45309; background: #fef3c7; padding: 4rpx 14rpx; border-radius: 999rpx; font-weight: 700;">
            即将可租 · {{ detail.availableFromDate || '待定' }}起
          </text>
          <text v-else class="avail-text">{{ STATUS_LABEL[detail.physicalStatus] || '随时入住' }}</text>
        </view>
        <view v-if="detail.prelisted" style="margin-top: 10rpx; padding: 12rpx 18rpx; border-radius: 14rpx; background: #fffbeb; border: 1px solid #fde68a; font-size: 23rpx; color: #92400e;">
          提前90天预挂网房源（单号 {{ detail.prelistingNo }}）· {{ detail.availableFromDate }} 起租{{ detail.incumbentCanBid ? ' · 原租户保留竞租资格' : '' }}
        </view>

        <view class="detail-title">{{ detail.resourceName }}</view>
        <view v-if="detail.cityName || detail.districtName || detail.nearbyLandmark" class="district-sub">
          {{ [detail.cityName, detail.districtName].filter(Boolean).join(' · ') }}
          {{ (detail.cityName || detail.districtName) && detail.nearbyLandmark ? ' · ' : '' }}
          {{ detail.nearbyLandmark ? `距${detail.nearbyLandmark} ${distanceDisplay}` : '' }}
        </view>

        <view v-if="formattedRent" class="price-block">
          <text class="price-big">{{ formattedRent }}</text>
          <text class="price-note">平台直签 · 透明计费</text>
        </view>

        <view v-if="detail.highlights && detail.highlights.length" class="tag-row">
          <text v-for="tag in detail.highlights" :key="tag" class="hl-tag">{{ tag }}</text>
        </view>

        <!-- Key Spec Grid: Area / Orientation / Distance -->
        <view class="spec-grid">
          <view class="spec-tile">
            <text class="spec-val">{{ detail.area ?? '-' }} ㎡</text>
            <text class="spec-key">使用面积</text>
          </view>
          <view class="spec-tile">
            <text class="spec-val">{{ orientationLabel }}</text>
            <text class="spec-key">房源朝向</text>
          </view>
          <view class="spec-tile">
            <text class="spec-val">{{ distanceDisplay }}</text>
            <text class="spec-key">{{ distanceLabelTitle }}</text>
          </view>
        </view>

        <!-- Platform Trust Guarantees -->
        <view class="trust-card">
          <view class="trust-head">
            <image class="trust-icon" src="/static/icons/shield.png" mode="aspectFit" />
            <text class="trust-title">ALOP 安心租住保障</text>
          </view>
          <view class="trust-list">
            <text class="trust-item">实勘真房源直签，无隐性中介费</text>
            <text class="trust-item">电子合同在线签署存证，押金全程监管</text>
            <text class="trust-item">租金、水电与物业账单明细分项可查，支持电子发票</text>
          </view>
        </view>

        <!-- Clean Specification List -->
        <view class="info-section">
          <view class="info-heading">空间档案</view>
          <view class="m-kv-list">
            <view class="m-kv-row">
              <text class="m-kv-label">房源编号</text>
              <text class="m-kv-val">{{ detail.resourceCode }}</text>
            </view>
            <view class="m-kv-row">
              <text class="m-kv-label">空间类型</text>
              <text class="m-kv-val">{{ TYPE_LABEL[detail.resourceType] || detail.resourceType }}</text>
            </view>
            <view class="m-kv-row">
              <text class="m-kv-label">房源朝向</text>
              <text class="m-kv-val">{{ orientationLabel }}</text>
            </view>
            <view class="m-kv-row">
              <text class="m-kv-label">临近地铁 / 地标</text>
              <view style="display: flex; align-items: center; gap: 12rpx">
                <text class="m-kv-val">{{ detail.nearbyLandmark ? `${detail.nearbyLandmark} (${distanceDisplay})` : distanceDisplay }}</text>
                <text
                  v-if="detail.latitude != null && detail.longitude != null"
                  style="color: var(--m-accent, #0f766e); font-size: 24rpx; font-weight: 600"
                  @click="openAmapNavigation"
                >
                  高德导航 ›
                </text>
              </view>
            </view>
            <view class="m-kv-row">
              <text class="m-kv-label">核定容量</text>
              <text class="m-kv-val">{{ detail.capacity ?? '-' }} 人</text>
            </view>
            <view class="m-kv-row">
              <text class="m-kv-label">当前状态</text>
              <text class="m-kv-val">{{ STATUS_LABEL[detail.physicalStatus] || detail.physicalStatus }}</text>
            </view>
            <view class="m-kv-row">
              <text class="m-kv-label">租售属性</text>
              <text class="m-kv-val">{{ STATUS_LABEL[detail.saleStatus] || '仅租赁' }}</text>
            </view>
          </view>
        </view>

        <!-- Nearby POI Amenities (AMap /v3/place/around, 30-day cached in alop-infra) -->
        <view v-if="detail.latitude != null && detail.longitude != null" class="info-section" style="margin-top: 24rpx">
          <view style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 16rpx">
            <view class="info-heading" style="margin-bottom: 0">周边配套（2km）</view>
            <text v-if="poiCached" style="font-size: 20rpx; color: #0f766e; background: #f0fdfa; padding: 4rpx 12rpx; border-radius: 999rpx">
              30天缓存
            </text>
          </view>
          <view style="display: flex; gap: 12rpx; margin-bottom: 16rpx">
            <text
              v-for="tab in POI_TABS"
              :key="tab.code"
              :style="{
                padding: '8rpx 20rpx',
                borderRadius: '999rpx',
                fontSize: '24rpx',
                fontWeight: poiCategory === tab.code ? '600' : '400',
                background: poiCategory === tab.code ? '#0f766e' : '#f3f4f6',
                color: poiCategory === tab.code ? '#ffffff' : '#374151'
              }"
              @click="loadPoi(tab.code)"
            >
              {{ tab.label }}
            </text>
          </view>
          <view v-if="poiLoading" style="font-size: 24rpx; color: #6b7280; padding: 16rpx 0">正在查询周边配套...</view>
          <view v-else-if="poiItems.length === 0" style="font-size: 24rpx; color: #6b7280; padding: 16rpx 0">
            登录后可查看高德实时周边配套（地铁/商超/医院/学校）
          </view>
          <view v-else class="m-kv-list">
            <view
              v-for="(poi, idx) in poiItems"
              :key="`${poi.name}-${idx}`"
              class="m-kv-row"
              @click="openPoiNav(poi)"
            >
              <view style="display: flex; flex-direction: column; gap: 4rpx; flex: 1">
                <text class="m-kv-val" style="font-weight: 600">{{ poi.name }}</text>
                <text v-if="poi.address" style="font-size: 22rpx; color: #6b7280">{{ poi.address }}</text>
              </view>
              <text style="font-size: 24rpx; color: #0f766e; font-weight: 600; white-space: nowrap">
                {{ formatDistance(poi.distanceMeters) }} ›
              </text>
            </view>
          </view>
        </view>
      </template>

      <view v-else-if="!errorMessage" class="m-empty">正在加载房源详情...</view>
    </view>

    <!-- Floating Frosted Glass Sticky Bottom CTA Bar -->
    <view v-if="detail" class="sticky-cta">
      <button class="cta-secondary" @click="goViewing">预约看房</button>
      <button class="cta-primary" @click="goReserve">立即预订</button>
    </view>
  </view>
</template>

<style scoped>
.detail-page {
  min-height: 100vh;
  background: var(--m-surface, #ffffff);
  padding-bottom: calc(168rpx + env(safe-area-inset-bottom));
}
.hero-stage {
  position: relative;
  width: 100%;
  height: 540rpx;
  background: #10201d;
}
.hero-photo {
  width: 100%;
  height: 100%;
  display: block;
}
.hero-scrim {
  position: absolute;
  inset: 0;
  background: linear-gradient(180deg, rgba(17, 24, 22, 0.34) 0%, rgba(17, 24, 22, 0) 45%, rgba(17, 24, 22, 0.16) 100%);
  pointer-events: none;
}
.back-btn {
  position: fixed;
  top: calc(32rpx + env(safe-area-inset-top));
  left: 28rpx;
  z-index: 40;
}
/* #ifdef H5 */
@media (min-width: 640px) {
  .back-btn {
    left: calc(50% - 220px + 14px);
  }
}
/* #endif */
.back-icon {
  width: 34rpx;
  height: 34rpx;
}
.sheet {
  position: relative;
  z-index: 4;
  margin-top: -44rpx;
  border-radius: 40rpx 40rpx 0 0;
  background: var(--m-surface, #ffffff);
  padding: 36rpx 32rpx 24rpx;
}
.badge-line {
  display: flex;
  align-items: center;
  gap: 14rpx;
  margin-bottom: 14rpx;
}
.avail-text {
  font-size: 23rpx;
  font-weight: 600;
  color: var(--m-gold, #b8864b);
}
.detail-title {
  font-size: 40rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  letter-spacing: -0.8rpx;
  line-height: 1.3;
}
.district-sub {
  margin-top: 8rpx;
  font-size: 25rpx;
  color: var(--m-ink-muted, #7c8b86);
}
.price-block {
  margin-top: 22rpx;
  display: flex;
  align-items: baseline;
  justify-content: space-between;
}
.price-big {
  font-size: 46rpx;
  font-weight: 700;
  color: var(--m-accent, #0e6f64);
  letter-spacing: -1rpx;
  font-variant-numeric: tabular-nums;
}
.price-note {
  font-size: 22rpx;
  color: var(--m-ink-muted, #7c8b86);
}
.tag-row {
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
  margin-top: 22rpx;
}
.hl-tag {
  font-size: 22rpx;
  font-weight: 500;
  padding: 8rpx 18rpx;
  border-radius: 999rpx;
  background: var(--m-surface-subtle, #f2f4f3);
  color: var(--m-ink-secondary, #4c5b56);
}
.spec-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 14rpx;
  margin-top: 30rpx;
}
.spec-tile {
  background: var(--m-surface-subtle, #f2f4f3);
  border-radius: 22rpx;
  padding: 22rpx 14rpx;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6rpx;
}
.spec-val {
  font-size: 28rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  font-variant-numeric: tabular-nums;
}
.spec-key {
  font-size: 21rpx;
  color: var(--m-ink-muted, #7c8b86);
}
.trust-card {
  margin-top: 28rpx;
  padding: 24rpx 26rpx;
  border-radius: 26rpx;
  background: var(--m-accent-soft, #e9f4f2);
}
.trust-head {
  display: flex;
  align-items: center;
  gap: 10rpx;
  margin-bottom: 12rpx;
}
.trust-icon {
  width: 32rpx;
  height: 32rpx;
}
.trust-title {
  font-size: 26rpx;
  font-weight: 700;
  color: var(--m-accent, #0e6f64);
}
.trust-list {
  display: flex;
  flex-direction: column;
  gap: 8rpx;
}
.trust-item {
  font-size: 23rpx;
  color: var(--m-ink-secondary, #4c5b56);
  line-height: 1.5;
}
.info-section {
  margin-top: 34rpx;
}
.info-heading {
  font-size: 30rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  margin-bottom: 18rpx;
}
.sticky-cta {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 30;
  padding: 18rpx 30rpx calc(20rpx + env(safe-area-inset-bottom));
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(20px);
  border-top: 1px solid var(--m-border, #ecefed);
  display: flex;
  gap: 16rpx;
}
/* #ifdef H5 */
@media (min-width: 640px) {
  .sticky-cta {
    max-width: 440px;
    left: 50%;
    transform: translateX(-50%);
    box-sizing: border-box;
  }
}
/* #endif */
.cta-secondary {
  flex: 1;
  height: 92rpx;
  line-height: 92rpx;
  border-radius: 999rpx;
  background: var(--m-surface-subtle, #f2f4f3);
  color: var(--m-ink, #111816);
  font-size: 29rpx;
  font-weight: 700;
  margin: 0;
}
.cta-primary {
  flex: 1.35;
  height: 92rpx;
  line-height: 92rpx;
  border-radius: 999rpx;
  background: var(--m-accent, #0e6f64);
  color: #ffffff;
  font-size: 29rpx;
  font-weight: 700;
  margin: 0;
  box-shadow: 0 10rpx 24rpx rgba(14, 111, 100, 0.24);
}
.cta-secondary::after,
.cta-primary::after {
  border: none;
}
</style>
