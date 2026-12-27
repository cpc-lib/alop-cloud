<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import { listResources } from '@/api/resource'
import {
  CITY_OPTIONS,
  formatDistance,
  getSavedCity,
  getSavedUserLocation,
  requestCurrentLocation,
  saveCity,
  type CitySelection
} from '@/utils/userLocation'

interface ListingItem {
  resourceUnitId: number | string
  resourceCode?: string
  resourceName: string
  resourceType?: string
  cityCode?: string
  cityName?: string
  districtName?: string
  nearbyLandmark?: string
  monthlyRent?: number | string | null
  area?: number | string | null
  distanceMeters?: number | null
  latitude?: number | string | null
  longitude?: number | string | null
  coverUrl?: string
  coverImage?: string
}

const RADIUS_OPTIONS = [
  { label: '1km', meters: 1000, scale: 14 },
  { label: '3km', meters: 3000, scale: 13 },
  { label: '5km', meters: 5000, scale: 12 },
  { label: '10km', meters: 10000, scale: 11 }
]

const centerLat = ref(31.224)
const centerLng = ref(121.445)
const activeCity = ref<CitySelection>(CITY_OPTIONS[0])
const radiusMeters = ref(5000)
const mapScale = ref(12)
const loading = ref(false)
const items = ref<ListingItem[]>([])
const selectedId = ref<string | null>(null)
const errorMessage = ref('')

// H5 drag state for smooth drag-to-refresh pan on the interactive geo canvas.
const dragStart = ref<{ x: number; y: number; lat: number; lng: number } | null>(null)
let debounceTimer: ReturnType<typeof setTimeout> | null = null

const selectedItem = computed(() => {
  if (!items.value.length) return null
  return items.value.find((i) => String(i.resourceUnitId) === selectedId.value) ?? items.value[0]
})

const validItems = computed(() =>
  items.value.filter((i) => {
    const lat = Number(i.latitude)
    const lng = Number(i.longitude)
    return Number.isFinite(lat) && Number.isFinite(lng)
  })
)

const mapMarkers = computed(() =>
  validItems.value.map((item, idx) => {
    const isSel = selectedItem.value && String(selectedItem.value.resourceUnitId) === String(item.resourceUnitId)
    const rent = item.monthlyRent != null ? `¥${Number(item.monthlyRent).toLocaleString('zh-CN')}` : '面议'
    return {
      id: idx + 1,
      latitude: Number(item.latitude),
      longitude: Number(item.longitude),
      width: 24,
      height: 24,
      callout: {
        content: `${rent} · ${item.districtName || item.resourceName.slice(0, 6)}`,
        color: isSel ? '#ffffff' : '#10201d',
        bgColor: isSel ? '#0f766e' : '#ffffff',
        borderRadius: 14,
        borderWidth: 1,
        borderColor: isSel ? '#0f766e' : '#d1d5db',
        padding: 6,
        display: 'ALWAYS',
        fontSize: 12
      }
    }
  })
)

const mapCircles = computed(() => [
  {
    latitude: centerLat.value,
    longitude: centerLng.value,
    radius: radiusMeters.value,
    color: '#0f766e66',
    fillColor: '#0f766e14',
    strokeWidth: 2
  }
])

// Project GCJ-02 coordinates onto the H5 interactive canvas relative to the current center & radius.
function bubbleStyle(item: ListingItem) {
  const lat = Number(item.latitude)
  const lng = Number(item.longitude)
  const metersPerDegLat = 111_320
  const metersPerDegLng = Math.max(1000, metersPerDegLat * Math.cos((centerLat.value * Math.PI) / 180))
  const dx = (lng - centerLng.value) * metersPerDegLng
  const dy = (lat - centerLat.value) * metersPerDegLat
  const span = Math.max(radiusMeters.value * 1.15, 600)
  const left = Math.max(10, Math.min(90, 50 + (dx / span) * 44))
  const top = Math.max(12, Math.min(88, 50 - (dy / span) * 44))
  return { left: `${left}%`, top: `${top}%` }
}

