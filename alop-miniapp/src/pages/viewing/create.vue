<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { createViewing } from '@/api/viewing'

const resourceUnitId = ref('')
const intentionLevel = ref('HIGH')
const appointmentTime = ref('')
const loading = ref(false)
const errorMessage = ref('')

onLoad((query) => {
  if (query?.resourceUnitId) {
    resourceUnitId.value = String(query.resourceUnitId)
  }
  if (!appointmentTime.value) {
    appointmentTime.value = new Date(Date.now() + 86400_000).toISOString()
  }
})

async function submit() {
  loading.value = true
  errorMessage.value = ''
  try {
    const ids = resourceUnitId.value
      .split(',')
      .map((s) => Number(s.trim()))
      .filter((n) => Number.isFinite(n) && n > 0)
    await createViewing({
      appointmentTime: appointmentTime.value || undefined,
      intentionLevel: intentionLevel.value || 'MEDIUM',
      resourceUnitIds: ids
    })
    uni.showToast({ title: '预约成功', icon: 'success' })
    uni.navigateTo({ url: '/pages/viewing/list' })
  } catch (err: any) {
    errorMessage.value = err?.message || '预约提交失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <view class="page">
    <view class="title">预约看房</view>
    <view class="form">
      <input v-model="resourceUnitId" class="input" placeholder="房源 ID（多个用逗号分隔）" />
      <input v-model="appointmentTime" class="input" placeholder="预约时间 ISO（如 2026-12-20T02:00:00Z）" />
      <input v-model="intentionLevel" class="input" placeholder="意向等级 HIGH/MEDIUM/LOW" />
      <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
      <button class="btn" :disabled="loading" @click="submit">{{ loading ? '提交中...' : '提交看房预约' }}</button>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.title { font-size: 34rpx; font-weight: 600; margin-bottom: 20rpx; }
.form { display: flex; flex-direction: column; gap: 16rpx; }
.input { border: 1px solid #d9d9d9; border-radius: 10rpx; padding: 16rpx; background: #fff; font-size: 26rpx; }
.btn { background: #1677ff; color: #fff; border-radius: 10rpx; font-size: 28rpx; }
.error { color: #cf1322; font-size: 24rpx; }
</style>
