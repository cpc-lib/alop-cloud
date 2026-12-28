<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listReservations, cancelReservation } from '@/api/reservation'
import AlopProgressBar, { type ProgressStep } from '@/components/AlopProgressBar.vue'

const STATUS_LABEL: Record<string, string> = {
  HELD: '已锁定档期',
  CONFIRMED: '已确认排期',
  CONVERTED: '已转为合同',
  CANCELLED: '已取消',
  EXPIRED: '已过期释放'
}

const items = ref<any[]>([])
const errorMessage = ref('')

function formatDateTime(val?: string) {
  if (!val) return '-'
  const s = String(val).replace('T', ' ').replace('Z', '')
  return s.length >= 16 ? s.slice(0, 16) : s
}

function buildReservationSteps(status: string): ProgressStep[] {
  const closedBad = status === 'CANCELLED' || status === 'EXPIRED'
  const confirmed = status === 'CONFIRMED' || status === 'CONVERTED'
  const converted = status === 'CONVERTED'
  return [
    { key: 'held', label: '档期锁定', desc: '已锁房', state: 'done' },
    {
      key: 'confirmed',
      label: closedBad ? '已失效/取消' : '排期确认',
      desc: closedBad ? (STATUS_LABEL[status] || status) : (confirmed ? '已确认' : '待确认'),
      state: closedBad ? 'error' : confirmed ? 'done' : 'active'
    },
    {
      key: 'converted',
      label: '转为合同',
      desc: converted ? '已签约' : '待转签',
      state: converted ? 'done' : confirmed ? 'active' : 'pending',
      url: '/pages/agreement/list'
    }
  ]
}

async function fetchList() {
  errorMessage.value = ''
  try {
    const res = await listReservations()
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '获取预订失败'
  }
}

async function handleCancel(item: any) {
  try {
    await cancelReservation(item.id ?? item.reservationId, { version: item.version ?? 0, reason: '用户主动取消' })
    uni.showToast({ title: '已取消预订', icon: 'success' })
    fetchList()
  } catch (err: any) {
    errorMessage.value = err?.message || '取消失败'
  }
}

function goCreate() {
  uni.navigateTo({ url: '/pages/reservation/create' })
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="page">
    <view class="header">
      <view class="title">我的预订</view>
      <button class="btn" @click="goCreate">新建预订</button>
    </view>
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="items.length === 0" class="empty">暂无预订记录，选定房源后可锁定专属档期</view>
    <view v-for="r in items" :key="r.id ?? r.reservationId" class="card">
      <view class="card-top">
        <text class="card-title">{{ r.reservationNo }}</text>
        <text class="status-pill">{{ STATUS_LABEL[r.status] || r.status }}</text>
      </view>
      <view class="meta">保留截止 {{ formatDateTime(r.expireAt) }}</view>
      <view class="progress-wrap">
        <AlopProgressBar title="预订锁房进度" :steps="buildReservationSteps(r.status)" />
      </view>
      <button v-if="r.status === 'HELD' || r.status === 'CONFIRMED'" class="cancel-btn" @click="handleCancel(r)">
        取消预订
      </button>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx 28rpx 48rpx; }
.header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 22rpx; }
.title { font-size: 36rpx; font-weight: 700; color: var(--m-ink, #141b18); }
.btn {
  background: var(--m-accent, #0f766e);
  color: #ffffff;
  font-size: 24rpx;
  font-weight: 600;
  border-radius: 12rpx;
  padding: 0 24rpx;
  height: 64rpx;
  line-height: 64rpx;
  margin: 0;
  white-space: nowrap;
  flex-shrink: 0;
}
.btn::after { border: none; }
.card {
  background: var(--m-surface, #ffffff);
  border: 1px solid var(--m-border, #dfe4e1);
  border-radius: 20rpx;
  padding: 22rpx;
  margin-bottom: 16rpx;
}
.card-top { display: flex; justify-content: space-between; align-items: center; gap: 12rpx; }
.card-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 28rpx;
  font-weight: 700;
  color: var(--m-ink, #141b18);
}
.status-pill {
  font-size: 20rpx;
  font-weight: 600;
  color: var(--m-accent, #0f766e);
  background: var(--m-accent-soft, #e6f5f3);
  padding: 4rpx 12rpx;
  border-radius: 8rpx;
  white-space: nowrap;
  flex-shrink: 0;
}
.meta { font-size: 24rpx; color: var(--m-ink-secondary, #4a5952); margin-top: 8rpx; }
.progress-wrap { margin-top: 16rpx; }
.cancel-btn {
  margin-top: 14rpx;
  background: var(--m-danger-soft, #fef2f2);
  color: var(--m-danger, #b91c1c);
  border: 1px solid #fecaca;
  font-size: 24rpx;
  font-weight: 600;
  border-radius: 12rpx;
}
.cancel-btn::after { border: none; }
.empty { color: var(--m-ink-muted, #627069); font-size: 26rpx; text-align: center; padding: 48rpx 0; }
.error { color: var(--m-danger, #b91c1c); font-size: 24rpx; margin-bottom: 12rpx; }
</style>
