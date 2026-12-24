<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { createViewing } from '@/api/viewing'

const INTENTION_OPTIONS = [
  { code: 'HIGH', label: '高意向 (HIGH)' },
  { code: 'MEDIUM', label: '中等 (MEDIUM)' },
  { code: 'LOW', label: '初步了解 (LOW)' }
]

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
  <view class="m-page">
    <view class="m-head-row">
      <view>
        <view class="m-page-title">预约线下看房</view>
        <view class="m-page-sub">专属招商顾问将在约定时间安排现场带看</view>
      </view>
    </view>

    <view class="m-card m-form">
      <view class="m-field">
        <text class="m-label">房源单元 ID</text>
        <input v-model="resourceUnitId" class="m-input" placeholder="多个房源 ID 用逗号分隔" />
      </view>

      <view class="m-field">
        <text class="m-label">期望带看时间 (ISO)</text>
        <input v-model="appointmentTime" class="m-input" placeholder="例如 2026-12-20T02:00:00Z" />
      </view>

      <view class="m-field">
        <text class="m-label">租住意向等级</text>
        <view class="m-chip-row">
          <view
            v-for="opt in INTENTION_OPTIONS"
            :key="opt.code"
            class="m-chip"
            :class="{ 'is-active': intentionLevel === opt.code }"
            @click="intentionLevel = opt.code"
          >
            {{ opt.label }}
          </view>
        </view>
      </view>

      <view v-if="errorMessage" class="m-error" style="margin-bottom: 0">{{ errorMessage }}</view>

      <button class="m-btn-primary" :disabled="loading" @click="submit">
        {{ loading ? '提交预约中...' : '提交看房预约' }}
      </button>
    </view>
  </view>
</template>
