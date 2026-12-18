<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getPayment } from '@/api/payment'

const paymentNo = ref('')
const detail = ref<any>(null)
const errorMessage = ref('')

async function loadPayment() {
  if (!paymentNo.value.trim()) return
  errorMessage.value = ''
  try {
    detail.value = await getPayment(paymentNo.value.trim())
  } catch (err: any) {
    errorMessage.value = err?.message || '查询支付结果失败'
  }
}

function goApplyInvoice() {
  uni.navigateTo({ url: '/pages/invoice/apply' })
}

onLoad((query) => {
  if (query?.paymentNo) {
    paymentNo.value = String(query.paymentNo)
    loadPayment()
  }
})
</script>

<template>
  <view class="page">
    <view class="title">支付结果</view>
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="detail" class="card">
      <view class="row">支付单号: {{ detail.paymentNo }}</view>
      <view class="row">当前状态: {{ detail.status }}</view>
      <view class="row">支付金额: ¥{{ detail.amount ?? detail.expectedTotalAmount ?? '-' }}</view>
      <view class="actions">
        <button class="btn" @click="loadPayment">刷新状态</button>
        <button class="btn secondary" @click="goApplyInvoice">申请开票</button>
      </view>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.title { font-size: 34rpx; font-weight: 600; margin-bottom: 18rpx; }
.card { background: #fff; border: 1px solid #eee; border-radius: 12rpx; padding: 22rpx; }
.row { font-size: 26rpx; color: #333; line-height: 1.7; }
.actions { display: flex; gap: 12rpx; margin-top: 20rpx; }
.btn { flex: 1; background: #1677ff; color: #fff; border-radius: 10rpx; font-size: 26rpx; }
.secondary { background: #f0f5ff; color: #1677ff; }
.error { color: #cf1322; font-size: 24rpx; }
</style>
