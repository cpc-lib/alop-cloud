<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listReservations, cancelReservation } from '@/api/reservation'

const items = ref<any[]>([])
const errorMessage = ref('')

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
    <view v-if="items.length === 0" class="empty">暂无预订记录</view>
    <view v-for="r in items" :key="r.id ?? r.reservationId" class="card">
      <view class="card-title">{{ r.reservationNo }} · {{ r.status }}</view>
      <view class="meta">版本: v{{ r.version ?? 0 }} · 过期时间: {{ r.expireAt || '-' }}</view>
      <button v-if="r.status === 'HELD' || r.status === 'CONFIRMED'" class="cancel-btn" @click="handleCancel(r)">
        取消预订
      </button>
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
.cancel-btn { margin-top: 12rpx; background: #fff1f0; color: #cf1322; font-size: 24rpx; border-radius: 8rpx; }
.empty { color: #999; font-size: 26rpx; text-align: center; padding: 40rpx 0; }
.error { color: #cf1322; font-size: 24rpx; margin-bottom: 12rpx; }
</style>
