<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listWorkOrders } from '@/api/workorder'

const items = ref<any[]>([])
const errorMessage = ref('')

async function fetchList() {
  errorMessage.value = ''
  try {
    const res = await listWorkOrders()
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '获取工单列表失败'
  }
}

function goCreate() {
  uni.navigateTo({ url: '/pages/workorder/create' })
}

function goDetail(id: number) {
  uni.navigateTo({ url: `/pages/workorder/detail?id=${id}` })
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="page">
    <view class="header">
      <view class="title">我的报修工单</view>
      <button class="btn" @click="goCreate">发起报修</button>
    </view>
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="items.length === 0" class="empty">暂无工单</view>
    <view v-for="w in items" :key="w.workOrderId" class="card" @click="goDetail(w.workOrderId)">
      <view class="card-title">{{ w.workOrderNo }} · {{ w.status }}</view>
      <view class="meta">类型: {{ w.workOrderType }} · 优先级: {{ w.priority }}</view>
      <view class="meta">{{ w.description || '-' }}</view>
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
