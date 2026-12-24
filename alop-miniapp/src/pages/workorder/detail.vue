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
  <view class="m-page">
    <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>

    <view v-if="detail" class="m-card">
      <view class="m-card-top">
        <text class="m-card-title">{{ detail.workOrderNo }}</text>
        <text class="m-badge">{{ detail.status }}</text>
      </view>
      <view class="m-kv-list">
        <view class="m-kv-row">
          <text class="m-kv-label">工单类型</text>
          <text class="m-kv-val">{{ detail.workOrderType }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">紧急程度</text>
          <text class="m-kv-val">{{ detail.priority }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">关联房源 ID</text>
          <text class="m-kv-val">{{ detail.resourceUnitId ?? '-' }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">问题描述</text>
          <text class="m-kv-val">{{ detail.description || '-' }}</text>
        </view>
      </view>
    </view>

    <view v-else-if="!errorMessage" class="m-empty">正在加载工单详情...</view>
  </view>
</template>
