<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listCities, listResources } from '@/api/resource'
import PropertyCard from '@/components/PropertyCard.vue'
import type { CityStatOption } from '@/data/publicShowcase'
import { refreshMessageTabBadge } from '@/utils/tabBadge'
import {
  CITY_OPTIONS,
  clearCity,
  clearUserLocation,
  findCityByCodeOrName,
  formatDistance,
  getLandmarksForCity,
  getSavedCity,
  getSavedUserLocation,
  matchLandmarkByAddress,
  requestCurrentLocation,
  saveCity,
  saveUserLocation,
  type CitySelection,
  type LandmarkPreset,
  type UserLocation
} from '@/utils/userLocation'

type FilterPanel = '' | 'CITY' | 'LOCATION' | 'PRICE' | 'ORIENTATION' | 'DISTANCE' | 'SORT'

const TYPE_FILTERS = [
  { code: '', label: '全部' },
  { code: 'APARTMENT_UNIT', label: '品质公寓' },
  { code: 'OFFICE_UNIT', label: '办公空间' },
  { code: 'RETAIL_SHOP', label: '临街商铺' },
  { code: 'PARKING_SPACE', label: '充电车位' }
]

const PRICE_PRESETS = [
  { label: '不限租金', min: '', max: '' },
  { label: '¥4,000 以下', min: '', max: '4000' },
  { label: '¥4,000 - 7,000', min: '4000', max: '7000' },
  { label: '¥7,000 - 15,000', min: '7000', max: '15000' },
  { label: '¥15,000 以上', min: '15000', max: '' }
]

const ORIENTATION_OPTIONS = [
  { code: 'SOUTH', label: '朝南' },
  { code: 'NORTH_SOUTH', label: '南北通透' },
  { code: 'SOUTHEAST', label: '东南' },
  { code: 'SOUTHWEST', label: '西南' },
  { code: 'EAST', label: '朝东' },
  { code: 'WEST', label: '朝西' },
  { code: 'NORTH', label: '朝北' }
]

const ORIENTATION_LABEL: Record<string, string> = Object.fromEntries(
  ORIENTATION_OPTIONS.map((o) => [o.code, o.label])
)

const DISTANCE_RANGE_PRESETS = [
  { label: '不限距离', min: '', max: '' },
  { label: '500m 内', min: '', max: '500' },
  { label: '500m - 1km', min: '500', max: '1000' },
  { label: '1km - 2km', min: '1000', max: '2000' },
  { label: '2km - 3km', min: '2000', max: '3000' },
  { label: '3km - 5km', min: '3000', max: '5000' }
]

const SORT_OPTIONS = [
  { code: 'DEFAULT', label: '综合推荐' },
  { code: 'DISTANCE_ASC', label: '距离最近优先' },
  { code: 'PRICE_ASC', label: '租金从低到高' },
  { code: 'PRICE_DESC', label: '租金从高到低' },
  { code: 'AREA_DESC', label: '面积从大到小' }
]

const keyword = ref('')
const resourceType = ref('')
const priceMin = ref('')
const priceMax = ref('')
const selectedOrientations = ref<string[]>([])
const minDistanceMeters = ref('')
const maxDistanceMeters = ref('')
const sortBy = ref('DEFAULT')
const openPanel = ref<FilterPanel>('')

// City state
const selectedCity = ref<CitySelection | null>(null)
const cityStats = ref<CityStatOption[]>([])

const cityChoices = computed(() =>
  CITY_OPTIONS.map((c) => {
    const stat = cityStats.value.find((s) => s.cityCode === c.code || s.cityName === c.name)
    return { ...c, listingCount: stat ? Number(stat.listingCount) || 0 : 0 }
  })
)

const landmarkChoices = computed(() => getLandmarksForCity(selectedCity.value?.code))

// User location state
const userLocation = ref<UserLocation | null>(null)
const addressInput = ref('')
const customLatInput = ref('31.2240')
const customLngInput = ref('121.4450')
const showCoordsInput = ref(false)
const locating = ref(false)
const locationTip = ref('')

const items = ref<any[]>([])
const loading = ref(false)
const errorMessage = ref('')

const pricePillLabel = computed(() => {
  if (priceMin.value && priceMax.value) return `¥${priceMin.value}-${priceMax.value}`
  if (priceMax.value) return `≤¥${priceMax.value}`
  if (priceMin.value) return `≥¥${priceMin.value}`
  return '租金'
})

