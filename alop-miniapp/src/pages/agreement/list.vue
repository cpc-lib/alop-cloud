<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listAgreements } from '@/api/agreement'

const items = ref<any[]>([])
const errorMessage = ref('')

async function fetchList() {
  errorMessage.value = ''
  try {
    const res = await listAgreements()
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '获取合同列表失败'
  }
}

function goDetail(id: number) {
  uni.navigateTo({ url: `/pages/agreement/detail?id=${id}` })
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="page">
    <view class="title">我的合同</view>
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="items.length === 0" class="empty">暂无合同记录</view>
    <view v-for="a in items" :key="a.agreementId" class="card" @click="goDetail(a.agreementId)">
      <view class="card-title">{{ a.agreementNo }} · {{ a.status }}</view>
      <view class="meta">类型: {{ a.agreementType }} · 金额: ¥{{ a.totalAmount ?? '-' }} {{ a.currency || 'CNY' }}</view>
      <view class="meta">租期: {{ a.startTime }} ~ {{ a.endTime }}</view>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.title { font-size: 34rpx; font-weight: 600; margin-bottom: 20rpx; }
.card { background: #fff; border: 1px solid #eee; border-radius: 12rpx; padding: 18rpx; margin-bottom: 12rpx; }
.card-title { font-size: 28rpx; font-weight: 600; }
.meta { font-size: 24rpx; color: #666; margin-top: 6rpx; }
.empty { color: #999; font-size: 26rpx; text-align: center; padding: 40rpx 0; }
.error { color: #cf1322; font-size: 24rpx; margin-bottom: 12rpx; }
</style>
