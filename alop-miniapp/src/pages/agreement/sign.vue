<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getAgreement, signAgreement } from '@/api/agreement'

const agreementId = ref('')
const version = ref('0')
const detail = ref<any>(null)
const loading = ref(false)
const errorMessage = ref('')

onLoad(async (query) => {
  if (query?.id) agreementId.value = String(query.id)
  if (query?.version !== undefined) version.value = String(query.version)
  if (agreementId.value) {
    try {
      detail.value = await getAgreement(agreementId.value)
      if (detail.value?.version !== undefined) version.value = String(detail.value.version)
    } catch {
      // keep manual input editable
    }
  }
})

async function handleSign() {
  if (!agreementId.value.trim()) {
    errorMessage.value = '缺少合同 ID'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    await signAgreement(agreementId.value.trim(), {
      version: Number(version.value || 0),
      requestId: `sign-${Date.now()}`
    })
    uni.showToast({ title: '签署完成', icon: 'success' })
    uni.navigateTo({ url: `/pages/agreement/detail?id=${agreementId.value}` })
  } catch (err: any) {
    errorMessage.value = err?.message || '合同签署失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <view class="page">
    <view class="title">电子合同签署</view>
    <view class="card">
      <view class="row">合同编号: {{ detail?.agreementNo || `#${agreementId}` }}</view>
      <view class="row">当前状态: {{ detail?.status || '-' }}</view>
      <input v-model="version" class="input" placeholder="乐观锁版本号 version" />
      <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
      <button class="btn" :disabled="loading" @click="handleSign">{{ loading ? '签署中...' : '确认签署' }}</button>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.title { font-size: 34rpx; font-weight: 600; margin-bottom: 18rpx; }
.card { background: #fff; border: 1px solid #eee; border-radius: 12rpx; padding: 22rpx; display: flex; flex-direction: column; gap: 14rpx; }
.row { font-size: 26rpx; color: #333; }
.input { border: 1px solid #d9d9d9; border-radius: 10rpx; padding: 14rpx; font-size: 26rpx; }
.btn { background: #1677ff; color: #fff; border-radius: 10rpx; font-size: 28rpx; }
.error { color: #cf1322; font-size: 24rpx; }
</style>