const orientationPillLabel = computed(() => {
  if (selectedOrientations.value.length === 0) return '朝向'
  if (selectedOrientations.value.length === 1) {
    return ORIENTATION_LABEL[selectedOrientations.value[0]] || selectedOrientations.value[0]
  }
  return `朝向(${selectedOrientations.value.length})`
})

const distancePillLabel = computed(() => {
  const minVal = minDistanceMeters.value.trim() ? Number(minDistanceMeters.value) : null
  const maxVal = maxDistanceMeters.value.trim() ? Number(maxDistanceMeters.value) : null
  if (minVal && maxVal) return `${formatDistance(minVal)}-${formatDistance(maxVal)}`
  if (maxVal) return `${formatDistance(maxVal)}内`
  if (minVal) return `≥${formatDistance(minVal)}`
  return '距离'
})

const sortPillLabel = computed(() => {
  const found = SORT_OPTIONS.find((s) => s.code === sortBy.value)
  return sortBy.value === 'DEFAULT' ? '排序' : found?.label || '排序'
})

const hasActiveFilters = computed(
  () =>
    Boolean(priceMin.value) ||
    Boolean(priceMax.value) ||
    selectedOrientations.value.length > 0 ||
    Boolean(minDistanceMeters.value) ||
    Boolean(maxDistanceMeters.value) ||
    sortBy.value !== 'DEFAULT'
)

async function fetchList() {
  loading.value = true
  errorMessage.value = ''
  try {
    const params: Record<string, any> = { pageNo: 1, pageSize: 50 }
    if (keyword.value.trim()) params.keyword = keyword.value.trim()
    if (resourceType.value.trim()) params.resourceType = resourceType.value.trim()
    if (priceMin.value.trim()) params.priceMin = Number(priceMin.value.trim())
    if (priceMax.value.trim()) params.priceMax = Number(priceMax.value.trim())
    if (selectedOrientations.value.length > 0) params.orientation = selectedOrientations.value.join(',')
    if (minDistanceMeters.value.trim()) params.minDistanceMeters = Number(minDistanceMeters.value.trim())
    if (maxDistanceMeters.value.trim()) params.maxDistanceMeters = Number(maxDistanceMeters.value.trim())
    if (userLocation.value) {
      params.userLat = userLocation.value.latitude
      params.userLng = userLocation.value.longitude
      params.locationAddress = userLocation.value.label
    }
    if (selectedCity.value) params.city = selectedCity.value.code
    if (sortBy.value !== 'DEFAULT') params.sortBy = sortBy.value
    const res = await listResources(params)
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '加载房源失败'
  } finally {
    loading.value = false
  }
}

function togglePanel(panel: FilterPanel) {
  locationTip.value = ''
  openPanel.value = openPanel.value === panel ? '' : panel
}

function selectType(code: string) {
  resourceType.value = code
  fetchList()
}

function applyPricePreset(min: string, max: string) {
  priceMin.value = min
  priceMax.value = max
}

function applyDistancePreset(min: string, max: string) {
  minDistanceMeters.value = min
  maxDistanceMeters.value = max
}

function toggleOrientation(code: string) {
  if (selectedOrientations.value.includes(code)) {
    selectedOrientations.value = selectedOrientations.value.filter((c) => c !== code)
  } else {
    selectedOrientations.value = [...selectedOrientations.value, code]
  }
}

async function handleGpsLocate() {
  locating.value = true
  locationTip.value = ''
  try {
    const loc = await requestCurrentLocation()
    userLocation.value = loc
    syncCityFromLocation(loc)
    addressInput.value = loc.label
    customLatInput.value = String(loc.latitude)
    customLngInput.value = String(loc.longitude)
    openPanel.value = ''
    uni.showToast({ title: `已定位：${loc.label}`, icon: 'none' })
    fetchList()
  } catch (err: any) {
    locationTip.value = err?.message || '定位未授权，请选择下方商圈或输入定位地址'
  } finally {
    locating.value = false
  }
}

function locationCityCode(loc: UserLocation | null): string | undefined {
  if (!loc) return undefined
  return loc.cityCode || matchLandmarkByAddress(loc.label)?.cityCode
}

function selectCity(city: CitySelection | null) {
  selectedCity.value = city
  if (city) {
    saveCity(city)
  } else {
    clearCity()
  }
  // A location in another city makes distance filtering meaningless; drop it.
  if (city && userLocation.value && locationCityCode(userLocation.value) !== city.code) {
    clearUserLocation()
    userLocation.value = null
    addressInput.value = ''
  }
  openPanel.value = ''
  fetchList()
}

