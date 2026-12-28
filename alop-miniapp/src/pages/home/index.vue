<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listAgreements } from '@/api/agreement'
import { me } from '@/api/auth'
import { listBills } from '@/api/billing'
import { listNotifications } from '@/api/notification'
import { listReservations } from '@/api/reservation'
import { listResources } from '@/api/resource'
import { listViewings } from '@/api/viewing'
import AlopProgressBar, { type ProgressStep } from '@/components/AlopProgressBar.vue'
import PropertyCard from '@/components/PropertyCard.vue'
import { isLoggedIn, requireLogin } from '@/utils/authGuard'
import { syncMessageTabBadge } from '@/utils/tabBadge'
import {
  getSavedCity,
  getSavedUserLocation,
  type CitySelection,
  type UserLocation
} from '@/utils/userLocation'

const loggedIn = ref(false)
const userLocation = ref<UserLocation | null>(null)
const selectedCity = ref<CitySelection | null>(null)
const profile = ref<any>(null)
const resources = ref<any[]>([])
const bills = ref<any[]>([])
const viewings = ref<any[]>([])
const reservations = ref<any[]>([])
const agreements = ref<any[]>([])
const unreadCount = ref(0)
const activeCategory = ref('')
const errorMessage = ref('')

const STATUS_LABEL: Record<string, string> = {
  AVAILABLE: '随时入住',
  OCCUPIED: '租期中',
  HELD: '已锁定',
  CONFIRMED: '已确认',
  CONVERTED: '已签约',
  DRAFT: '草稿',
  APPROVING: '审批中',
  PENDING_APPROVAL: '待审批',
  SIGNED: '已签署',
  EFFECTIVE: '履约中',
  ACTIVE: '履约中',
  CLOSED: '已结清',
  ISSUED: '待缴费',
  UNPAID: '待支付',
  PARTIALLY_PAID: '部分已缴',
  OVERDUE: '已逾期',
  PAID: '已缴费'
}

const CATEGORIES = [
  { code: '', label: '全部精选' },
  { code: 'APARTMENT_UNIT', label: '品质公寓' },
  { code: 'OFFICE_UNIT', label: '办公空间' },
  { code: 'RETAIL_SHOP', label: '临街商铺' },
  { code: 'PARKING_SPACE', label: '充电车位' }
]

const serviceDock = [
  { label: '找好房', icon: '/static/icons/building.png', url: '/pages/resource/list', tab: true, requiresAuth: false },
  { label: '我的钱包', icon: '/static/icons/wallet.png', url: '/pages/wallet/index', tab: false, requiresAuth: true },
  { label: '电子合同', icon: '/static/icons/contract.png', url: '/pages/agreement/list', tab: false, requiresAuth: true },
  { label: '电子发票', icon: '/static/icons/invoice.png', url: '/pages/invoice/list', tab: false, requiresAuth: true },
  { label: '账单缴费', icon: '/static/icons/bill.png', url: '/pages/bill/list', tab: false, requiresAuth: true },
  { label: '预约看房', icon: '/static/icons/calendar.png', url: '/pages/viewing/list', tab: false, requiresAuth: true },
  { label: '我的预订', icon: '/static/icons/key.png', url: '/pages/reservation/list', tab: false, requiresAuth: true },
  { label: '物业报修', icon: '/static/icons/wrench.png', url: '/pages/workorder/list', tab: false, requiresAuth: true }
]

function labelStatus(val?: string, fallback = '待处理') {
  if (!val) return fallback
  return STATUS_LABEL[val] || val
}

const visibleResources = computed(() => {
  if (!activeCategory.value) return resources.value
  return resources.value.filter((r: any) => r.resourceType === activeCategory.value)
})

const unpaidBills = computed(() =>
  bills.value.filter((b: any) => b.status !== 'PAID' && b.status !== 'CLOSED')
)

