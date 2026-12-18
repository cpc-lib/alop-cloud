<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listViewings } from '@/api/viewing'

const items = ref<any[]>([])
const errorMessage = ref('')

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
    <view v-if="items.length === 0" class="empty">暂无看房记录</view>
    <view v-for="v in items" :key="v.viewingId" class="card">
      <view class="card-title">{{ v.viewingNo }} · {{ v.status }}</view>
      <view class="meta">预约时间: {{ v.appointmentTime }} · 意向: {{ v.intentionLevel || '-' }}</view>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 20rpx; }
.title { font-size: 34rpx; font-weight: 600; }
.btn { background: #1677ff; color: #fff; font-size: 24rpx; border-radius: 8rpx; padding: 8rpx 20rpx; }
.card { background: #fff; border: 1px solid #eee; border-radius: 12rpx; padding: 18rpx; margin-bottom: 12rpx; }
.card-title { font-size: 28rpx; font-weight: 600; }
.meta { font-size: 24rpx; color: #666; margin-top: 6rpx; }
.empty { color: #999; font-size: 26rpx; text-align: center; padding: 40rpx 0; }
.error { color: #cf1322; font-size: 24rpx; margin-bottom: 12rpx; }
</style>
