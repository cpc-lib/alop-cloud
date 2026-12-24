<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getAgreement } from '@/api/agreement'
import AlopProgressBar, { type ProgressStep } from '@/components/AlopProgressBar.vue'

const agreementId = ref('')
const detail = ref<any>(null)
const errorMessage = ref('')

const agreementSteps = computed<ProgressStep[]>(() => {
  const status = String(detail.value?.status || 'DRAFT')
  const order = ['DRAFT', 'APPROVING', 'SIGNED', 'EFFECTIVE', 'CLOSED']
  const idx = order.indexOf(status)
  const endedAbnormal = status === 'TERMINATED' || status === 'EXPIRED'

  const stateAt = (stepIdx: number): ProgressStep['state'] => {
    if (endedAbnormal && stepIdx === 4) return 'error'
    if (idx < 0) return stepIdx === 0 ? 'active' : 'pending'
    if (stepIdx < idx) return 'done'
    if (stepIdx === idx) return status === 'CLOSED' ? 'done' : 'active'
    return 'pending'
  }

  return [
    { key: 'draft', label: '草稿', desc: 'DRAFT', state: stateAt(0) },
    { key: 'approving', label: '审批', desc: 'APPROVING', state: stateAt(1) },
    { key: 'signed', label: '已签署', desc: 'SIGNED', state: stateAt(2) },
    { key: 'effective', label: '履约中', desc: 'EFFECTIVE', state: stateAt(3) },
    { key: 'closed', label: endedAbnormal ? '到期/终止' : '已结清', desc: endedAbnormal ? status : 'CLOSED', state: stateAt(4) }
  ]
})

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

function goRefundDeposit() {
  uni.navigateTo({ url: `/pages/wallet/index?action=refund&agreementId=${agreementId.value}` })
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
      <view class="card-top">
        <text class="title">{{ detail.agreementNo }}</text>
        <text class="status-pill">{{ detail.status }}</text>
      </view>
      <AlopProgressBar title="合同签署与履约进度" :steps="agreementSteps" />
      <view class="info-grid">
        <view class="info-cell">
          <text class="info-key">合同类型</text>
          <text class="info-val">{{ detail.agreementType }} (v{{ detail.version ?? 0 }})</text>
        </view>
        <view class="info-cell">
          <text class="info-key">合同总额</text>
          <text class="info-val">¥{{ detail.totalAmount ?? '-' }}</text>
        </view>
        <view class="info-cell">
          <text class="info-key">履约押金</text>
          <text class="info-val">¥{{ detail.depositAmount ?? '-' }}</text>
        </view>
        <view class="info-cell">
          <text class="info-key">租期起止</text>
          <text class="info-val">{{ detail.startTime }} - {{ detail.endTime }}</text>
        </view>
      </view>
      <view class="actions">
        <button class="btn primary" @click="goSign">在线签署</button>
        <button class="btn secondary" @click="goHandover">查看交接单</button>
        <button class="btn secondary" @click="goRefundDeposit">申请退押金</button>
      </view>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx 28rpx 48rpx; }
.card {
  background: var(--m-surface, #ffffff);
  border: 1px solid var(--m-border, #dfe4e1);
  border-radius: 20rpx;
  padding: 24rpx;
}
.card-top { display: flex; justify-content: space-between; align-items: center; margin-bottom: 18rpx; }
.title { font-size: 34rpx; font-weight: 700; color: var(--m-ink, #141b18); }
.status-pill {
  font-size: 21rpx;
  font-weight: 600;
  color: var(--m-accent, #0f766e);
  background: var(--m-accent-soft, #e6f5f3);
  padding: 4rpx 14rpx;
  border-radius: 8rpx;
}
.info-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14rpx;
  margin-top: 12rpx;
}
.info-cell {
  background: var(--m-surface-subtle, #f7f9f8);
  border: 1px solid var(--m-border, #dfe4e1);
  border-radius: 14rpx;
  padding: 16rpx;
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}
.info-key { font-size: 21rpx; color: var(--m-ink-muted, #627069); }
.info-val { font-size: 25rpx; font-weight: 600; color: var(--m-ink, #141b18); }
.actions { display: flex; gap: 14rpx; margin-top: 24rpx; }
.btn { flex: 1; height: 80rpx; line-height: 80rpx; font-size: 27rpx; font-weight: 600; border-radius: 14rpx; }
.btn::after { border: none; }
.primary { background: var(--m-accent, #0f766e); color: #ffffff; }
.secondary { background: var(--m-accent-soft, #e6f5f3); color: var(--m-accent, #0f766e); }
.error { color: var(--m-danger, #b91c1c); font-size: 24rpx; margin-bottom: 12rpx; }
</style>