const journeySteps = computed<ProgressStep[]>(() => {
  const hasResources = resources.value.length > 0
  const hasViewing = viewings.value.length > 0
  const activeResv = reservations.value.find((r: any) => r.status !== 'CANCELLED' && r.status !== 'EXPIRED')
  const latestAgree = agreements.value[0]
  const agreeStatus = latestAgree?.status || ''
  const isEffective = agreeStatus === 'EFFECTIVE' || agreeStatus === 'CLOSED'
  const isSigned = agreeStatus === 'SIGNED' || isEffective

  return [
    {
      key: 'browse',
      label: '选房源',
      desc: hasResources ? `${resources.value.length}套在租` : '浏览房源',
      state: hasResources ? 'done' : 'active',
      url: '/pages/resource/list',
      tab: true
    },
    {
      key: 'viewing',
      label: '约带看',
      desc: hasViewing ? `${viewings.value.length}条预约` : '待预约',
      state: hasViewing ? 'done' : hasResources ? 'active' : 'pending',
      url: '/pages/viewing/list'
    },
    {
      key: 'reservation',
      label: '锁档期',
      desc: activeResv ? labelStatus(activeResv.status, '已预订') : '待锁房',
      state:
        isSigned || activeResv?.status === 'CONFIRMED' || activeResv?.status === 'CONVERTED'
          ? 'done'
          : activeResv || hasViewing
            ? 'active'
            : 'pending',
      url: '/pages/reservation/list'
    },
    {
      key: 'sign',
      label: '签合同',
      desc: agreeStatus ? labelStatus(agreeStatus, '待签约') : '待签约',
      state: isSigned ? 'done' : latestAgree ? 'active' : 'pending',
      url: '/pages/agreement/list'
    },
    {
      key: 'live',
      label: '入住履约',
      desc: isEffective ? labelStatus(agreeStatus, '履约中') : '账单服务',
      state: isEffective ? 'done' : isSigned ? 'active' : 'pending',
      url: '/pages/bill/list'
    }
  ]
})

async function loadDashboard() {
  errorMessage.value = ''
  loggedIn.value = isLoggedIn()
  userLocation.value = getSavedUserLocation()
  selectedCity.value = getSavedCity()
  try {
    const queryParams: Record<string, any> = { pageNo: 1, pageSize: 12 }
    if (selectedCity.value) queryParams.city = selectedCity.value.code
    if (userLocation.value) {
      queryParams.userLat = userLocation.value.latitude
      queryParams.userLng = userLocation.value.longitude
      queryParams.locationAddress = userLocation.value.label
    }
    const resList = await listResources(queryParams).catch(() => [])
    resources.value = Array.isArray(resList) ? resList : []

    if (!loggedIn.value) {
      profile.value = null
      bills.value = []
      viewings.value = []
      reservations.value = []
      agreements.value = []
      unreadCount.value = 0
      syncMessageTabBadge(0)
      return
    }

    const [meRes, billList, notifyList, viewingList, resvList, agreeList] = await Promise.all([
      me().catch(() => null),
      listBills().catch(() => []),
      listNotifications().catch(() => []),
      listViewings().catch(() => []),
      listReservations().catch(() => []),
      listAgreements().catch(() => [])
    ])
    profile.value = meRes
    bills.value = Array.isArray(billList) ? billList.slice(0, 5) : []
    viewings.value = Array.isArray(viewingList) ? viewingList : []
    reservations.value = Array.isArray(resvList) ? resvList : []
    agreements.value = Array.isArray(agreeList) ? agreeList : []
    const notices = Array.isArray(notifyList) ? notifyList : []
    unreadCount.value = notices.filter((n: any) => n.status !== 'READ').length
    syncMessageTabBadge(unreadCount.value)
  } catch (err: any) {
    errorMessage.value = err?.message || '首页加载失败'
  }
}

function go(item: { url: string; tab: boolean; requiresAuth?: boolean }) {
  if (item.requiresAuth && !requireLogin(item.url)) return
  if (item.tab) {
    uni.switchTab({ url: item.url })
  } else {
    uni.navigateTo({ url: item.url })
  }
}

function goSearch(preset?: Record<string, unknown>) {
  if (preset) {
    uni.setStorageSync('alop_browse_preset', preset)
  }
  uni.switchTab({ url: '/pages/resource/list' })
}

function goLogin() {
  uni.navigateTo({ url: '/pages/login/index' })
}

function openResource(id: number | string) {
  uni.navigateTo({ url: `/pages/resource/detail?id=${id}` })
}

function openBill(id: number | string) {
  if (!requireLogin(`/pages/bill/detail?id=${id}`)) return
  uni.navigateTo({ url: `/pages/bill/detail?id=${id}` })
}

function formatDate(val?: string) {
  if (!val) return '-'
  const s = String(val)
  return s.length >= 10 ? s.slice(0, 10) : s
}

function goMapSearch() {
  uni.navigateTo({ url: '/pages/resource/map' })
}

