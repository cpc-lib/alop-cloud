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
  <view class="m-page">
    <view class="m-head-row">
      <view>
        <view class="m-page-title">电子合同签署</view>
        <view class="m-page-sub">签署完成后将冻结合同不可变快照并正式占档</view>
      </view>
    </view>

    <view class="m-callout m-callout-warn">
      电子签署一经完成，核心条款将进入不可变快照保护；后续调整须通过正式变更协议办理。
    </view>

    <view class="m-card m-form">
      <view class="m-kv-list">
        <view class="m-kv-row">
          <text class="m-kv-label">合同编号</text>
          <text class="m-kv-val">{{ detail?.agreementNo || `#${agreementId}` }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">当前状态</text>
          <text class="m-badge">{{ detail?.status || '-' }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">合同版本</text>
          <text class="m-kv-val">v{{ version }}</text>
        </view>
      </view>

      <view v-if="errorMessage" class="m-error" style="margin-bottom: 0">{{ errorMessage }}</view>

      <button class="m-btn-primary" :disabled="loading" @click="handleSign">
        {{ loading ? '电子签章处理中...' : '确认电子签署' }}
      </button>
    </view>
  </view>
</template>