function syncCityFromLocation(loc: UserLocation) {
  const city = findCityByCodeOrName(locationCityCode(loc))
  if (city && selectedCity.value?.code !== city.code) {
    selectedCity.value = city
    saveCity(city)
  }
}

function pickLandmark(preset: LandmarkPreset) {
  const loc: UserLocation = {
    label: preset.label,
    address: preset.address,
    latitude: preset.latitude,
    longitude: preset.longitude,
    cityCode: preset.cityCode,
    cityName: preset.cityName,
    source: 'PRESET'
  }
  syncCityFromLocation(loc)
  saveUserLocation(loc)
  userLocation.value = loc
  addressInput.value = preset.label
  customLatInput.value = String(preset.latitude)
  customLngInput.value = String(preset.longitude)
  openPanel.value = ''
  fetchList()
}

function submitCustomLocation() {
  locationTip.value = ''
  const rawAddr = addressInput.value.trim()
  const matched = matchLandmarkByAddress(rawAddr, selectedCity.value?.code)
  let lat = matched ? matched.latitude : Number(customLatInput.value)
  let lng = matched ? matched.longitude : Number(customLngInput.value)
  if (!Number.isFinite(lat) || !Number.isFinite(lng) || lat === 0 || lng === 0) {
    locationTip.value = '请输入有效地址关键词（如静安寺/徐家汇/前滩）或填写经纬度坐标'
    showCoordsInput.value = true
    return
  }
  const label = rawAddr || matched?.label || '自定义定位'
  const loc: UserLocation = {
    label,
    address: matched ? matched.address : `${label} (${lat.toFixed(4)}, ${lng.toFixed(4)})`,
    latitude: Number(lat.toFixed(6)),
    longitude: Number(lng.toFixed(6)),
    cityCode: matched?.cityCode || selectedCity.value?.code,
    cityName: matched?.cityName || selectedCity.value?.name,
    source: matched ? 'PRESET' : 'CUSTOM'
  }
  syncCityFromLocation(loc)
  saveUserLocation(loc)
  userLocation.value = loc
  openPanel.value = ''
  fetchList()
}

function handleClearLocation() {
  clearUserLocation()
  userLocation.value = null
  addressInput.value = ''
  openPanel.value = ''
  fetchList()
}

function confirmFilters() {
  openPanel.value = ''
  fetchList()
}

function resetCurrentPanel() {
  if (openPanel.value === 'PRICE') {
    priceMin.value = ''
    priceMax.value = ''
  } else if (openPanel.value === 'ORIENTATION') {
    selectedOrientations.value = []
  } else if (openPanel.value === 'DISTANCE') {
    minDistanceMeters.value = ''
    maxDistanceMeters.value = ''
  } else if (openPanel.value === 'SORT') {
    sortBy.value = 'DEFAULT'
  }
}

function resetAllFilters() {
  priceMin.value = ''
  priceMax.value = ''
  selectedOrientations.value = []
  minDistanceMeters.value = ''
  maxDistanceMeters.value = ''
  sortBy.value = 'DEFAULT'
  openPanel.value = ''
  fetchList()
}

function clearKeyword() {
  keyword.value = ''
  fetchList()
}

function goMap() {
  uni.navigateTo({ url: '/pages/resource/map' })
}

function goDetail(id: number | string) {
  uni.navigateTo({ url: `/pages/resource/detail?id=${id}` })
}

onShow(() => {
  selectedCity.value = getSavedCity()
  listCities()
    .then((list) => {
      cityStats.value = Array.isArray(list) ? list : []
    })
    .catch(() => {
      cityStats.value = []
    })
  const saved = getSavedUserLocation()
  userLocation.value = saved
  if (saved) {
    addressInput.value = saved.label
    customLatInput.value = String(saved.latitude)
    customLngInput.value = String(saved.longitude)
  }
  const preset = uni.getStorageSync('alop_browse_preset')
  if (preset && typeof preset === 'object') {
    uni.removeStorageSync('alop_browse_preset')
    if (preset.openLocation) openPanel.value = 'LOCATION'
    if (preset.openCity) openPanel.value = 'CITY'
    if (preset.priceMin) priceMin.value = String(preset.priceMin)
    if (preset.priceMax) priceMax.value = String(preset.priceMax)
    if (preset.orientation) selectedOrientations.value = [String(preset.orientation)]
    if (preset.minDistanceMeters) minDistanceMeters.value = String(preset.minDistanceMeters)
    if (preset.maxDistanceMeters) maxDistanceMeters.value = String(preset.maxDistanceMeters)
    if (preset.defaultLandmark && !userLocation.value) {
      const lm = matchLandmarkByAddress(String(preset.defaultLandmark))
      if (lm) {
        const loc: UserLocation = { ...lm, source: 'PRESET' }
        saveUserLocation(loc)
        userLocation.value = loc
        syncCityFromLocation(loc)
      }
    }
  }
  fetchList()
  void refreshMessageTabBadge()
})
</script>

