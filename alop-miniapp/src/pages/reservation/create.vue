<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { createReservation } from '@/api/reservation'

const resourceUnitId = ref('')
const quotationVersionId = ref('1')
const offeringId = ref('1')
const quotedPrice = ref('5000')
const startTime = ref('')
const endTime = ref('')
const holdMinutes = ref('1440')
const loading = ref(false)
const errorMessage = ref('')

onLoad((query) => {
  if (query?.resourceUnitId) resourceUnitId.value = String(query.resourceUnitId)
  if (query?.quotationVersionId) quotationVersionId.value = String(query.quotationVersionId)
  if (!startTime.value) startTime.value = new Date(Date.now() + 86400_000).toISOString()
  if (!endTime.value) endTime.value = new Date(Date.now() + 31 * 86400_000).toISOString()
})

async function submit() {
  if (!resourceUnitId.value.trim()) {
    errorMessage.value = '请输入房源 ID'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    await createReservation({
      quotationVersionId: Number(quotationVersionId.value || 1),
      holdMinutes: Number(holdMinutes.value || 1440),
      items: [
        {
          resourceUnitId: Number(resourceUnitId.value),
          offeringId: Number(offeringId.value || 1),
          startTime: startTime.value,
          endTime: endTime.value,
          quotedPrice: Number(quotedPrice.value || 0),
          conflictPeerResourceIds: []
        }
      ]
    })
    uni.showToast({ title: '预订成功', icon: 'success' })
    uni.navigateTo({ url: '/pages/reservation/list' })
  } catch (err: any) {
    errorMessage.value = err?.message || '预订提交失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <view class="page">
    <view class="title">提交资源预订</view>
    <view class="form">
      <input v-model="resourceUnitId" class="input" placeholder="房源 ID (resourceUnitId)" />
      <input v-model="quotationVersionId" class="input" placeholder="报价版本 ID (quotationVersionId)" />
      <input v-model="offeringId" class="input" placeholder="商品/租赁方案 ID (offeringId)" />
      <input v-model="quotedPrice" class="input" placeholder="报价金额" />
      <input v-model="startTime" class="input" placeholder="开始时间 ISO" />
      <input v-model="endTime" class="input" placeholder="结束时间 ISO" />
      <input v-model="holdMinutes" class="input" placeholder="锁定时长(分钟)" />
      <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
      <button class="btn" :disabled="loading" @click="submit">{{ loading ? '提交中...' : '确认预订锁定' }}</button>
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
