<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listBills } from '@/api/billing'

const items = ref<any[]>([])
const errorMessage = ref('')

async function fetchList() {
  errorMessage.value = ''
  try {
    const res = await listBills()
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '获取账单失败'
  }
}

function goDetail(id: number) {
  uni.navigateTo({ url: `/pages/bill/detail?id=${id}` })
}

function goPay(b: any) {
  uni.navigateTo({ url: `/pages/payment/cashier?billId=${b.billId}&amount=${b.payableAmount}` })
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="page">
    <view class="title">我的账单</view>
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="items.length === 0" class="empty">暂无账单</view>
    <view v-for="b in items" :key="b.billId" class="card">
      <view class="card-title" @click="goDetail(b.billId)">{{ b.billNo }} · {{ b.status }}</view>
      <view class="meta" @click="goDetail(b.billId)">应付: ¥{{ b.payableAmount }} · 到期日: {{ b.dueDate }}</view>
      <button v-if="b.status !== 'PAID' && b.status !== 'CLOSED'" class="pay-btn" @click="goPay(b)">
        立即支付
      </button>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.title { font-size: 34rpx; font-weight: 600; margin-bottom: 20rpx; }
.card { background: #fff; border: 1px solid #eee; border-radius: 12rpx; padding: 18rpx; margin-bottom: 12rpx; }
.card-title { font-size: 28rpx; font-weight: 600; }
.meta { font-size: 24rpx; color: #666; margin-top: 6rpx; }
.pay-btn { margin-top: 12rpx; background: #1677ff; color: #fff; font-size: 24rpx; border-radius: 8rpx; }
.empty { color: #999; font-size: 26rpx; text-align: center; padding: 40rpx 0; }
.error { color: #cf1322; font-size: 24rpx; margin-bottom: 12rpx; }
</style>