<template>
  <view class="browse-page">
    <!-- Sticky Modern Header: Title + Location Bar + Search + Category + 4-Dim Filter Strip -->
    <view class="sticky-head">
      <view class="head-title-row">
        <view class="head-title-left">
          <view class="city-pill" @click="togglePanel('CITY')">
            <text class="city-pill-text">{{ selectedCity ? selectedCity.name : '全部城市' }}</text>
            <text class="city-pill-caret">▾</text>
          </view>
          <text class="head-title">发现好房</text>
        </view>
        <view style="display: flex; align-items: center; gap: 14rpx">
          <text
            style="font-size: 24rpx; font-weight: 600; color: #0f766e; background: #f0fdfa; border: 1rpx solid #99f6e4; padding: 6rpx 16rpx; border-radius: 999rpx"
            @click="goMap"
          >
            地图找房
          </text>
          <text class="head-count">{{ items.length }} 套在租</text>
        </view>
      </view>

      <!-- User Location Setting Strip -->
      <view class="loc-bar" @click="togglePanel('LOCATION')">
        <image class="loc-pin" src="/static/icons/pin.png" mode="aspectFit" />
        <view class="loc-copy">
          <text class="loc-label">
            {{ userLocation ? `定位：${userLocation.label}` : '设置定位地址 · 按真实距离范围找房' }}
          </text>
          <text v-if="userLocation" class="loc-sub">{{ userLocation.address }}</text>
        </view>
        <text class="loc-action">{{ openPanel === 'LOCATION' ? '收起' : userLocation ? '更换 ▾' : '去设置 ▾' }}</text>
      </view>

      <view class="search-bar">
        <image class="s-icon" src="/static/icons/search.png" mode="aspectFit" />
        <input
          v-model="keyword"
          class="s-input"
          placeholder="搜索公寓、商圈或地铁站名"
          confirm-type="search"
          @confirm="fetchList"
        />
        <text v-if="keyword" class="s-clear" @click="clearKeyword">清空</text>
        <view class="s-go" @click="fetchList">{{ loading ? '...' : '搜索' }}</view>
      </view>

      <scroll-view scroll-x class="cat-scroll" :show-scrollbar="false">
        <view class="cat-row">
          <view
            v-for="opt in TYPE_FILTERS"
            :key="opt.code || 'ALL'"
            class="cat-pill"
            :class="{ 'is-active': resourceType === opt.code }"
            @click="selectType(opt.code)"
          >
            {{ opt.label }}
          </view>
        </view>
      </scroll-view>

      <!-- Price / Orientation / Distance Range / Sort Filter Strip -->
      <view class="filter-bar">
        <view
          class="f-pill"
          :class="{ 'is-open': openPanel === 'PRICE', 'is-active': Boolean(priceMin || priceMax) }"
          @click="togglePanel('PRICE')"
        >
          <text class="f-text">{{ pricePillLabel }}</text>
          <text class="f-caret">▾</text>
        </view>

        <view
          class="f-pill"
          :class="{ 'is-open': openPanel === 'ORIENTATION', 'is-active': selectedOrientations.length > 0 }"
          @click="togglePanel('ORIENTATION')"
        >
          <text class="f-text">{{ orientationPillLabel }}</text>
          <text class="f-caret">▾</text>
        </view>

        <view
          class="f-pill"
          :class="{ 'is-open': openPanel === 'DISTANCE', 'is-active': Boolean(minDistanceMeters || maxDistanceMeters) }"
          @click="togglePanel('DISTANCE')"
        >
          <text class="f-text">{{ distancePillLabel }}</text>
          <text class="f-caret">▾</text>
        </view>

        <view
          class="f-pill"
          :class="{ 'is-open': openPanel === 'SORT', 'is-active': sortBy !== 'DEFAULT' }"
          @click="togglePanel('SORT')"
        >
          <text class="f-text">{{ sortPillLabel }}</text>
          <text class="f-caret">▾</text>
        </view>
      </view>

      <!-- Expandable Popover Panel -->
      <view v-if="openPanel" class="filter-sheet">
        <!-- CITY PICKER PANEL -->
        <template v-if="openPanel === 'CITY'">
          <view class="sheet-title">选择城市</view>
          <view class="city-grid">
            <view
              class="city-cell"
              :class="{ 'is-active': !selectedCity }"
              @click="selectCity(null)"
            >
              <text class="city-cell-name">全部城市</text>
              <text class="city-cell-count">不限</text>
            </view>
            <view
              v-for="c in cityChoices"
              :key="c.code"
              class="city-cell"
              :class="{ 'is-active': selectedCity?.code === c.code, 'is-empty': c.listingCount === 0 }"
              @click="selectCity({ code: c.code, name: c.name, latitude: c.latitude, longitude: c.longitude })"
            >
              <text class="city-cell-name">{{ c.name }}</text>
              <text class="city-cell-count">{{ c.listingCount > 0 ? `${c.listingCount} 套在租` : '即将开放' }}</text>
            </view>
          </view>
        </template>

        <!-- LOCATION PICKER PANEL -->
        <template v-else-if="openPanel === 'LOCATION'">
          <view class="loc-sheet-head">
            <text class="sheet-title" style="margin-bottom: 0">设置定位参考地址</text>
            <view class="gps-btn" @click="handleGpsLocate">
              <image class="gps-ico" src="/static/icons/gps.png" mode="aspectFit" />
              <text class="gps-text">{{ locating ? '定位中...' : '获取当前定位' }}</text>
            </view>
          </view>

          <view v-if="locationTip" class="loc-tip">{{ locationTip }}</view>

          <view class="sheet-sub-label">
            {{ selectedCity ? `${selectedCity.name}热门商圈 / 地铁站一键定位` : '热门商圈 / 地铁站一键定位' }}
          </view>
          <view class="sheet-chips">
            <view
              v-for="lm in landmarkChoices"
              :key="lm.cityCode + lm.label"
              class="sheet-chip"
              :class="{ 'is-active': userLocation?.label === lm.label }"
              @click="pickLandmark(lm)"
            >
              {{ lm.label }}
            </view>
          </view>

          <view class="sheet-sub-label" style="margin-top: 20rpx">手动输入定位地址 / 公司附近</view>
          <view class="range-row" style="margin-top: 10rpx">
            <input
              v-model="addressInput"
              class="range-input"
              :placeholder="`输入地址或商圈（如 ${landmarkChoices.slice(0, 3).map((l) => l.label).join('、')}）`"
            />
          </view>

          <view class="coord-toggle" @click="showCoordsInput = !showCoordsInput">
            {{ showCoordsInput ? '收起精确经纬度设置 ▲' : '高级：自定义经纬度坐标 ▾' }}
          </view>
          <view v-if="showCoordsInput" class="range-row" style="margin-top: 10rpx">
            <input v-model="customLatInput" class="range-input" placeholder="纬度 (如 31.2240)" />
            <input v-model="customLngInput" class="range-input" placeholder="经度 (如 121.4450)" />
          </view>

          <view class="sheet-actions">
            <button v-if="userLocation" class="sheet-reset" @click="handleClearLocation">清除定位</button>
            <button v-else class="sheet-reset" @click="openPanel = ''">取消</button>
            <button class="sheet-confirm" @click="submitCustomLocation">应用定位并找房</button>
          </view>
        </template>

        <!-- PRICE PANEL -->
        <template v-else-if="openPanel === 'PRICE'">
          <view class="sheet-title">月租预算范围 (元/月)</view>
          <view class="sheet-chips">
            <view
              v-for="p in PRICE_PRESETS"
              :key="p.label"
              class="sheet-chip"
              :class="{ 'is-active': priceMin === p.min && priceMax === p.max }"
              @click="applyPricePreset(p.min, p.max)"
            >
              {{ p.label }}
            </view>
          </view>
          <view class="range-row">
            <input v-model="priceMin" type="number" class="range-input" placeholder="最低月租 (元)" />
            <text class="range-dash">—</text>
            <input v-model="priceMax" type="number" class="range-input" placeholder="最高月租 (元)" />
          </view>
        </template>

        <!-- ORIENTATION PANEL -->
        <template v-else-if="openPanel === 'ORIENTATION'">
          <view class="sheet-title">房源朝向（支持多选）</view>
          <view class="sheet-chips">
            <view
              class="sheet-chip"
              :class="{ 'is-active': selectedOrientations.length === 0 }"
              @click="selectedOrientations = []"
            >
              不限朝向
            </view>
            <view
              v-for="o in ORIENTATION_OPTIONS"
              :key="o.code"
              class="sheet-chip"
              :class="{ 'is-active': selectedOrientations.includes(o.code) }"
              @click="toggleOrientation(o.code)"
            >
              {{ o.label }}
            </view>
          </view>
        </template>

        <!-- DISTANCE RANGE PANEL -->
        <template v-else-if="openPanel === 'DISTANCE'">
          <view class="loc-sheet-head" style="margin-bottom: 14rpx">
            <text class="sheet-title" style="margin-bottom: 0">距离范围筛选（支持区间）</text>
            <text class="loc-inline-link" @click="togglePanel('LOCATION')">
              {{ userLocation ? `参考点：${userLocation.label}` : '设置定位地址 ›' }}
            </text>
          </view>

          <view v-if="!userLocation" class="loc-tip" style="margin-bottom: 14rpx">
            当前按距地铁站距离筛选；点击右上角「设置定位地址」可按您指定位置的真实距离测算。
          </view>

          <view class="sheet-chips">
            <view
              v-for="d in DISTANCE_RANGE_PRESETS"
              :key="d.label"
              class="sheet-chip"
              :class="{ 'is-active': minDistanceMeters === d.min && maxDistanceMeters === d.max }"
              @click="applyDistancePreset(d.min, d.max)"
            >
              {{ d.label }}
            </view>
          </view>

          <view class="range-row">
            <input
              v-model="minDistanceMeters"
              type="number"
              class="range-input"
              placeholder="最小距离 (米，如 1000)"
            />
            <text class="range-dash">—</text>
            <input
              v-model="maxDistanceMeters"
              type="number"
              class="range-input"
              placeholder="最大距离 (米，如 2000)"
            />
          </view>
        </template>

        <!-- SORT PANEL -->
        <template v-else-if="openPanel === 'SORT'">
          <view class="sheet-title">排序方式</view>
          <view class="sort-list">
            <view
              v-for="s in SORT_OPTIONS"
              :key="s.code"
              class="sort-row"
              :class="{ 'is-active': sortBy === s.code }"
              @click="sortBy = s.code; confirmFilters()"
            >
              <text>{{ s.label }}</text>
              <text v-if="sortBy === s.code" class="sort-check">✓</text>
            </view>
          </view>
        </template>

        <view v-if="openPanel !== 'SORT' && openPanel !== 'LOCATION' && openPanel !== 'CITY'" class="sheet-actions">
          <button class="sheet-reset" @click="resetCurrentPanel">重置</button>
          <button class="sheet-confirm" @click="confirmFilters">确定筛选</button>
        </view>
      </view>

      <!-- Active Filter Clear Strip -->
      <view v-if="hasActiveFilters && !openPanel" class="active-strip">
        <text class="active-hint">
          {{ userLocation ? `以「${userLocation.label}」测算距离` : '已启用多维筛选条件' }}
        </text>
        <text class="active-reset" @click="resetAllFilters">一键清空</text>
      </view>
    </view>

    <view class="feed-wrap">
      <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>
      <view v-if="loading && items.length === 0" class="m-empty">正在按位置与条件筛选房源...</view>
      <view v-else-if="!loading && items.length === 0" class="m-empty">
        当前位置与筛选范围内暂无匹配房源，可放宽距离区间或重置条件
        <view v-if="hasActiveFilters" style="margin-top: 24rpx">
          <button class="m-btn-sm" @click="resetAllFilters">重置全部筛选</button>
        </view>
      </view>

      <PropertyCard
        v-for="item in items"
        :key="item.resourceUnitId"
        :item="item"
        @select="goDetail"
      />
    </view>
  </view>
