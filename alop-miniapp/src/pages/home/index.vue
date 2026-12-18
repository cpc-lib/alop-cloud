<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { me } from '@/api/auth'
import { listResources } from '@/api/resource'
import { listBills } from '@/api/billing'
import { listNotifications } from '@/api/notification'

const profile = ref<any>(null)
const resources = ref<any[]>([])
const bills = ref<any[]>([])
const unreadCount = ref(0)
const errorMessage = ref('')

const navEntries = [
  { label: '全部房源', url: '/pages/resource/list', tab: true },
  { label: '预约看房', url: '/pages/viewing/list', tab: false },
  { label: '我的预订', url: '/pages/reservation/list', tab: false },
  { label: '我的合同', url: '/pages/agreement/list', tab: false },
  { label: '待办账单', url: '/pages/bill/list', tab: false },
  { label: '开票申请', url: '/pages/invoice/list', tab: false },
  { label: '报修工单', url: '/pages/workorder/list', tab: false },
  { label: '个人中心', url: '/pages/mine/index', tab: true }
]

async function loadDashboard() {
  errorMessage.value = ''
  try {
    const [meRes, resList, billList, notifyList] = await Promise.all([
      me().catch(() => null),
      listResources({ pageNo: 1, pageSize: 5 }).catch(() => []),
      listBills().catch(() => []),
      listNotifications().catch(() => [])
    ])
    profile.value = meRes
    resources.value = Array.isArray(resList) ? resList.slice(0, 5) : []
    bills.value = Array.isArray(billList) ? billList.slice(0, 5) : []
    const notices = Array.isArray(notifyList) ? notifyList : []
    unreadCount.value = notices.filter((n: any) => n.status !== 'READ').length
  } catch (err: any) {
    errorMessage.value = err?.message || '首页加载失败'
  }
}

function go(item: { url: string; tab: boolean }) {
  if (item.tab) {
    uni.switchTab({ url: item.url })
  } else {
    uni.navigateTo({ url: item.url })
  }
}

function openResource(id: number) {
  uni.navigateTo({ url: `/pages/resource/detail?id=${id}` })
}

function openBill(id: number) {
  uni.navigateTo({ url: `/pages/bill/detail?id=${id}` })
}

onShow(() => {
  loadDashboard()
})
</script>

<template>
  <view class="page">
    <view class="header">
      <view class="title">ALOP 租户服务门户</view>
      <view class="sub">
        {{ profile ? `当前用户 #${profile.userId || '-'} · 未读消息 ${unreadCount} 条` : '请先登录查看您的租户与账单概览' }}
      </view>
    </view>

    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>

    <view class="grid">
      <button v-for="entry in navEntries" :key="entry.url" class="grid-btn" @click="go(entry)">
        {{ entry.label }}
      </button>
    </view>

    <view class="section-title">可租房源推荐 ({{ resources.length }})</view>
    <view v-if="resources.length === 0" class="empty">暂无可租房源</view>
    <view v-for="r in resources" :key="r.resourceUnitId" class="card" @click="openResource(r.resourceUnitId)">
      <view class="card-title">{{ r.resourceName }} ({{ r.resourceCode }})</view>
      <view class="card-meta">{{ r.resourceType }} · {{ r.area ?? '-' }}㎡ · {{ r.saleStatus }}</view>
    </view>

    <view class="section-title">近期账单 ({{ bills.length }})</view>
    <view v-if="bills.length === 0" class="empty">暂无待办账单</view>
    <view v-for="b in bills" :key="b.billId" class="card" @click="openBill(b.billId)">
      <view class="card-title">{{ b.billNo }}</view>
      <view class="card-meta">应付: ¥{{ b.payableAmount }} · 到期 {{ b.dueDate }} · {{ b.status }}</view>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.header { margin-bottom: 24rpx; }
.title { font-size: 36rpx; font-weight: 600; }
.sub { color: #666; font-size: 24rpx; margin-top: 8rpx; }
.grid { display: flex; flex-wrap: wrap; gap: 12rpx; margin-bottom: 24rpx; }
.grid-btn { flex: 1 1 28%; font-size: 26rpx; padding: 12rpx; background: #f0f5ff; color: #1677ff; border-radius: 10rpx; }
.section-title { font-size: 30rpx; font-weight: 600; margin: 20rpx 0 12rpx; }
.card { background: #fff; border: 1px solid #eee; border-radius: 12rpx; padding: 20rpx; margin-bottom: 12rpx; }
.card-title { font-size: 28rpx; font-weight: 500; }
.card-meta { font-size: 24rpx; color: #666; margin-top: 6rpx; }
.empty { color: #999; font-size: 26rpx; padding: 12rpx 0; }
.error { color: #cf1322; font-size: 24rpx; margin-bottom: 16rpx; }
</style>
