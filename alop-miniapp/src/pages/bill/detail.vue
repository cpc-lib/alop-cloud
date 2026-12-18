<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getBill } from '@/api/billing'

const billId = ref('')
const detail = ref<any>(null)
const errorMessage = ref('')

async function loadDetail(id: string) {
  errorMessage.value = ''
  try {
    detail.value = await getBill(id)
  } catch (err: any) {
    errorMessage.value = err?.message || '获取账单详情失败'
  }
}

function goPay() {
  const amt = detail.value?.payableAmount ?? ''
  uni.navigateTo({ url: `/pages/payment/cashier?billId=${billId.value}&amount=${amt}` })
}

onLoad((query) => {
  if (query?.id) {
    billId.value = String(query.id)
    loadDetail(billId.value)
  }
})
</script>

<template>
  <view class="page">
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="detail" class="card">
      <view class="title">{{ detail.billNo }} · {{ detail.status }}</view>
      <view class="row">关联合同 ID: {{ detail.agreementId ?? '-' }}</view>
      <view class="row">应付金额: ¥{{ detail.payableAmount ?? '-' }} {{ detail.currency || 'CNY' }}</view>
      <view class="row">到期日期: {{ detail.dueDate || '-' }}</view>
      <button class="btn" @click="goPay">前往收银台支付</button>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.card { background: #fff; border: 1px solid #eee; border-radius: 12rpx; padding: 22rpx; }
.title { font-size: 32rpx; font-weight: 600; margin-bottom: 12rpx; }
.row { font-size: 26rpx; color: #333; line-height: 1.7; }
.btn { margin-top: 20rpx; background: #1677ff; color: #fff; border-radius: 10rpx; font-size: 28rpx; }
.error { color: #cf1322; font-size: 24rpx; margin-bottom: 12rpx; }
</style>