</template>

<style scoped>
.browse-page {
  min-height: 100vh;
  background: var(--m-bg, #f6f7f6);
  padding-bottom: calc(64rpx + env(safe-area-inset-bottom));
}
.sticky-head {
  position: sticky;
  top: 0;
  z-index: 20;
  background: var(--m-bg, #f6f7f6);
  padding: calc(30rpx + env(safe-area-inset-top)) 30rpx 14rpx;
}
.head-title-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 14rpx;
}
.head-title-left {
  display: flex;
  align-items: center;
  gap: 16rpx;
  min-width: 0;
}
.city-pill {
  display: flex;
  align-items: center;
  gap: 6rpx;
  height: 56rpx;
  padding: 0 20rpx;
  border-radius: 999rpx;
  background: var(--m-ink, #111816);
  flex-shrink: 0;
}
.city-pill-text {
  font-size: 24rpx;
  font-weight: 700;
  color: #ffffff;
}
.city-pill-caret {
  font-size: 18rpx;
  color: rgba(255, 255, 255, 0.72);
}
.city-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 14rpx;
}
.city-cell {
  padding: 20rpx 16rpx;
  border-radius: 20rpx;
  background: var(--m-surface-subtle, #f2f4f3);
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}
.city-cell.is-active {
  background: var(--m-accent, #0e6f64);
}
.city-cell.is-empty {
  opacity: 0.6;
}
.city-cell-name {
  font-size: 28rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
}
.city-cell-count {
  font-size: 20rpx;
  color: var(--m-ink-muted, #7c8b86);
}
.city-cell.is-active .city-cell-name,
.city-cell.is-active .city-cell-count {
  color: #ffffff;
}
.head-title {
  font-size: 44rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  letter-spacing: -1rpx;
}
.head-count {
  font-size: 24rpx;
  color: var(--m-ink-muted, #7c8b86);
  font-variant-numeric: tabular-nums;
}
.loc-bar {
  display: flex;
  align-items: center;
  gap: 12rpx;
  padding: 16rpx 22rpx;
  border-radius: 22rpx;
  background: var(--m-accent-soft, #e9f4f2);
  margin-bottom: 16rpx;
}
.loc-pin {
  width: 32rpx;
  height: 32rpx;
  flex-shrink: 0;
}
.loc-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.loc-label {
  font-size: 24rpx;
  font-weight: 700;
  color: var(--m-accent, #0e6f64);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.loc-sub {
  font-size: 20rpx;
  color: var(--m-ink-secondary, #4c5b56);
  margin-top: 2rpx;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.loc-action {
  font-size: 22rpx;
  font-weight: 700;
  color: var(--m-accent, #0e6f64);
  flex-shrink: 0;
}
.search-bar {
  height: 88rpx;
  padding: 0 12rpx 0 26rpx;
  border-radius: 999rpx;
  background: var(--m-surface, #ffffff);
  box-shadow: var(--m-shadow-card, 0 10rpx 36rpx rgba(17, 24, 22, 0.055));
  display: flex;
  align-items: center;
  gap: 12rpx;
  margin-bottom: 16rpx;
}
.s-icon {
  width: 32rpx;
  height: 32rpx;
  flex-shrink: 0;
}
.s-input {
  flex: 1;
  height: 72rpx;
  font-size: 27rpx;
  color: var(--m-ink, #111816);
}
.s-clear {
  font-size: 23rpx;
  color: var(--m-ink-muted, #7c8b86);
  padding: 0 8rpx;
}
.s-go {
  height: 64rpx;
  line-height: 64rpx;
  padding: 0 26rpx;
  border-radius: 999rpx;
  background: var(--m-accent, #0e6f64);
  color: #ffffff;
  font-size: 24rpx;
  font-weight: 600;
  flex-shrink: 0;
}
.cat-scroll {
  width: 100%;
  white-space: nowrap;
  margin-bottom: 14rpx;
}
.cat-row {
  display: inline-flex;
  gap: 12rpx;
}
.cat-pill {
  height: 58rpx;
  line-height: 58rpx;
  padding: 0 24rpx;
  border-radius: 999rpx;
  background: var(--m-surface, #ffffff);
  color: var(--m-ink-secondary, #4c5b56);
  font-size: 23rpx;
  font-weight: 600;
}
.cat-pill.is-active {
  background: var(--m-ink, #111816);
  color: var(--m-surface, #ffffff);
}
.filter-bar {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 10rpx;
}
.f-pill {
  height: 64rpx;
  padding: 0 10rpx;
  border-radius: 16rpx;
  background: var(--m-surface, #ffffff);
  color: var(--m-ink-secondary, #4c5b56);
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 5rpx;
  box-shadow: 0 4rpx 12rpx rgba(17, 24, 22, 0.04);
}
.f-pill.is-active {
  background: var(--m-accent-soft, #e9f4f2);
  color: var(--m-accent, #0e6f64);
}
.f-pill.is-open {
  background: var(--m-ink, #111816);
  color: var(--m-surface, #ffffff);
}
.f-text {
  font-size: 22rpx;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.f-caret {
  font-size: 18rpx;
  opacity: 0.72;
}
.filter-sheet {
  margin-top: 16rpx;
  background: var(--m-surface, #ffffff);
  border-radius: 26rpx;
  padding: 26rpx 24rpx 24rpx;
  box-shadow: var(--m-shadow-float, 0 16rpx 40rpx rgba(17, 24, 22, 0.12));
}
.loc-sheet-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
  margin-bottom: 18rpx;
}
.gps-btn {
  display: inline-flex;
  align-items: center;
  gap: 8rpx;
  padding: 10rpx 20rpx;
  border-radius: 999rpx;
  background: var(--m-accent-soft, #e9f4f2);
}
.gps-ico {
  width: 28rpx;
  height: 28rpx;
}
.gps-text {
  font-size: 22rpx;
  font-weight: 700;
  color: var(--m-accent, #0e6f64);
}
.loc-inline-link {
  font-size: 22rpx;
  font-weight: 600;
  color: var(--m-accent, #0e6f64);
}
.loc-tip {
  padding: 12rpx 16rpx;
  border-radius: 14rpx;
  background: var(--m-warn-soft, #fef3c7);
  color: var(--m-warn, #b45309);
  font-size: 22rpx;
  line-height: 1.5;
  margin-bottom: 16rpx;
}
.sheet-sub-label {
  font-size: 22rpx;
  font-weight: 600;
  color: var(--m-ink-muted, #7c8b86);
  margin-bottom: 12rpx;
}
.coord-toggle {
  margin-top: 14rpx;
  font-size: 22rpx;
  font-weight: 600;
  color: var(--m-ink-muted, #7c8b86);
}
.sheet-title {
  font-size: 25rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  margin-bottom: 18rpx;
}
.sheet-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
}
.sheet-chip {
  height: 62rpx;
  line-height: 62rpx;
  padding: 0 22rpx;
  border-radius: 999rpx;
  background: var(--m-surface-subtle, #f2f4f3);
  color: var(--m-ink-secondary, #4c5b56);
  font-size: 23rpx;
  font-weight: 600;
}
.sheet-chip.is-active {
  background: var(--m-accent, #0e6f64);
  color: #ffffff;
}
.range-row {
  display: flex;
  align-items: center;
  gap: 12rpx;
  margin-top: 18rpx;
}
.range-input {
  flex: 1;
  height: 76rpx;
  padding: 0 20rpx;
  border-radius: 16rpx;
  background: var(--m-surface-subtle, #f2f4f3);
  color: var(--m-ink, #111816);
  font-size: 25rpx;
}
.range-dash {
  color: var(--m-ink-muted, #7c8b86);
}
.sort-list {
  display: flex;
  flex-direction: column;
}
.sort-row {
  height: 82rpx;
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 26rpx;
  color: var(--m-ink-secondary, #4c5b56);
  border-bottom: 1px solid var(--m-border, #ecefed);
}
.sort-row:last-child {
  border-bottom: none;
}
.sort-row.is-active {
  color: var(--m-accent, #0e6f64);
  font-weight: 700;
}
.sort-check {
  font-weight: 700;
}
.sheet-actions {
  display: flex;
  gap: 14rpx;
  margin-top: 24rpx;
}
.sheet-reset {
  flex: 0.7;
  height: 80rpx;
  line-height: 80rpx;
  border-radius: 999rpx;
  background: var(--m-surface-subtle, #f2f4f3);
  color: var(--m-ink-secondary, #4c5b56);
  font-size: 26rpx;
  font-weight: 600;
  margin: 0;
}
.sheet-confirm {
  flex: 1.3;
  height: 80rpx;
  line-height: 80rpx;
  border-radius: 999rpx;
  background: var(--m-accent, #0e6f64);
  color: #ffffff;
  font-size: 26rpx;
  font-weight: 700;
  margin: 0;
}
.sheet-reset::after,
.sheet-confirm::after {
  border: none;
}
.active-strip {
  margin-top: 12rpx;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 6rpx;
}
.active-hint {
  font-size: 22rpx;
  color: var(--m-ink-muted, #7c8b86);
}
.active-reset {
  font-size: 22rpx;
  font-weight: 600;
  color: var(--m-accent, #0e6f64);
}
.feed-wrap {
  padding: 12rpx 30rpx 0;
}
</style>
