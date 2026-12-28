<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getPayment } from '@/api/payment'

const STATUS_META: Record<string, { label: string; desc: string; tone: string }> = {
  SUCCEEDED: { label: '支付已确认', desc: '款项已到账并同步财务核销，您可以查看合同押金或申请电子发票。', tone: 'success' },
  SUCCESS: { label: '支付已确认', desc: '款项已到账核销，您可以随时查看账单或申请电子发票。', tone: 'success' },
  PAID: { label: '支付已确认', desc: '款项已到账核销，您可以立即申请电子发票。', tone: 'success' },
  PAYING: { label: '支付确认中', desc: '支付单已拉起，正在等待渠道异步回执，请勿重复支付，稍后点击刷新查看进度。', tone: 'info' },
  INIT: { label: '待支付', desc: '支付单已创建，等待完成付款。', tone: 'info' },
  CREATED: { label: '待支付', desc: '支付单已创建，等待完成付款。', tone: 'info' },
  PENDING: { label: '支付确认中', desc: '正在等待支付渠道回执，请勿重复支付，稍后点击刷新查看最新进度。', tone: 'info' },
  PROCESSING: { label: '支付确认中', desc: '正在等待支付渠道回执，请勿重复支付。', tone: 'info' },
  UNKNOWN: { label: '结果核验中', desc: '网络响应较慢，系统已防重锁单，请点击刷新获取最终结果。', tone: 'warn' },
  FAILED: { label: '支付未成功', desc: '本次支付未完成，您可返回账单或合同重新发起支付。', tone: 'danger' },
  CLOSED: { label: '订单已关闭', desc: '该支付单已关闭失效。', tone: 'danger' }
}

const paymentNo = ref('')
const businessType = ref('')
const businessId = ref('')
const detail = ref<any>(null)
const errorMessage = ref('')

const statusInfo = computed(() => {
  const st = String(detail.value?.status || 'PENDING').toUpperCase()
  return STATUS_META[st] || { label: st, desc: '正在同步最新支付状态。', tone: 'info' }
})

const isDepositTopUp = computed(
  () => businessType.value === 'DEPOSIT_TOP_UP' || businessType.value === 'AGREEMENT'
)

async function loadPayment() {
  if (!paymentNo.value.trim()) return
  errorMessage.value = ''
  try {
    detail.value = await getPayment(paymentNo.value.trim())
  } catch (err: any) {
    errorMessage.value = err?.message || '查询支付结果失败'
  }
}

function goBackTarget() {
  if (isDepositTopUp.value && businessId.value) {
    uni.navigateTo({ url: `/pages/agreement/detail?id=${businessId.value}` })
    return
  }
  uni.navigateTo({ url: '/pages/bill/list' })
}

function goApplyInvoice() {
  uni.navigateTo({ url: '/pages/invoice/apply' })
}

onLoad((query) => {
  if (query?.businessType) businessType.value = String(query.businessType).toUpperCase()
  if (query?.businessId) businessId.value = String(query.businessId)
  if (query?.paymentNo) {
    paymentNo.value = String(query.paymentNo)
    loadPayment()
  }
})
</script>

<template>
  <view class="m-page">
    <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>

    <template v-if="detail">
      <view class="status-banner" :class="`tone-${statusInfo.tone}`">
        <text class="status-title">{{ statusInfo.label }}</text>
        <text class="status-desc">{{ statusInfo.desc }}</text>
      </view>

      <view class="m-card">
        <view class="m-kv-list">
          <view class="m-kv-row">
            <text class="m-kv-label">支付单号</text>
            <text class="m-kv-val">{{ detail.paymentNo }}</text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">当前状态</text>
            <text class="m-badge">{{ statusInfo.label }}</text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">支付金额</text>
            <text class="m-amount">¥{{ detail.amount ?? detail.expectedTotalAmount ?? '-' }}</text>
          </view>
        </view>
      </view>

      <view class="m-actions">
        <button class="m-btn-primary" @click="loadPayment">刷新支付状态</button>
        <button class="m-btn-secondary" @click="goBackTarget">
          {{ isDepositTopUp ? '查看合同押金' : '返回我的账单' }}
        </button>
        <button v-if="!isDepositTopUp" class="m-btn-secondary" @click="goApplyInvoice">申请开票</button>
      </view>
    </template>

    <view v-else-if="!errorMessage" class="m-empty">正在查询最新支付结果...</view>
  </view>
</template>

<style scoped>
.status-banner {
  border-radius: 20rpx;
  padding: 28rpx 24rpx;
  margin-bottom: 18rpx;
  border: 1px solid var(--m-accent-border);
  background: var(--m-accent-soft);
}
.status-banner.tone-info {
  background: var(--m-info-soft);
  border-color: var(--m-info-border);
}
.status-banner.tone-warn {
  background: var(--m-warn-soft);
  border-color: var(--m-warn-border);
}
.status-banner.tone-danger {
  background: var(--m-danger-soft);
  border-color: var(--m-danger-border);
}
.status-title {
  display: block;
  font-size: 34rpx;
  font-weight: 700;
  color: var(--m-ink);
}
.status-desc {
  display: block;
  font-size: 24rpx;
  color: var(--m-ink-secondary);
  margin-top: 8rpx;
  line-height: 1.5;
}
</style>
