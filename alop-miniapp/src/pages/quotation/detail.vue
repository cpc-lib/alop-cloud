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
  <view class="page">
    <view class="search">
      <input v-model="quotationId" class="input" placeholder="输入报价单 ID" />
      <button class="btn" @click="loadQuotation">查询报价</button>
    </view>
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="detail" class="card">
      <view class="title">{{ detail.quotationNo }} · {{ detail.status }}</view>
      <view class="row">当前版本号: {{ detail.currentVersionNo }} (版本ID: {{ detail.quotationVersionId ?? '-' }})</view>
      <view class="row">币种: {{ detail.currency || 'CNY' }}</view>
      <view class="row">总金额: ¥{{ detail.totalAmount ?? '-' }} · 保证金: ¥{{ detail.depositAmount ?? '-' }}</view>
      <button class="btn primary" @click="goReserve">按此报价去预订</button>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.search { display: flex; gap: 12rpx; margin-bottom: 20rpx; }
.input { flex: 1; border: 1px solid #d9d9d9; border-radius: 10rpx; padding: 14rpx; background: #fff; font-size: 26rpx; }
.btn { background: #1677ff; color: #fff; border-radius: 10rpx; font-size: 26rpx; }
.primary { margin-top: 20rpx; }
.card { background: #fff; border: 1px solid #eee; border-radius: 12rpx; padding: 20rpx; }
.title { font-size: 32rpx; font-weight: 600; margin-bottom: 12rpx; }
.row { font-size: 26rpx; color: #333; line-height: 1.7; }
.error { color: #cf1322; font-size: 24rpx; margin-bottom: 12rpx; }
</style>