function formatRent(val?: number | string | null) {
  if (val == null || val === '') return '面议'
  return `¥${Number(val).toLocaleString('zh-CN')}/月`
}

async function fetchNearby(lat = centerLat.value, lng = centerLng.value) {
  loading.value = true
  errorMessage.value = ''
  try {
    const res = await listResources({
      userLat: Number(lat.toFixed(6)),
      userLng: Number(lng.toFixed(6)),
      maxDistanceMeters: radiusMeters.value,
      cityCode: activeCity.value.code,
      sortBy: 'DISTANCE_ASC',
      pageSize: 50
    })
    items.value = Array.isArray(res) ? res : []
    if (items.value.length > 0 && !items.value.some((i) => String(i.resourceUnitId) === selectedId.value)) {
      selectedId.value = String(items.value[0].resourceUnitId)
    }
  } catch (err: any) {
    errorMessage.value = err?.message || '获取周边房源失败'
  } finally {
    loading.value = false
  }
}

function scheduleRefresh(lat: number, lng: number) {
  if (debounceTimer) clearTimeout(debounceTimer)
  debounceTimer = setTimeout(() => {
    void fetchNearby(lat, lng)
  }, 350)
}

function selectCity(city: CitySelection) {
  activeCity.value = city
  saveCity(city)
  centerLat.value = city.latitude
  centerLng.value = city.longitude
  selectedId.value = null
  void fetchNearby(city.latitude, city.longitude)
}

function selectRadius(opt: { meters: number; scale: number }) {
  radiusMeters.value = opt.meters
  mapScale.value = opt.scale
  void fetchNearby(centerLat.value, centerLng.value)
}

async function locateMe() {
  try {
    const loc = await requestCurrentLocation()
    centerLat.value = loc.latitude
    centerLng.value = loc.longitude
    if (loc.cityCode) {
      const matched = CITY_OPTIONS.find((c) => c.code === loc.cityCode)
      if (matched) activeCity.value = matched
    }
    uni.showToast({ title: `已定位：${loc.label}`, icon: 'none' })
    void fetchNearby(loc.latitude, loc.longitude)
  } catch (err: any) {
    uni.showToast({ title: err?.message || '定位失败，可切换城市查看', icon: 'none' })
  }
}

function onMarkerTap(e: any) {
  const markerId = Number(e?.detail?.markerId)
  const item = validItems.value[markerId - 1]
  if (item) selectedId.value = String(item.resourceUnitId)
}

function onRegionChange(e: any) {
  if (e?.type !== 'end') return
  const ctx = uni.createMapContext('alop-geo-map')
  ctx.getCenterLocation({
    success: (res) => {
      centerLat.value = Number(res.latitude)
      centerLng.value = Number(res.longitude)
      scheduleRefresh(centerLat.value, centerLng.value)
    }
  })
}

// H5 touch / mouse drag handlers on the interactive GCJ-02 canvas.
function startDrag(clientX: number, clientY: number) {
  dragStart.value = { x: clientX, y: clientY, lat: centerLat.value, lng: centerLng.value }
}

function moveDrag(clientX: number, clientY: number) {
  if (!dragStart.value) return
  const dxPx = clientX - dragStart.value.x
  const dyPx = clientY - dragStart.value.y
  const metersPerPx = (radiusMeters.value * 2.2) / 360
  const metersPerDegLat = 111_320
  const metersPerDegLng = Math.max(1000, metersPerDegLat * Math.cos((dragStart.value.lat * Math.PI) / 180))
  centerLng.value = dragStart.value.lng - (dxPx * metersPerPx) / metersPerDegLng
  centerLat.value = dragStart.value.lat + (dyPx * metersPerPx) / metersPerDegLat
}

function endDrag() {
  if (!dragStart.value) return
  dragStart.value = null
  scheduleRefresh(centerLat.value, centerLng.value)
}

function onTouchStart(e: any) {
  const t = e?.touches?.[0]
  if (t) startDrag(t.clientX, t.clientY)
}
function onTouchMove(e: any) {
  const t = e?.touches?.[0]
  if (t) moveDrag(t.clientX, t.clientY)
}
function onMouseDown(e: any) {
  startDrag(e.clientX, e.clientY)
}
function onMouseMove(e: any) {
  if (dragStart.value) moveDrag(e.clientX, e.clientY)
}

