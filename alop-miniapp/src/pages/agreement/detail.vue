<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getAgreement } from '@/api/agreement'

const agreementId = ref('')
const detail = ref<any>(null)
const errorMessage = ref('')

async function loadDetail(id: string) {
  errorMessage.value = ''
  try {
    detail.value = await getAgreement(id)
  } catch (err: any) {
    errorMessage.value = err?.message || '获取合同详情失败'
  }
}

function goSign() {
  const version = detail.value?.version ?? 0
  uni.navigateTo({ url: `/pages/agreement/sign?id=${agreementId.value}&version=${version}` })
}

function goHandover() {
  uni.navigateTo({ url: `/pages/handover/detail?id=${agreementId.value}` })
}

onLoad((query) => {
  if (query?.id) {
    agreementId.value = String(query.id)
    loadDetail(agreementId.value)
  }
})
</script>

<template>
  <view class="page">
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="detail" class="card">
      <view class="title">{{ detail.agreementNo }} · {{ detail.status }}</view>
      <view class="row">类型: {{ detail.agreementType }} · 版本: v{{ detail.version ?? 0 }}</view>
      <view class="row">总额: ¥{{ detail.totalAmount ?? '-' }} · 押金: ¥{{ detail.depositAmount ?? '-' }}</view>
      <view class="row">开始: {{ detail.startTime }} · 结束: {{ detail.endTime }}</view>
      <view class="actions">
        <button class="btn primary" @click="goSign">在线签署</button>
        <button class="btn secondary" @click="goHandover">查看交接单</button>
      </view>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.card { background: #fff; border: 1px solid #eee; border-radius: 12rpx; padding: 22rpx; }
.title { font-size: 32rpx; font-weight: 600; margin-bottom: 14rpx; }
.row { font-size: 26rpx; color: #333; line-height: 1.7; }
.actions { display: flex; gap: 14rpx; margin-top: 20rpx; }
.btn { flex: 1; font-size: 26rpx; border-radius: 10rpx; }
.primary { background: #1677ff; color: #fff; }
.secondary { background: #f0f5ff; color: #1677ff; }
.error { color: #cf1322; font-size: 24rpx; margin-bottom: 12rpx; }
</style>