function goPay(b: any) {
  const subject = encodeURIComponent(`账单支付 - ${b.billNo || b.billId}`)
  const url = `/pages/payment/cashier?billId=${b.billId}&amount=${b.payableAmount}&subject=${subject}`
  if (!requireLogin(url)) return
  uni.navigateTo({ url })
}

onShow(() => {
  loadDashboard()
})
</script>

<template>
  <view class="home-page">
    <!-- Full-Bleed Architectural Editorial Hero -->
    <view class="hero">
      <image class="hero-bg" src="/static/images/miniapp-hero-loft.jpg" mode="aspectFill" />
      <view class="hero-scrim" />

      <view class="hero-top">
        <view class="brand-lockup">
          <view class="brand-loc-pill" @click="goSearch({ openCity: true })">
            <text class="brand-loc-text">{{ selectedCity ? selectedCity.name : '全部城市' }} ▾</text>
          </view>
          <view class="brand-loc-pill" @click="goSearch({ openLocation: true })">
            <image class="hero-pin-ico" src="/static/icons/pin-white.png" mode="aspectFit" />
            <text class="brand-loc-text">{{ userLocation ? userLocation.label : '设置位置' }} ▾</text>
          </view>
        </view>
        <view v-if="loggedIn" class="user-pill" @click="go({ url: '/pages/mine/index', tab: true })">
          <text class="user-pill-text">{{ profile?.displayName || profile?.username || '我的' }}</text>
          <text v-if="unreadCount > 0" class="unread-dot">{{ unreadCount }}</text>
        </view>
        <button v-else class="login-glass-pill" @click="goLogin">
          <text class="login-glass-text">立即登录</text>
        </button>
      </view>

      <view class="hero-headline-wrap">
        <view class="hero-headline">找到理想的城市居所</view>
        <view class="hero-sub">ALOP 品质租住生活 · 精选公寓、办公与商铺直签</view>
      </view>
    </view>

    <!-- Floating Search Pill overlapping Hero bottom edge -->
    <view class="search-float" @click="goSearch()">
      <image class="search-icon" src="/static/icons/search.png" mode="aspectFit" />
      <text class="search-placeholder">搜索公寓、办公空间、商铺或商圈...</text>
      <view class="search-btn">找房</view>
    </view>

    <view class="body-wrap">
      <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>

      <!-- Modern 4x2 Vector Icon Service Dock -->
      <view class="dock-card">
        <view class="dock-grid">
          <view
            v-for="item in serviceDock"
            :key="item.url"
            class="dock-item"
            @click="go(item)"
          >
            <view class="dock-icon-well">
              <image class="dock-icon" :src="item.icon" mode="aspectFit" />
            </view>
            <text class="dock-label">{{ item.label }}</text>
          </view>
        </view>
      </view>

      <!-- Authenticated User Journey Progress -->
      <AlopProgressBar
        v-if="loggedIn"
        title="我的租住签约推进进度"
        subtitle="点击阶段节点直达对应服务"
        :steps="journeySteps"
      />

      <!-- Logged-in Due Bills Quick Card -->
      <view v-if="loggedIn && unpaidBills.length > 0" class="due-card">
        <view class="due-left">
          <text class="due-eyebrow">近期有 {{ unpaidBills.length }} 笔待缴账单</text>
          <text class="due-num">¥{{ unpaidBills[0].payableAmount }}</text>
          <text class="due-sub">到期日 {{ formatDate(unpaidBills[0].dueDate) }}</text>
        </view>
        <button class="m-btn-sm" @click="goPay(unpaidBills[0])">立即缴费</button>
      </view>

      <!-- Quick Search Presets (Map Search / Distance Range / Orientation) -->
      <view class="quick-filter-row">
        <view class="qf-chip qf-chip-accent" @click="goMapSearch()">地图找房</view>
        <view class="qf-chip" @click="goSearch({ maxDistanceMeters: '500', defaultLandmark: '静安寺' })">500m 近地铁</view>
        <view class="qf-chip" @click="goSearch({ minDistanceMeters: '1000', maxDistanceMeters: '2000', defaultLandmark: '静安寺' })">1km - 2km</view>
        <view class="qf-chip" @click="goSearch({ orientation: 'SOUTH' })">朝南阳光房</view>
      </view>

      <!-- Section Head + Live Category Filter Pills -->
      <view class="section-head">
        <view>
          <text class="section-title">为你精选</text>
        </view>
        <text class="section-more" @click="goSearch()">全部房源 ›</text>
      </view>

      <scroll-view scroll-x class="cat-scroll" :show-scrollbar="false">
        <view class="cat-row">
          <view
            v-for="cat in CATEGORIES"
            :key="cat.code || 'ALL'"
            class="cat-pill"
            :class="{ 'is-active': activeCategory === cat.code }"
            @click="activeCategory = cat.code"
          >
            {{ cat.label }}
          </view>
        </view>
      </scroll-view>

      <!-- Editorial Property Showcase Feed -->
      <view v-if="visibleResources.length === 0" class="m-empty">
        该分类暂无在租房源，切换其他分类看看吧
      </view>
      <PropertyCard
        v-for="r in visibleResources"
        :key="r.resourceUnitId"
        :item="r"
        @select="openResource"
      />

      <!-- Authenticated Bills Overview -->
      <template v-if="loggedIn && bills.length > 0">
        <view class="section-head">
          <text class="section-title">近期账单</text>
          <text class="section-more" @click="go({ url: '/pages/bill/list', tab: false, requiresAuth: true })">
            全部账单 ›
          </text>
        </view>
        <view v-for="b in bills" :key="b.billId" class="m-card bill-item" @click="openBill(b.billId)">
          <view class="m-card-top" style="margin-bottom: 10rpx">
            <text class="m-card-title">{{ b.billNo }}</text>
            <text class="m-badge">{{ labelStatus(b.status, '待缴费') }}</text>
          </view>
          <view class="bill-foot">
            <text class="m-amount" style="font-size: 34rpx">¥{{ b.payableAmount }}</text>
            <text class="m-kv-label">到期日 {{ formatDate(b.dueDate) }}</text>
          </view>
        </view>
      </template>
    </view>
  </view>
