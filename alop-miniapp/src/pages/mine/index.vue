<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listAgreements } from '@/api/agreement'
import { logout } from '@/api/auth'
import { listBills } from '@/api/billing'
import { listInvoices } from '@/api/invoice'
import { getProfile } from '@/api/profile'
import { useAuthStore } from '@/store/auth'
import { isLoggedIn, requireLogin } from '@/utils/authGuard'
import { refreshMessageTabBadge, syncMessageTabBadge } from '@/utils/tabBadge'

const loggedIn = ref(false)
const profile = ref<any>(null)
const bills = ref<any[]>([])
const agreements = ref<any[]>([])
const invoices = ref<any[]>([])
const authStore = useAuthStore()

const totalDue = computed(() =>
  bills.value
    .filter((b) => b.status !== 'PAID' && b.status !== 'CLOSED')
    .reduce((sum, b) => sum + (Number(b.payableAmount) || 0), 0)
)

const totalDeposit = computed(() =>
  agreements.value
    .filter((a) => a.status !== 'TERMINATED' && a.status !== 'CLOSED' && a.status !== 'CANCELLED')
    .reduce((sum, a) => sum + (Number(a.depositAmount) || 0), 0)
)

const assetGroup = [
  { label: '我的钱包', sub: '押金与缴费总览', icon: '/static/icons/wallet.png', url: '/pages/wallet/index' },
  { label: '我的电子合同', sub: '在线签约与条款', icon: '/static/icons/contract.png', url: '/pages/agreement/list' },
  { label: '账单与缴费', sub: '租金、物业与水电', icon: '/static/icons/bill.png', url: '/pages/bill/list' },
  { label: '电子发票', sub: '查看与申请开票', icon: '/static/icons/invoice.png', url: '/pages/invoice/list' }
]

const livingGroup = [
  { label: '我的看房预约', sub: '线下带看日程', icon: '/static/icons/calendar.png', url: '/pages/viewing/list' },
  { label: '我的预订记录', sub: '已锁定房源', icon: '/static/icons/key.png', url: '/pages/reservation/list' },
  { label: '物业报修工单', sub: '设施维修与服务', icon: '/static/icons/wrench.png', url: '/pages/workorder/list' },
  { label: '师傅接单工作台', sub: '抢单池、打卡与完工', icon: '/static/icons/wrench.png', url: '/pages/workorder/technician' },
  { label: '我的购房进度', sub: '认购与交付进展', icon: '/static/icons/home.png', url: '/pages/sales/list' },
  { label: '交接单查询', sub: '入住与退租查验', icon: '/static/icons/shield.png', url: '/pages/handover/detail' }
]

const accountGroup = [
  { label: '个人资料设置', sub: '姓名、手机与收票邮箱', icon: '/static/icons/user.png', url: '/pages/mine/profile' }
]

function goTo(url: string) {
  if (!requireLogin(url)) return
  uni.navigateTo({ url })
}

function goLogin() {
  uni.navigateTo({ url: '/pages/login/index' })
}

onShow(async () => {
  loggedIn.value = isLoggedIn()
  if (!loggedIn.value) {
    profile.value = null
    bills.value = []
    agreements.value = []
    invoices.value = []
    syncMessageTabBadge(0)
    return
  }
  void refreshMessageTabBadge()
  const [prof, billList, agreeList, invList] = await Promise.all([
    getProfile().catch(() => null),
    listBills().catch(() => []),
    listAgreements().catch(() => []),
    listInvoices().catch(() => [])
  ])
  profile.value = prof
  bills.value = Array.isArray(billList) ? billList : []
  agreements.value = Array.isArray(agreeList) ? agreeList : []
  invoices.value = Array.isArray(invList) ? invList : []
})

