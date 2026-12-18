<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listInvoices } from '@/api/invoice'

const items = ref<any[]>([])
const errorMessage = ref('')

async function fetchList() {
  errorMessage.value = ''
  try {
    const res = await listInvoices()
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '获取发票列表失败'
  }
}

function goApply() {
  uni.navigateTo({ url: '/pages/invoice/apply' })
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="page">
    <view class="header">
      <view class="title">我的电子发票</view>
      <button class="btn" @click="goApply">申请开票</button>
    </view>
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="items.length === 0" class="empty">暂无发票记录</view>
    <view v-for="inv in items" :key="inv.invoiceId" class="card">
      <view class="card-title">{{ inv.invoiceNo }} · {{ inv.status }}</view>
      <view class="meta">类型: {{ inv.invoiceType }} ({{ inv.blueOrRed }}) · 金额: ¥{{ inv.amount }} · 税额: ¥{{ inv.taxAmount }}</view>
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
