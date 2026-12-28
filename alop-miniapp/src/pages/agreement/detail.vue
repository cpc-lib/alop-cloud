<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import {
  getAgreement,
  getMyDeposit,
  getRenewalOverview,
  listMyDepositTransactions,
  submitCompetingBid,
  submitRenewalDecision
} from '@/api/agreement'
import AlopProgressBar, { type ProgressStep } from '@/components/AlopProgressBar.vue'

const agreementId = ref('')
const detail = ref<any>(null)
const renewal = ref<any>(null)
const deposit = ref<any>(null)
const depositTxs = ref<any[]>([])
const renewalBusy = ref(false)
const bidRent = ref('')
const bidRemark = ref('')
const renewalMsg = ref('')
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

const DEPOSIT_STATUS_LABEL: Record<string, string> = {
  HELD: '在押托管',
  PAID: '在押已实收',
  TOP_UP_REQUIRED: '待补交押金差额',
  CARRIED_OVER: '已结转至续租合同',
  PARTIALLY_DEDUCTED: '部分抵扣',
  REFUNDING: '退款出款中',
  REFUNDED: '已结算待出款确认',
  REFUND_FAILED: '出款失败待处理',
  CLOSED: '已出款结清'
}

const DEPOSIT_TX_LABEL: Record<string, string> = {
  RECEIPT: '押金收取',
  DEDUCTION: '退租抵扣',
  CARRYOVER_OUT: '续租转出',
  CARRYOVER_IN: '续租转入',
  TOP_UP_RECEIPT: '补差实收',
  REFUND_SUCCESS: '押金释放',
  REFUND_CONFIRMED: '出款成功'
}

const depositStatusText = computed(() => {
  const s = String(deposit.value?.status || '')
  return DEPOSIT_STATUS_LABEL[s] || s
})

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

const renewalStatusLabel = computed(() => {
  const s = String(renewal.value?.renewalPriority?.status || '')
  if (s === 'RENEW_REQUESTED') return '已确认续租'
  if (s === 'DECLINED') return '暂不续租（已开放90天预挂网资格）'
  return '待表态'
})

const highestBid = computed(() => {
  const list = renewal.value?.bids
  if (!Array.isArray(list) || list.length === 0) return null
  return list[0]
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
    const [renRes, depRes, txRes] = await Promise.all([
      getRenewalOverview(id).catch(() => null),
      getMyDeposit(id).catch(() => null),
      listMyDepositTransactions(id).catch(() => ({ items: [] }))
    ])
    renewal.value = renRes
    deposit.value = depRes
    depositTxs.value = Array.isArray(txRes?.items) ? txRes.items.slice(0, 5) : []
    if (renewal.value?.prelisting?.askingMonthlyRent && !bidRent.value) {
      bidRent.value = String(renewal.value.prelisting.askingMonthlyRent)
    }
  } catch (err: any) {
    errorMessage.value = err?.message || '获取合同详情失败'
  }
}

async function handleRenewalDecision(decision: 'RENEW_REQUESTED' | 'DECLINED') {
  if (!agreementId.value || renewalBusy.value) return
  renewalBusy.value = true
  renewalMsg.value = ''
  errorMessage.value = ''
  try {
    await submitRenewalDecision(agreementId.value, {
      decision,
      reason: decision === 'DECLINED'
        ? '暂不按原价续租，允许到期前90天预挂网，保留本人竞租资格'
        : '原租户确认续租意向'
    })
    renewalMsg.value = decision === 'DECLINED'
      ? '已登记暂不续租：即使房源预挂网，您仍保留竞租资格！'
      : '已登记确认续租意向，管家将与您对接续签。'
    renewal.value = await getRenewalOverview(agreementId.value).catch(() => renewal.value)
  } catch (err: any) {
    errorMessage.value = err?.message || '登记续租意向失败'
  } finally {
    renewalBusy.value = false
  }
}

