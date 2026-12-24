<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listViewings } from '@/api/viewing'
import AlopProgressBar, { type ProgressStep } from '@/components/AlopProgressBar.vue'

const items = ref<any[]>([])
const errorMessage = ref('')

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
        <text class="status-pill">{{ v.status }}</text>
      </view>
      <view class="meta">预约时间 {{ v.appointmentTime || '-' }} · 意向 {{ v.intentionLevel || '-' }}</view>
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
.card-title { font-size: 29rpx; font-weight: 700; color: var(--m-ink, #141b18); }
.status-pill {
  font-size: 20rpx;
  font-weight: 600;
  color: var(--m-accent, #0f766e);
  background: var(--m-accent-soft, #e6f5f3);
  padding: 4rpx 12rpx;
  border-radius: 8rpx;
}
.meta { font-size: 24rpx; color: var(--m-ink-secondary, #4a5952); margin-top: 8rpx; }
.progress-wrap { margin-top: 16rpx; }
.empty { color: var(--m-ink-muted, #627069); font-size: 26rpx; text-align: center; padding: 48rpx 0; }
.error { color: var(--m-danger, #b91c1c); font-size: 24rpx; margin-bottom: 12rpx; }
</style>