function goDetail(item: ListingItem) {
  uni.navigateTo({ url: `/pages/resource/detail?id=${item.resourceUnitId}` })
}

function openNav(item: ListingItem) {
  const lat = Number(item.latitude)
  const lng = Number(item.longitude)
  if (!Number.isFinite(lat) || !Number.isFinite(lng)) return
  // #ifdef H5
  const name = encodeURIComponent(item.resourceName)
  window.open(`https://uri.amap.com/marker?position=${lng},${lat}&name=${name}&coordinate=gaode&callnative=1`, '_blank', 'noopener,noreferrer')
  // #endif
  // #ifndef H5
  uni.openLocation({
    latitude: lat,
    longitude: lng,
    name: item.resourceName,
    address: item.nearbyLandmark || item.districtName || ''
  })
  // #endif
}

function goBack() {
  const pages = getCurrentPages()
  if (pages.length > 1) {
    uni.navigateBack()
  } else {
    uni.switchTab({ url: '/pages/resource/list' })
  }
}

onLoad(() => {
  const savedCity = getSavedCity()
  if (savedCity) {
    activeCity.value = savedCity
    centerLat.value = savedCity.latitude
    centerLng.value = savedCity.longitude
  }
  const savedLoc = getSavedUserLocation()
  if (savedLoc) {
    centerLat.value = savedLoc.latitude
    centerLng.value = savedLoc.longitude
  }
})

onShow(() => {
  void fetchNearby(centerLat.value, centerLng.value)
})
</script>

<template>
  <view class="map-page">
    <!-- Top Floating Bar -->
    <view class="top-bar">
      <view class="top-row">
        <text class="back-btn" @click="goBack">‹ 返回</text>
        <text class="top-title">地图找房 · {{ activeCity.name }}</text>
        <text class="loc-btn" @click="locateMe">定位</text>
      </view>

      <scroll-view scroll-x class="chip-scroll">
        <view class="chip-row">
          <text
            v-for="c in CITY_OPTIONS"
            :key="c.code"
            class="chip"
            :class="{ active: activeCity.code === c.code }"
            @click="selectCity(c)"
          >
            {{ c.name }}
          </text>
        </view>
      </scroll-view>

      <view class="radius-row">
        <text class="radius-label">检索半径</text>
        <view class="radius-pills">
          <text
            v-for="r in RADIUS_OPTIONS"
            :key="r.meters"
            class="r-pill"
            :class="{ active: radiusMeters === r.meters }"
            @click="selectRadius(r)"
          >
            {{ r.label }}
          </text>
        </view>
        <text class="count-tag">{{ validItems.length }} 套</text>
      </view>
    </view>

    <!-- Map Canvas -->
    <view class="map-stage">
      <!-- Native WeChat / App Map -->
      <!-- #ifndef H5 -->
      <map
        id="alop-geo-map"
        class="native-map"
        :latitude="centerLat"
        :longitude="centerLng"
        :scale="mapScale"
        :markers="mapMarkers"
        :circles="mapCircles"
        show-location
        @markertap="onMarkerTap"
        @regionchange="onRegionChange"
      />
      <!-- #endif -->

      <!-- Interactive H5 GCJ-02 Geo Canvas (Drag to pan & refresh geo_distance ring) -->
      <!-- #ifdef H5 -->
      <view
        class="h5-map-canvas"
        @touchstart="onTouchStart"
        @touchmove.prevent="onTouchMove"
        @touchend="endDrag"
        @mousedown="onMouseDown"
        @mousemove="onMouseMove"
        @mouseup="endDrag"
        @mouseleave="endDrag"
      >
        <view class="geo-grid" />
        <view class="geo-ring">
          <text class="ring-label">{{ (radiusMeters / 1000).toFixed(0) }}km 检索圈</text>
        </view>
        <view class="center-dot" />
        <view class="coord-hud">
          GCJ-02 · {{ centerLat.toFixed(4) }}, {{ centerLng.toFixed(4) }} · 拖动刷新
        </view>

        <view
          v-for="item in validItems"
          :key="item.resourceUnitId"
          class="price-bubble"
          :class="{ selected: selectedItem && String(selectedItem.resourceUnitId) === String(item.resourceUnitId) }"
          :style="bubbleStyle(item)"
          @click.stop="selectedId = String(item.resourceUnitId)"
        >
          <text class="bubble-price">
            {{ item.monthlyRent != null ? `¥${Number(item.monthlyRent).toLocaleString('zh-CN')}` : '面议' }}
          </text>
          <text class="bubble-sub">{{ item.districtName || item.cityName || '在租' }}</text>
        </view>

        <view v-if="loading" class="map-loading">刷新周边房源中...</view>
        <view v-else-if="errorMessage" class="map-loading error">{{ errorMessage }}</view>
        <view v-else-if="validItems.length === 0" class="map-loading">当前半径暂无带坐标房源，可放大半径或切换城市</view>
      </view>
      <!-- #endif -->
    </view>

    <!-- Bottom Synchronized Preview Card -->
    <view v-if="selectedItem" class="preview-card">
      <view class="preview-head">
        <view class="preview-title-wrap">
          <text class="preview-title">{{ selectedItem.resourceName }}</text>
          <text class="preview-meta">
            {{ selectedItem.districtName || selectedItem.cityName || '' }}
            · {{ selectedItem.area ?? '-' }}㎡
            <text v-if="selectedItem.distanceMeters != null"> · {{ formatDistance(selectedItem.distanceMeters) }}</text>
          </text>
        </view>
        <text class="preview-price">{{ formatRent(selectedItem.monthlyRent) }}</text>
      </view>
      <view class="preview-actions">
        <button class="btn-outline" @click="openNav(selectedItem)">高德导航</button>
        <button class="btn-primary" @click="goDetail(selectedItem)">查看房源详情</button>
      </view>
    </view>
  </view>
