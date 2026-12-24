<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { createReservation } from '@/api/reservation'

const HOLD_PRESETS = [
  { minutes: '1440', label: '24 小时' },
  { minutes: '2880', label: '48 小时' },
  { minutes: '4320', label: '72 小时' }
]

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
  <view class="m-page">
    <view class="m-head-row">
      <view>
        <view class="m-page-title">提交房源排期预订</view>
        <view class="m-page-sub">系统将按 [起租日, 退租日) 区间执行防超卖冲突锁校验</view>
      </view>
    </view>

    <view class="m-callout">
      锁房期间其他客户无法抢占同一房源及互斥子房间档期，请在锁定时效内完成合同签署。
    </view>

    <view class="m-card m-form">
      <view class="m-field">
        <text class="m-label">房源单元 ID</text>
        <input v-model="resourceUnitId" class="m-input" placeholder="输入 resourceUnitId" />
      </view>
      <view class="m-field">
        <text class="m-label">报价版本 ID</text>
        <input v-model="quotationVersionId" class="m-input" placeholder="quotationVersionId" />
      </view>
      <view class="m-field">
        <text class="m-label">租赁方案 ID</text>
        <input v-model="offeringId" class="m-input" placeholder="offeringId" />
      </view>
      <view class="m-field">
        <text class="m-label">意向报价金额 (CNY)</text>
        <input v-model="quotedPrice" class="m-input" placeholder="例如 5000" />
      </view>
      <view class="m-field">
        <text class="m-label">起租时间 (ISO)</text>
        <input v-model="startTime" class="m-input" placeholder="开始时间 ISO" />
      </view>
      <view class="m-field">
        <text class="m-label">到期时间 (ISO)</text>
        <input v-model="endTime" class="m-input" placeholder="结束时间 ISO" />
      </view>
      <view class="m-field">
        <text class="m-label">档期锁定时长</text>
        <view class="m-chip-row">
          <view
            v-for="p in HOLD_PRESETS"
            :key="p.minutes"
            class="m-chip"
            :class="{ 'is-active': holdMinutes === p.minutes }"
            @click="holdMinutes = p.minutes"
          >
            {{ p.label }}
          </view>
        </view>
      </view>

      <view v-if="errorMessage" class="m-error" style="margin-bottom: 0">{{ errorMessage }}</view>

      <button class="m-btn-primary" :disabled="loading" @click="submit">
        {{ loading ? '锁定档期中...' : '确认预订锁定' }}
      </button>
    </view>
  </view>
</template>
