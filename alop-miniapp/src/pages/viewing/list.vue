<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listViewings } from '@/api/viewing'
import AlopProgressBar, { type ProgressStep } from '@/components/AlopProgressBar.vue'

const STATUS_LABEL: Record<string, string> = {
  BOOKED: '已预约',
  SCHEDULED: '已预约',
  PENDING: '待确认',
  CONFIRMED: '已确认带看',
  COMPLETED: '已完成带看',
  CANCELLED: '已取消',
  NO_SHOW: '未到场'
}

const INTENTION_LABEL: Record<string, string> = {
  HIGH: '高意向',
  MEDIUM: '中等意向',
  LOW: '初步了解'
}

const items = ref<any[]>([])
const errorMessage = ref('')

function formatDateTime(val?: string) {
  if (!val) return '-'
  const s = String(val).replace('T', ' ').replace('Z', '')
  return s.length >= 16 ? s.slice(0, 16) : s
}

function buildViewingSteps(status: string): ProgressStep[] {
  const cancelled = status === 'CANCELLED' || status === 'NO_SHOW'
  const completed = status === 'COMPLETED'
  return [
    { key: 'booked', label: '已预约', state: 'done' },
    {
      key: 'completed',
      label: cancelled ? '已取消' : '完成带看',
      state: cancelled ? 'error' : completed ? 'done' : 'active'
    },
    {
      key: 'reserve',
      label: '发起预订',
      state: completed ? 'active' : 'pending',
      url: '/pages/reservation/create'
    }
  ]
}

async function fetchList() {
  errorMessage.value = ''
  try {
    const res = await listViewings()
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '获取看房记录失败'
  }
}

function goCreate() {
  uni.navigateTo({ url: '/pages/viewing/create' })
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="page">
    <view class="header">
      <view class="title">我的看房预约</view>
      <button class="btn" @click="goCreate">新增预约</button>
    </view>
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="items.length === 0" class="empty">暂无看房记录，点击右上角即可在线预约</view>
    <view v-for="v in items" :key="v.viewingId ?? v.viewingNo" class="card">
      <view class="card-top">
        <text class="card-title">{{ v.viewingNo }}</text>
        <text class="status-pill">{{ STATUS_LABEL[v.status] || v.status }}</text>
      </view>
      <view class="meta">
        预约时间 {{ formatDateTime(v.appointmentTime) }} · 意向 {{ INTENTION_LABEL[v.intentionLevel] || v.intentionLevel || '待评估' }}
      </view>
      <view class="progress-wrap">
        <AlopProgressBar title="看房推进进度" :steps="buildViewingSteps(v.status)" />
      </view>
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
.empty { color: var(--m-ink-muted, #627069); font-size: 26rpx; text-align: center; padding: 48rpx 0; }
.error { color: var(--m-danger, #b91c1c); font-size: 24rpx; margin-bottom: 12rpx; }
</style>