</template>

<style scoped>
.home-page {
  min-height: 100vh;
  background: var(--m-bg, #f6f7f6);
  padding-bottom: calc(64rpx + env(safe-area-inset-bottom));
}
.hero {
  position: relative;
  width: 100%;
  height: 472rpx;
  overflow: hidden;
  background: #10201d;
}
.hero-bg {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
}
.hero-scrim {
  position: absolute;
  inset: 0;
  background: linear-gradient(
    180deg,
    rgba(12, 22, 20, 0.42) 0%,
    rgba(12, 22, 20, 0.16) 44%,
    rgba(12, 22, 20, 0.72) 100%
  );
}
.hero-top {
  position: relative;
  z-index: 2;
  padding: calc(34rpx + env(safe-area-inset-top)) 32rpx 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.brand-lockup {
  display: flex;
  align-items: center;
  gap: 12rpx;
}
.brand-dot {
  width: 48rpx;
  height: 48rpx;
  line-height: 48rpx;
  text-align: center;
  border-radius: 14rpx;
  background: rgba(255, 255, 255, 0.94);
  color: #0e6f64;
  font-size: 26rpx;
  font-weight: 800;
}
.brand-text {
  font-size: 29rpx;
  font-weight: 700;
  color: #ffffff;
  letter-spacing: -0.4rpx;
}
.brand-loc-pill {
  height: 54rpx;
  padding: 0 20rpx;
  border-radius: 999rpx;
  background: rgba(255, 255, 255, 0.18);
  backdrop-filter: blur(12px);
  display: inline-flex;
  align-items: center;
  gap: 8rpx;
}
.hero-pin-ico {
  width: 24rpx;
  height: 24rpx;
}
.brand-loc-text {
  font-size: 24rpx;
  font-weight: 600;
  color: #ffffff;
}
.login-glass-pill,
.user-pill {
  height: 62rpx;
  line-height: 62rpx;
  padding: 0 24rpx;
  margin: 0;
  border-radius: 999rpx;
  background: rgba(255, 255, 255, 0.2);
  backdrop-filter: blur(14px);
  border: 1px solid rgba(255, 255, 255, 0.3);
  display: flex;
  align-items: center;
  gap: 8rpx;
}
.login-glass-pill::after {
  border: none;
}
.login-glass-text,
.user-pill-text {
  font-size: 24rpx;
  font-weight: 600;
  color: #ffffff;
}
.unread-dot {
  min-width: 30rpx;
  height: 30rpx;
  line-height: 30rpx;
  text-align: center;
  padding: 0 8rpx;
  border-radius: 999rpx;
  background: #ef4444;
  color: #ffffff;
  font-size: 19rpx;
  font-weight: 700;
}
.hero-headline-wrap {
  position: absolute;
  z-index: 2;
  left: 32rpx;
  right: 32rpx;
  bottom: 84rpx;
}
.hero-headline {
  font-size: 48rpx;
  font-weight: 700;
  color: #ffffff;
  letter-spacing: -1rpx;
  line-height: 1.2;
}
.hero-sub {
  margin-top: 10rpx;
  font-size: 24rpx;
  color: rgba(255, 255, 255, 0.86);
}
.search-float {
  position: relative;
  z-index: 5;
  margin: -48rpx 30rpx 26rpx;
  height: 98rpx;
  padding: 0 14rpx 0 28rpx;
  border-radius: 999rpx;
  background: var(--m-surface, #ffffff);
  box-shadow: var(--m-shadow-float, 0 16rpx 40rpx rgba(17, 24, 22, 0.11));
  display: flex;
  align-items: center;
  gap: 14rpx;
}
.search-icon {
  width: 34rpx;
  height: 34rpx;
  flex-shrink: 0;
}
.search-placeholder {
  flex: 1;
  font-size: 26rpx;
  color: var(--m-ink-muted, #7c8b86);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.search-btn {
  height: 70rpx;
  line-height: 70rpx;
  padding: 0 28rpx;
  border-radius: 999rpx;
  background: var(--m-accent, #0e6f64);
  color: #ffffff;
  font-size: 24rpx;
  font-weight: 600;
  flex-shrink: 0;
}
.body-wrap {
  padding: 0 30rpx;
}
.dock-card {
  background: var(--m-surface, #ffffff);
  border-radius: 30rpx;
  padding: 28rpx 16rpx 24rpx;
  margin-bottom: 24rpx;
  box-shadow: var(--m-shadow-card, 0 10rpx 36rpx rgba(17, 24, 22, 0.055));
}
.dock-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  row-gap: 26rpx;
  column-gap: 8rpx;
}
.dock-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10rpx;
}
.dock-icon-well {
  width: 84rpx;
  height: 84rpx;
  border-radius: 26rpx;
  background: var(--m-accent-soft, #e9f4f2);
  display: flex;
  align-items: center;
  justify-content: center;
}
.dock-icon {
  width: 42rpx;
  height: 42rpx;
}
.dock-label {
  font-size: 23rpx;
  font-weight: 600;
  color: var(--m-ink, #111816);
}
.due-card {
  background: var(--m-surface, #ffffff);
  border-radius: 26rpx;
  padding: 24rpx 26rpx;
  margin-bottom: 24rpx;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  box-shadow: var(--m-shadow-card);
}
.due-left {
  display: flex;
  flex-direction: column;
  gap: 4rpx;
}
.due-eyebrow {
  font-size: 22rpx;
  font-weight: 600;
  color: var(--m-warn, #b45309);
}
.due-num {
  font-size: 38rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  font-variant-numeric: tabular-nums;
}
.due-sub {
  font-size: 21rpx;
  color: var(--m-ink-muted, #7c8b86);
}
.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin: 12rpx 0 18rpx;
}
.section-title {
  font-size: 34rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  letter-spacing: -0.6rpx;
}
.section-more {
  font-size: 24rpx;
  font-weight: 600;
  color: var(--m-ink-muted, #7c8b86);
}
.cat-scroll {
  width: 100%;
  white-space: nowrap;
  margin-bottom: 24rpx;
}
.quick-filter-row {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 10rpx;
  margin-bottom: 24rpx;
}
.qf-chip {
  height: 66rpx;
  line-height: 66rpx;
  text-align: center;
  border-radius: 18rpx;
  background: var(--m-surface, #ffffff);
  color: var(--m-accent, #0e6f64);
  font-size: 21rpx;
  font-weight: 700;
  white-space: nowrap;
  box-shadow: 0 4rpx 14rpx rgba(17, 24, 22, 0.045);
}
.qf-chip-accent {
  background: var(--m-accent, #0e6f64);
  color: #ffffff;
}
.cat-row {
  display: inline-flex;
  gap: 14rpx;
  padding-bottom: 4rpx;
}
.cat-pill {
  height: 68rpx;
  line-height: 68rpx;
  padding: 0 28rpx;
  border-radius: 999rpx;
  background: var(--m-surface, #ffffff);
  color: var(--m-ink-secondary, #4c5b56);
  font-size: 24rpx;
  font-weight: 600;
  box-shadow: 0 4rpx 16rpx rgba(17, 24, 22, 0.04);
}
.cat-pill.is-active {
  background: var(--m-ink, #111816);
  color: var(--m-surface, #ffffff);
}
.bill-foot {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
}
</style>
