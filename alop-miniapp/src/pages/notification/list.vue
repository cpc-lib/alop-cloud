<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listNotifications, markNotificationRead } from '@/api/notification'

const items = ref<any[]>([])
const errorMessage = ref('')

async function fetchList() {
  errorMessage.value = ''
  try {
    const res = await listNotifications()
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '获取消息失败'
  }
}

async function readItem(id: number) {
  try {
    await markNotificationRead(id)
    fetchList()
  } catch (err: any) {
    errorMessage.value = err?.message || '标记已读失败'
  }
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="page">
    <view class="title">站内消息通知</view>
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="items.length === 0" class="empty">暂无站内消息</view>
    <view v-for="n in items" :key="n.notificationId" class="card">
      <view class="card-title">{{ n.ruleCode || n.category }} · {{ n.status }}</view>
      <view class="meta">单号: {{ n.messageNo }} · 业务: {{ n.businessType }} #{{ n.businessId }}</view>
      <view class="meta">时间: {{ n.createdAt }}</view>
      <button v-if="n.status !== 'READ'" class="read-btn" @click="readItem(n.notificationId)">标记已读</button>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.title { font-size: 34rpx; font-weight: 600; margin-bottom: 20rpx; }
.card { background: #fff; border: 1px solid #eee; border-radius: 12rpx; padding: 18rpx; margin-bottom: 12rpx; }
.card-title { font-size: 28rpx; font-weight: 600; }
.meta { font-size: 24rpx; color: #666; margin-top: 6rpx; }
.read-btn { margin-top: 12rpx; background: #f0f5ff; color: #1677ff; font-size: 24rpx; border-radius: 8rpx; }
.empty { color: #999; font-size: 26rpx; text-align: center; padding: 40rpx 0; }
.error { color: #cf1322; font-size: 24rpx; margin-bottom: 12rpx; }
</style>
