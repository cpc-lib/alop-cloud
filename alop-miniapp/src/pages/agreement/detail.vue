<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getAgreement } from '@/api/agreement'
import AlopProgressBar, { type ProgressStep } from '@/components/AlopProgressBar.vue'

const agreementId = ref('')
const detail = ref<any>(null)
const errorMessage = ref('')

const AGREEMENT_STATUS_LABEL: Record<string, string> = {
  DRAFT: '草稿待提交',
  SUBMITTED: '审批中',
  PENDING_APPROVAL: '审批中',
  APPROVING: '审批中',
  APPROVED: '已通过待签署',
  WAITING_SIGNATURE: '待签署',
  SIGNED: '已签署',
  ACTIVE: '履约中',
  EFFECTIVE: '履约中',
  EXPIRING: '即将到期',
  TERMINATING: '退租结算中',
  TERMINATED: '已终止',
  EXPIRED: '已到期',
  CLOSED: '已结清关闭'
}

const statusText = computed(() => {
  const s = String(detail.value?.status || 'DRAFT')
  return AGREEMENT_STATUS_LABEL[s] || s
})

const canSign = computed(() => {
  const s = String(detail.value?.status || '')
  return ['DRAFT', 'SUBMITTED', 'PENDING_APPROVAL', 'APPROVED', 'WAITING_SIGNATURE'].includes(s)
})

const canRefundDeposit = computed(() => {
  const s = String(detail.value?.status || '')
  return ['SIGNED', 'ACTIVE', 'EFFECTIVE', 'EXPIRING', 'TERMINATING', 'TERMINATED', 'EXPIRED'].includes(s)
})

const agreementSteps = computed<ProgressStep[]>(() => {
  const status = String(detail.value?.status || 'DRAFT')
  const normalized = status === 'ACTIVE' ? 'EFFECTIVE' : status === 'PENDING_APPROVAL' || status === 'SUBMITTED' ? 'APPROVING' : status
  const order = ['DRAFT', 'APPROVING', 'SIGNED', 'EFFECTIVE', 'TERMINATING', 'CLOSED']
  const idx = order.indexOf(normalized)
  const endedAbnormal = status === 'TERMINATED' || status === 'EXPIRED'

  const stateAt = (stepIdx: number): ProgressStep['state'] => {
    if (endedAbnormal && stepIdx === 5) return 'error'
    if (idx < 0) return stepIdx === 0 ? 'active' : 'pending'
    if (stepIdx < idx) return 'done'
    if (stepIdx === idx) return status === 'CLOSED' ? 'done' : 'active'
    return 'pending'
  }

  return [
    { key: 'draft', label: '草稿', desc: '待提交', state: stateAt(0) },
    { key: 'approving', label: '审批', desc: '审核中', state: stateAt(1) },
    { key: 'signed', label: '已签署', desc: '已锁定', state: stateAt(2) },
    { key: 'effective', label: '履约中', desc: '正常', state: stateAt(3) },
    { key: 'terminating', label: '退租', desc: '结算中', state: stateAt(4) },
    { key: 'closed', label: endedAbnormal ? '已终止' : '已结清', desc: endedAbnormal ? statusText.value : '关闭', state: stateAt(5) }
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
  uni.navigateTo({ url: `/pages/handover/detail?agreementId=${agreementId.value}` })
}

function goRefundDeposit() {
  const amt = detail.value?.depositAmount != null ? String(detail.value.depositAmount) : ''
  const q = new URLSearchParams({ action: 'refund', agreementId: agreementId.value })
  if (amt) q.set('amount', amt)
  uni.navigateTo({ url: `/pages/wallet/index?${q.toString()}` })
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
        <text class="status-pill">{{ statusText }}</text>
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
          <text class="info-val">{{ (detail.startTime || '').slice(0, 10) || '-' }} 至 {{ (detail.endTime || '').slice(0, 10) || '-' }}</text>
        </view>
      </view>
      <view class="actions">
        <button v-if="canSign" class="btn primary" @click="goSign">在线签署</button>
        <button class="btn secondary" @click="goHandover">查验交接单</button>
        <button v-if="canRefundDeposit" class="btn secondary" @click="goRefundDeposit">申请退押金</button>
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
