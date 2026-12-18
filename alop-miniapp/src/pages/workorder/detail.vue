<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getWorkOrder } from '@/api/workorder'

const detail = ref<any>(null)
const errorMessage = ref('')

onLoad(async (query) => {
  if (!query?.id) return
  try {
    detail.value = await getWorkOrder(String(query.id))
  } catch (err: any) {
    errorMessage.value = err?.message || '获取工单详情失败'
  }
})
</script>

<template>
  <view class="page">
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="detail" class="card">
      <view class="title">{{ detail.workOrderNo }} · {{ detail.status }}</view>
      <view class="row">工单类型: {{ detail.workOrderType }}</view>
      <view class="row">优先级: {{ detail.priority }}</view>
      <view class="row">房源 ID: {{ detail.resourceUnitId ?? '-' }}</view>
      <view class="row">问题描述: {{ detail.description || '-' }}</view>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.card { background: #fff; border: 1px solid #eee; border-radius: 12rpx; padding: 22rpx; }
.title { font-size: 32rpx; font-weight: 600; margin-bottom: 12rpx; }
.row { font-size: 26rpx; color: #333; line-height: 1.7; }
.error { color: #cf1322; font-size: 24rpx; }
</style>