async function handleLogout() {
  try {
    await logout().catch(() => null)
  } finally {
    authStore.logout()
    uni.removeStorageSync('alop_tenant_id')
    loggedIn.value = false
    profile.value = null
    bills.value = []
    agreements.value = []
    invoices.value = []
    syncMessageTabBadge(0)
    uni.showToast({ title: '已退出登录', icon: 'none' })
  }
}
</script>

<template>
  <view class="mine-page">
    <!-- Soft Atmospheric Profile Header -->
    <view class="profile-hero">
      <view class="profile-row" @click="!loggedIn && goLogin()">
        <view class="avatar-ring">
          <view class="avatar-inner">
            {{ (profile?.displayName || profile?.username || 'A').slice(0, 1).toUpperCase() }}
          </view>
        </view>
        <view class="profile-copy">
          <view class="profile-name">
            {{ loggedIn ? (profile?.displayName || profile?.username || '品质住户') : '登录 / 注册' }}
          </view>
          <view class="profile-sub">
            {{ loggedIn ? (profile?.phone || profile?.email || 'ALOP 品质租住会员') : '登录后解锁电子签约、钱包与发票服务' }}
          </view>
        </view>
        <view v-if="!loggedIn" class="go-login-pill">登录</view>
      </view>
    </view>

    <view class="mine-body">
      <!-- Floating 3-Stat Asset Strip -->
      <view class="asset-card">
        <view class="asset-col" @click="goTo('/pages/wallet/index')">
          <text class="asset-num">{{ loggedIn ? `¥${totalDue.toFixed(0)}` : '—' }}</text>
          <text class="asset-label">待缴账单</text>
        </view>
        <view class="asset-col" @click="goTo('/pages/wallet/index')">
          <text class="asset-num">{{ loggedIn ? `¥${totalDeposit.toFixed(0)}` : '—' }}</text>
          <text class="asset-label">在押保证金</text>
        </view>
        <view class="asset-col" @click="goTo('/pages/invoice/list')">
          <text class="asset-num">{{ loggedIn ? invoices.length : '—' }}</text>
          <text class="asset-label">电子发票</text>
        </view>
      </view>

      <!-- Group 1: Assets & Billing -->
      <view class="group-label">资产与账单</view>
      <view class="group-card">
        <view v-for="m in assetGroup" :key="m.url" class="row-item" @click="goTo(m.url)">
          <view class="row-icon-well">
            <image class="row-icon" :src="m.icon" mode="aspectFit" />
          </view>
          <view class="row-copy">
            <text class="row-title">{{ m.label }}</text>
            <text class="row-sub">{{ m.sub }}</text>
          </view>
          <image class="row-chevron" src="/static/icons/chevron.png" mode="aspectFit" />
        </view>
      </view>

      <!-- Group 2: Living Services -->
      <view class="group-label">租住与服务</view>
      <view class="group-card">
        <view v-for="m in livingGroup" :key="m.url" class="row-item" @click="goTo(m.url)">
          <view class="row-icon-well">
            <image class="row-icon" :src="m.icon" mode="aspectFit" />
          </view>
          <view class="row-copy">
            <text class="row-title">{{ m.label }}</text>
            <text class="row-sub">{{ m.sub }}</text>
          </view>
          <image class="row-chevron" src="/static/icons/chevron.png" mode="aspectFit" />
        </view>
      </view>

      <!-- Group 3: Account -->
      <view class="group-card" style="margin-top: 20rpx">
        <view v-for="m in accountGroup" :key="m.url" class="row-item" @click="goTo(m.url)">
          <view class="row-icon-well">
            <image class="row-icon" :src="m.icon" mode="aspectFit" />
          </view>
          <view class="row-copy">
            <text class="row-title">{{ m.label }}</text>
            <text class="row-sub">{{ m.sub }}</text>
          </view>
          <image class="row-chevron" src="/static/icons/chevron.png" mode="aspectFit" />
        </view>
      </view>

      <button v-if="loggedIn" class="logout-pill" @click="handleLogout">退出当前账号</button>
    </view>
  </view>
</template>