</template>

<style scoped>
.map-page {
  display: flex;
  flex-direction: column;
  height: 100vh;
  background: #f3f6f5;
  overflow: hidden;
}
.top-bar {
  background: #ffffff;
  padding: calc(16rpx + env(safe-area-inset-top)) 24rpx 16rpx;
  border-bottom: 1rpx solid #e5e7eb;
  z-index: 10;
}
.top-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12rpx;
}
.back-btn,
.loc-btn {
  font-size: 26rpx;
  font-weight: 600;
  color: #0f766e;
  padding: 6rpx 10rpx;
}
.top-title {
  font-size: 30rpx;
  font-weight: 700;
  color: #10201d;
}
.chip-scroll {
  white-space: nowrap;
  margin-bottom: 12rpx;
}
.chip-row {
  display: inline-flex;
  gap: 12rpx;
}
.chip {
  padding: 8rpx 20rpx;
  border-radius: 999rpx;
  font-size: 24rpx;
  background: #f3f4f6;
  color: #374151;
}
.chip.active {
  background: #0f766e;
  color: #ffffff;
  font-weight: 600;
}
.radius-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}
.radius-label {
  font-size: 22rpx;
  color: #6b7280;
}
.radius-pills {
  display: flex;
  gap: 10rpx;
  flex: 1;
}
.r-pill {
  padding: 6rpx 16rpx;
  border-radius: 8rpx;
  font-size: 22rpx;
  background: #eef2f1;
  color: #1f2937;
}
.r-pill.active {
  background: #10201d;
  color: #ffffff;
}
.count-tag {
  font-size: 22rpx;
  font-weight: 600;
  color: #0f766e;
}
.map-stage {
  flex: 1;
  position: relative;
  min-height: 0;
}
.native-map {
  width: 100%;
  height: 100%;
}
.h5-map-canvas {
  width: 100%;
  height: 100%;
  position: relative;
  overflow: hidden;
  background: linear-gradient(160deg, #e7f0ed 0%, #f4f7f5 50%, #e4ecea 100%);
  user-select: none;
  cursor: grab;
}
.h5-map-canvas:active {
  cursor: grabbing;
}
.geo-grid {
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(15, 118, 110, 0.08) 1px, transparent 1px),
    linear-gradient(90deg, rgba(15, 118, 110, 0.08) 1px, transparent 1px);
  background-size: 64rpx 64rpx;
}
.geo-ring {
  position: absolute;
  left: 50%;
  top: 50%;
  width: 560rpx;
  height: 560rpx;
  transform: translate(-50%, -50%);
  border-radius: 50%;
  border: 3rpx dashed rgba(15, 118, 110, 0.45);
  background: rgba(15, 118, 110, 0.06);
  display: flex;
  align-items: flex-start;
  justify-content: center;
  padding-top: 16rpx;
}
.ring-label {
  font-size: 20rpx;
  color: #0f766e;
  font-weight: 600;
  background: rgba(255, 255, 255, 0.85);
  padding: 2rpx 12rpx;
  border-radius: 999rpx;
}
.center-dot {
  position: absolute;
  left: 50%;
  top: 50%;
  width: 22rpx;
  height: 22rpx;
  transform: translate(-50%, -50%);
  border-radius: 50%;
  background: #0f766e;
  border: 6rpx solid rgba(15, 118, 110, 0.25);
}
.coord-hud {
  position: absolute;
  left: 20rpx;
  top: 20rpx;
  font-size: 20rpx;
  color: #374151;
  background: rgba(255, 255, 255, 0.9);
  padding: 6rpx 14rpx;
  border-radius: 999rpx;
}
.price-bubble {
  position: absolute;
  transform: translate(-50%, -100%);
  background: #ffffff;
  color: #10201d;
  border: 2rpx solid #0f766e;
  border-radius: 20rpx;
  padding: 8rpx 16rpx;
  box-shadow: 0 6rpx 18rpx rgba(16, 32, 29, 0.14);
  display: flex;
  flex-direction: column;
  align-items: center;
  z-index: 3;
}
.price-bubble.selected {
  background: #0f766e;
  color: #ffffff;
  transform: translate(-50%, -106%) scale(1.08);
  z-index: 6;
}
.bubble-price {
  font-size: 24rpx;
  font-weight: 700;
  line-height: 1.2;
}
.bubble-sub {
  font-size: 18rpx;
  opacity: 0.85;
}
.map-loading {
  position: absolute;
  bottom: 24rpx;
  left: 50%;
  transform: translateX(-50%);
  background: rgba(16, 32, 29, 0.82);
  color: #ffffff;
  font-size: 22rpx;
  padding: 8rpx 20rpx;
  border-radius: 999rpx;
  z-index: 8;
}
.map-loading.error {
  background: #dc2626;
}
.preview-card {
  background: #ffffff;
  border-top: 1rpx solid #e5e7eb;
  padding: 20rpx 24rpx calc(20rpx + env(safe-area-inset-bottom));
  box-shadow: 0 -8rpx 24rpx rgba(16, 32, 29, 0.08);
}
.preview-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16rpx;
  margin-bottom: 16rpx;
}
.preview-title-wrap {
  display: flex;
  flex-direction: column;
  gap: 6rpx;
  flex: 1;
}
.preview-title {
  font-size: 28rpx;
  font-weight: 700;
  color: #10201d;
}
.preview-meta {
  font-size: 22rpx;
  color: #6b7280;
}
.preview-price {
  font-size: 28rpx;
  font-weight: 700;
  color: #0f766e;
  white-space: nowrap;
}
.preview-actions {
  display: flex;
  gap: 16rpx;
}
.btn-outline,
.btn-primary {
  flex: 1;
  font-size: 26rpx;
  font-weight: 600;
  border-radius: 12rpx;
  padding: 14rpx 0;
  line-height: 1.2;
}
.btn-outline {
  background: #f0fdfa;
  color: #0f766e;
  border: 2rpx solid #0f766e;
}
.btn-primary {
  background: #0f766e;
  color: #ffffff;
  border: none;
}
</style>