async function handleCompetingBid() {
  const rentNum = Number(bidRent.value)
  if (!agreementId.value || !Number.isFinite(rentNum) || rentNum <= 0) {
    errorMessage.value = '请输入有效的月租竞租报价'
    return
  }
  renewalBusy.value = true
  renewalMsg.value = ''
  errorMessage.value = ''
  try {
    await submitCompetingBid(agreementId.value, {
      bidMonthlyRent: rentNum,
      proposedTermMonths: 12,
      remark: bidRemark.value.trim() || '原租户行使保留竞租权参与报价'
    })
    bidRemark.value = ''
    renewalMsg.value = `已提交原租户竞租报价 ¥${rentNum}/月`
    renewal.value = await getRenewalOverview(agreementId.value).catch(() => renewal.value)
  } catch (err: any) {
    errorMessage.value = err?.message || '提交竞租报价失败'
  } finally {
    renewalBusy.value = false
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

function goPayDepositTopUp() {
  const shortfall = deposit.value?.shortfallAmount
  if (!agreementId.value || !shortfall || Number(shortfall) <= 0) return
  const q = new URLSearchParams({
    businessType: 'DEPOSIT_TOP_UP',
    businessId: agreementId.value,
    amount: String(shortfall),
    subject: `续租押金补差 - ${detail.value?.agreementNo || agreementId.value}`
  })
  uni.navigateTo({ url: `/pages/payment/cashier?${q.toString()}` })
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
          <text class="info-val">{{ detail.agreementType === 'RENEWAL' ? '续租合同' : detail.agreementType === 'LEASE' ? '标准租赁合同' : detail.agreementType }} (v{{ detail.version ?? 0 }})</text>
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

    <view v-if="deposit" class="card renewal-card">
      <view class="card-top">
        <text class="section-title">押金托管与补差进度</text>
        <text class="status-pill">{{ depositStatusText }}</text>
      </view>
      <view v-if="deposit.status === 'TOP_UP_REQUIRED' && Number(deposit.shortfallAmount) > 0" class="shortfall-tip">
        <text>续租押金提高：原押金已自动结转 ¥{{ deposit.availableBalance }}，仍需补交差额 ¥{{ deposit.shortfallAmount }}（支付成功后自动转入在押托管）。</text>
        <button class="btn primary topup-btn" @click="goPayDepositTopUp">
          立即补交押金差额 ¥{{ deposit.shortfallAmount }}
        </button>
      </view>
      <view class="info-grid">
        <view class="info-cell">
          <text class="info-key">合同应缴押金</text>
          <text class="info-val">¥{{ deposit.requiredAmount }}</text>
        </view>
        <view class="info-cell">
          <text class="info-key">当前可用余额</text>
          <text class="info-val">¥{{ deposit.availableBalance }}</text>
        </view>
        <view class="info-cell">
          <text class="info-key">累计抵扣</text>
          <text class="info-val">¥{{ deposit.deductedAmount }}</text>
        </view>
        <view class="info-cell">
          <text class="info-key">累计退还</text>
          <text class="info-val">¥{{ deposit.refundedAmount }}</text>
        </view>
      </view>
      <view v-if="depositTxs.length > 0" class="tx-list">
        <view v-for="tx in depositTxs" :key="tx.id" class="tx-row">
          <text class="tx-type">{{ DEPOSIT_TX_LABEL[tx.transactionType] || tx.transactionType }}</text>
          <text class="tx-reason">{{ tx.reason || '-' }}</text>
          <text class="tx-amt">¥{{ tx.amount }}</text>
        </view>
      </view>
    </view>

    <view v-if="renewal" class="card renewal-card">
      <view class="card-top">
        <text class="section-title">续租意向与预挂网竞租</text>
        <text class="status-pill">{{ renewal.inPrelistWindow ? `距到期${renewal.daysUntilExpiry}天` : `最早挂网${renewal.earliestPrelistDate}` }}</text>
      </view>
      <text class="hint">
        不续租且进入到期前 90 天窗口后允许提前预挂网（次日起租），但系统始终保留您的原租户竞租资格。
      </text>
      <view v-if="renewalMsg" class="ok-tip">{{ renewalMsg }}</view>
      <view class="info-grid">
        <view class="info-cell">
          <text class="info-key">当前续租意向</text>
          <text class="info-val">{{ renewalStatusLabel }}</text>
        </view>
        <view class="info-cell">
          <text class="info-key">原租户竞租权</text>
          <text class="info-val">{{ renewal.incumbentCanBid ? '已保留资格' : '不可竞租' }}</text>
        </view>
      </view>

      <view v-if="!renewal.prelisting" class="actions" style="flex-direction: column;">
        <button class="btn primary" :disabled="renewalBusy" @click="handleRenewalDecision('RENEW_REQUESTED')">确认续租意向</button>
        <button class="btn secondary" :disabled="renewalBusy" @click="handleRenewalDecision('DECLINED')">暂不续租（允许90天预挂网·保留竞租权）</button>
      </view>

      <view v-else class="bid-box">
        <view class="bid-meta">
          <text class="info-key">预挂网单号：{{ renewal.prelisting.listingNo }}</text>
          <text class="info-val">挂牌 ¥{{ renewal.prelisting.askingMonthlyRent }}/月 · {{ renewal.prelisting.availableFromDate }} 起租</text>
          <text v-if="highestBid" class="info-key">当前最高报价：¥{{ highestBid.bidMonthlyRent }}/月（{{ highestBid.bidderType === 'INCUMBENT' ? '原租户' : '新租户' }}）</text>
        </view>
        <view v-if="renewal.prelisting.status === 'PRE_LISTED' && renewal.incumbentCanBid" class="bid-form">
          <input v-model="bidRent" class="bid-input" type="digit" placeholder="输入月租竞租报价 (¥)" />
          <input v-model="bidRemark" class="bid-input" placeholder="备注（如：可续签2年）" />
          <button class="btn primary" :disabled="renewalBusy" @click="handleCompetingBid">原租户参与竞租报价</button>
        </view>
        <view v-else-if="renewal.prelisting.status === 'AWARDED'" class="ok-tip">
          该预挂网已定标结束。
        </view>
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
.renewal-card { margin-top: 20rpx; }
.section-title { font-size: 30rpx; font-weight: 700; color: var(--m-ink, #141b18); }
.hint { display: block; font-size: 22rpx; line-height: 1.5; color: var(--m-ink-muted, #627069); margin-bottom: 12rpx; }
.ok-tip {
  background: #ecfdf5;
  border: 1px solid #a7f3d0;
  color: #065f46;
  border-radius: 12rpx;
  padding: 12rpx 16rpx;
  font-size: 23rpx;
  margin-top: 10rpx;
}
.shortfall-tip {
  background: #fff7ed;
  border: 1px solid #fdba74;
  color: #9a3412;
  border-radius: 12rpx;
  padding: 14rpx 16rpx;
  font-size: 23rpx;
  margin-bottom: 14rpx;
  line-height: 1.5;
  display: flex;
  flex-direction: column;
  gap: 12rpx;
}
.topup-btn {
  height: 72rpx;
  line-height: 72rpx;
  font-size: 25rpx;
}
.tx-list {
  margin-top: 14rpx;
  border-top: 1px dashed #dfe4e1;
  padding-top: 12rpx;
  display: flex;
  flex-direction: column;
  gap: 8rpx;
}
.tx-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10rpx;
  font-size: 22rpx;
}
.tx-type { color: #0f766e; font-weight: 600; flex-shrink: 0; }
.tx-reason { color: #627069; flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.tx-amt { color: #141b18; font-weight: 600; flex-shrink: 0; }
.bid-box { margin-top: 16rpx; display: flex; flex-direction: column; gap: 12rpx; }
.bid-meta {
  background: var(--m-surface-subtle, #f7f9f8);
  border: 1px solid var(--m-border, #dfe4e1);
  border-radius: 12rpx;
  padding: 14rpx;
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}
.bid-form { display: flex; flex-direction: column; gap: 12rpx; }
.bid-input {
  height: 76rpx;
  padding: 0 20rpx;
  border-radius: 12rpx;
  border: 1px solid var(--m-border, #dfe4e1);
  background: #ffffff;
  font-size: 26rpx;
}
</style>