<style scoped>
.mine-page {
  min-height: 100vh;
  background: var(--m-bg, #f6f7f6);
  padding-bottom: calc(72rpx + env(safe-area-inset-bottom));
}
.profile-hero {
  background: linear-gradient(160deg, #0d1d1b 0%, #11433c 62%, #0e6f64 100%);
  padding: calc(56rpx + env(safe-area-inset-top)) 32rpx 82rpx;
  color: #ffffff;
}
.profile-row {
  display: flex;
  align-items: center;
  gap: 22rpx;
}
.avatar-ring {
  width: 104rpx;
  height: 104rpx;
  border-radius: 999rpx;
  padding: 5rpx;
  background: rgba(255, 255, 255, 0.24);
  flex-shrink: 0;
}
.avatar-inner {
  width: 100%;
  height: 100%;
  border-radius: 999rpx;
  background: rgba(255, 255, 255, 0.94);
  color: #0e6f64;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 40rpx;
  font-weight: 800;
}
.profile-copy {
  flex: 1;
  min-width: 0;
}
.profile-name {
  font-size: 38rpx;
  font-weight: 700;
  letter-spacing: -0.6rpx;
}
.profile-sub {
  margin-top: 8rpx;
  font-size: 23rpx;
  color: rgba(255, 255, 255, 0.8);
}
.go-login-pill {
  padding: 12rpx 28rpx;
  border-radius: 999rpx;
  background: #ffffff;
  color: #0e6f64;
  font-size: 24rpx;
  font-weight: 700;
  flex-shrink: 0;
}
.mine-body {
  padding: 0 30rpx;
}
.asset-card {
  margin-top: -46rpx;
  margin-bottom: 28rpx;
  background: var(--m-surface, #ffffff);
  border-radius: 28rpx;
  padding: 28rpx 12rpx;
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  box-shadow: var(--m-shadow-float, 0 16rpx 40rpx rgba(17, 24, 22, 0.1));
}
.asset-col {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8rpx;
  border-right: 1px solid var(--m-border, #ecefed);
}
.asset-col:last-child {
  border-right: none;
}
.asset-num {
  font-size: 34rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  font-variant-numeric: tabular-nums;
}
.asset-label {
  font-size: 22rpx;
  color: var(--m-ink-muted, #7c8b86);
}
.group-label {
  font-size: 24rpx;
  font-weight: 700;
  color: var(--m-ink-muted, #7c8b86);
  margin: 24rpx 0 12rpx 12rpx;
}
.group-card {
  background: var(--m-surface, #ffffff);
  border-radius: 28rpx;
  overflow: hidden;
  box-shadow: var(--m-shadow-card);
}
.row-item {
  display: flex;
  align-items: center;
  gap: 20rpx;
  padding: 24rpx 24rpx;
  border-bottom: 1px solid var(--m-border, #ecefed);
}
.row-item:last-child {
  border-bottom: none;
}
.row-icon-well {
  width: 72rpx;
  height: 72rpx;
  border-radius: 22rpx;
  background: var(--m-accent-soft, #e9f4f2);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.row-icon {
  width: 36rpx;
  height: 36rpx;
}
.row-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4rpx;
}
.row-title {
  font-size: 28rpx;
  font-weight: 600;
  color: var(--m-ink, #111816);
}
.row-sub {
  font-size: 22rpx;
  color: var(--m-ink-muted, #7c8b86);
}
.row-chevron {
  width: 28rpx;
  height: 28rpx;
  flex-shrink: 0;
}
.logout-pill {
  margin-top: 32rpx;
  height: 90rpx;
  line-height: 90rpx;
  border-radius: 999rpx;
  background: var(--m-surface, #ffffff);
  color: var(--m-danger, #dc2626);
  font-size: 28rpx;
  font-weight: 600;
  box-shadow: var(--m-shadow-card);
}
.logout-pill::after {
  border: none;
}
</style>
