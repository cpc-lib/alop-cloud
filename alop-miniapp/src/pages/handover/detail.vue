<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getHandover } from '@/api/agreement'

const handoverId = ref('')
const detail = ref<any>(null)
const errorMessage = ref('')

async function loadDetail() {
  if (!handoverId.value.trim()) return
  errorMessage.value = ''
  try {
    detail.value = await getHandover(handoverId.value.trim())
  } catch (err: any) {
    detail.value = null
    errorMessage.value = err?.message || '获取交接单失败'
  }
}

onLoad((query) => {
  if (query?.id) {
    handoverId.value = String(query.id)
    loadDetail()
  }
})
</script>

<template>
  <view class="page">
    <view class="search">
      <input v-model="handoverId" class="input" placeholder="输入交接单 ID" />
      <button class="btn" @click="loadDetail">查询</button>
    </view>
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="detail" class="card">
      <view class="title">{{ detail.handoverNo }} · {{ detail.status }}</view>
      <view class="row">关联合同 ID: {{ detail.agreementId }}</view>
      <view class="row">交接类型: {{ detail.handoverType }}</view>
      <view class="row">签字文件 ID: {{ detail.signedFileId ?? '-' }}</view>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.search { display: flex; gap: 12rpx; margin-bottom: 20rpx; }
.input { flex: 1; border: 1px solid #d9d9d9; border-radius: 10rpx; padding: 14rpx; background: #fff; font-size: 26rpx; }
.btn { background: #1677ff; color: #fff; border-radius: 10rpx; font-size: 26rpx; }
.card { background: #fff; border: 1px solid #eee; border-radius: 12rpx; padding: 20rpx; }
.title { font-size: 32rpx; font-weight: 600; margin-bottom: 10rpx; }
.row { font-size: 26rpx; color: #333; line-height: 1.7; }
.error { color: #cf1322; font-size: 24rpx; }
</style>
