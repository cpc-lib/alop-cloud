<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getQuotation } from '@/api/quotation'

const quotationId = ref('')
const detail = ref<any>(null)
const errorMessage = ref('')

async function loadQuotation() {
  if (!quotationId.value.trim()) return
  errorMessage.value = ''
  try {
    detail.value = await getQuotation(quotationId.value.trim())
  } catch (err: any) {
    detail.value = null
    errorMessage.value = err?.message || '获取报价详情失败'
  }
}

function goReserve() {
  const versionId = detail.value?.quotationVersionId ?? ''
  uni.navigateTo({ url: `/pages/reservation/create?quotationVersionId=${versionId}` })
}

onLoad((query) => {
  if (query?.id) {
    quotationId.value = String(query.id)
    loadQuotation()
  }
})
</script>

<template>
  <view class="m-page">
    <view class="m-card search-row">
      <input v-model="quotationId" class="m-input" style="flex: 1" placeholder="输入报价单 ID" />
      <button class="m-btn-sm" style="height: 84rpx; line-height: 84rpx" @click="loadQuotation">查询报价</button>
    </view>

    <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>

    <view v-if="detail" class="m-card">
      <view class="m-card-top">
        <text class="m-card-title">{{ detail.quotationNo }}</text>
        <text class="m-badge">{{ detail.status }}</text>
      </view>

      <view class="m-kv-list">
        <view class="m-kv-row">
          <text class="m-kv-label">当前版本号</text>
          <text class="m-kv-val">v{{ detail.currentVersionNo }} (ID: {{ detail.quotationVersionId ?? '-' }})</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">计价币种</text>
          <text class="m-kv-val">{{ detail.currency || 'CNY' }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">方案总金额</text>
          <text class="m-amount">¥{{ detail.totalAmount ?? '-' }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">保证金</text>
          <text class="m-kv-val">¥{{ detail.depositAmount ?? '-' }}</text>
        </view>
      </view>

      <view class="m-actions">
        <button class="m-btn-primary" @click="goReserve">按此报价去预订锁房</button>
      </view>
    </view>
    <view v-else-if="!errorMessage" class="m-empty">输入报价单编号即可查看方案明细</view>
  </view>
</template>

<style scoped>
.search-row {
  display: flex;
  align-items: center;
  gap: 14rpx;
  padding: 20rpx;
}
</style>
