<script setup lang="ts">
import { ref } from 'vue'
import { applyInvoice } from '@/api/invoice'

const invoiceType = ref('VAT_NORMAL')
const title = ref('')
const allocationId = ref('1')
const requestedAmount = ref('')
const loading = ref(false)
const errorMessage = ref('')

async function submit() {
  if (!title.value.trim() || !requestedAmount.value.trim()) {
    errorMessage.value = '请输入发票抬头与申请金额'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    await applyInvoice({
      invoiceType: invoiceType.value,
      title: title.value.trim(),
      requestedAmount: Number(requestedAmount.value),
      items: [
        {
          allocationId: Number(allocationId.value || 1),
          amount: Number(requestedAmount.value)
        }
      ]
    })
    uni.showToast({ title: '开票申请已提交', icon: 'success' })
    uni.navigateTo({ url: '/pages/invoice/list' })
  } catch (err: any) {
    errorMessage.value = err?.message || '申请开票失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <view class="page">
    <view class="title">提交开票申请</view>
    <view class="form">
      <input v-model="invoiceType" class="input" placeholder="发票类型 VAT_NORMAL / VAT_SPECIAL" />
      <input v-model="title" class="input" placeholder="发票抬头名称" />
      <input v-model="allocationId" class="input" placeholder="关联核销明细 ID (allocationId)" />
      <input v-model="requestedAmount" class="input" placeholder="开票金额" />
      <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
      <button class="btn" :disabled="loading" @click="submit">{{ loading ? '提交中...' : '提交开票申请' }}</button>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.title { font-size: 34rpx; font-weight: 600; margin-bottom: 20rpx; }
.form { display: flex; flex-direction: column; gap: 14rpx; }
.input { border: 1px solid #d9d9d9; border-radius: 10rpx; padding: 14rpx; background: #fff; font-size: 26rpx; }
.btn { background: #1677ff; color: #fff; border-radius: 10rpx; font-size: 28rpx; }
.error { color: #cf1322; font-size: 24rpx; }
</style>
