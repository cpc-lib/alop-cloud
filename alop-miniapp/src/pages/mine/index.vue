<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { getProfile } from '@/api/profile'
import { logout } from '@/api/auth'
import { useAuthStore } from '@/store/auth'

const profile = ref<any>(null)
const authStore = useAuthStore()

const menus = [
  { label: '我的看房预约', url: '/pages/viewing/list' },
  { label: '我的预订记录', url: '/pages/reservation/list' },
  { label: '我的电子合同', url: '/pages/agreement/list' },
  { label: '我的账单与支付', url: '/pages/bill/list' },
  { label: '我的电子发票', url: '/pages/invoice/list' },
  { label: '我的报修工单', url: '/pages/workorder/list' },
  { label: '交接单查询', url: '/pages/handover/detail' },
  { label: '个人资料设置', url: '/pages/mine/profile' }
]

function goTo(url: string) {
  uni.navigateTo({ url })
}

onShow(async () => {
  try {
    profile.value = await getProfile()
  } catch {
    profile.value = null
  }
})

async function handleLogout() {
  try {
    await logout().catch(() => null)
  } finally {
    authStore.logout()
    uni.removeStorageSync('alop_tenant_id')
    uni.reLaunch({ url: '/pages/login/index' })
  }
}
</script>

<template>
  <view class="page">
    <view class="user-card">
      <view class="name">{{ profile?.displayName || profile?.username || '未登录访客' }}</view>
      <view class="sub">用户 ID: {{ profile?.userId ?? '-' }}</view>
    </view>

    <view class="menu-list">
      <view v-for="m in menus" :key="m.url" class="menu-item" @click="goTo(m.url)">
        {{ m.label }}
      </view>
    </view>

    <button class="logout-btn" @click="handleLogout">退出登录</button>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.user-card { background: #1677ff; color: #fff; border-radius: 14rpx; padding: 28rpx; margin-bottom: 24rpx; }
.name { font-size: 34rpx; font-weight: 600; }
.sub { font-size: 24rpx; opacity: 0.9; margin-top: 8rpx; }
.menu-list { background: #fff; border-radius: 12rpx; border: 1px solid #eee; overflow: hidden; }
.menu-item { padding: 24rpx; border-bottom: 1px solid #f2f2f2; font-size: 28rpx; }
.menu-item:last-child { border-bottom: none; }
.logout-btn { margin-top: 32rpx; background: #fff1f0; color: #cf1322; border-radius: 10rpx; font-size: 28rpx; }
</style>
