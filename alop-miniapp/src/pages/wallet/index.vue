<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import { listAgreements } from '@/api/agreement'
import { listBills } from '@/api/billing'
import { listInvoices } from '@/api/invoice'
import { withdrawApi, type WithdrawChannel, type WithdrawOrderItem, type WithdrawSourceType } from '@/api/withdraw'

const STATUS_LABEL: Record<string, string> = {
  DRAFT: '待出账',
  ISSUED: '待缴费',
  UNPAID: '待缴费',
  PARTIALLY_PAID: '部分已缴',
  OVERDUE: '已逾期',
  PAID: '已缴费',
  CLOSED: '已结清'
}

const bills = ref<any[]>([])
const agreements = ref<any[]>([])
const invoices = ref<any[]>([])
const withdraws = ref<WithdrawOrderItem[]>([])
const activeTab = ref<'UNPAID' | 'PAID'>('UNPAID')
const loading = ref(false)
const errorMessage = ref('')

// Refund / Withdraw form state
const showRefundForm = ref(false)
const refundSourceType = ref<WithdrawSourceType>('DEPOSIT_REFUND')
const refundSourceId = ref('')
const refundChannel = ref<WithdrawChannel>('WECHAT_REFUND')
const refundAmount = ref('')
const originalPaymentNo = ref('')
const payeeName = ref('')
const payeeAccount = ref('')
const payeeBankName = ref('')
const submittingRefund = ref(false)

const WITHDRAW_CHANNEL_LABEL: Record<string, string> = {
  WECHAT_REFUND: '微信原路退回',
  ALIPAY_REFUND: '支付宝原路退回',
  WECHAT_TRANSFER: '微信商家转账',
  ALIPAY_TRANSFER: '支付宝转账',
  BANK_FALLBACK: '银行代付'
}

const WITHDRAW_STATUS_LABEL: Record<string, string> = {
  FROZEN: '额度已冻结',
  PENDING_REVIEW: '待财务复核',
  SUBMITTED: '通道处理中',
  WAIT_USER_CONFIRM: '待确认收款',
  UNKNOWN: '通道查单中',
  SUCCEEDED: '已到账',
  FAILED: '已退回失败'
}

const unpaidBills = computed(() =>
  bills.value.filter((b) => b.status !== 'PAID' && b.status !== 'CLOSED')
)

const paidBills = computed(() =>
  bills.value.filter((b) => b.status === 'PAID' || b.status === 'CLOSED')
)

const totalDue = computed(() =>
  unpaidBills.value.reduce((sum, b) => sum + (Number(b.payableAmount) || 0), 0)
)

const totalDeposit = computed(() =>
  agreements.value
    .filter((a) => a.status !== 'TERMINATED' && a.status !== 'CLOSED' && a.status !== 'CANCELLED')
    .reduce((sum, a) => sum + (Number(a.depositAmount) || 0), 0)
)

const visibleBills = computed(() =>
  activeTab.value === 'UNPAID' ? unpaidBills.value : paidBills.value
)

function fmtMoney(val: number) {
  return val.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

function goBack() {
  const pages = getCurrentPages()
  if (pages.length > 1) {
    uni.navigateBack()
  } else {
    uni.switchTab({ url: '/pages/home/index' })
  }
}

async function loadWallet() {
  loading.value = true
  errorMessage.value = ''
  try {
    const [billList, agreeList, invList, wdRes] = await Promise.all([
      listBills().catch(() => []),
      listAgreements().catch(() => []),
      listInvoices().catch(() => []),
      withdrawApi.listMine().catch(() => ({ items: [] }))
    ])
    bills.value = Array.isArray(billList) ? billList : []
    agreements.value = Array.isArray(agreeList) ? agreeList : []
    invoices.value = Array.isArray(invList) ? invList : []
    withdraws.value = Array.isArray(wdRes?.items) ? wdRes.items : []
  } catch (err: any) {
    errorMessage.value = err?.message || '加载钱包数据失败'
  } finally {
    loading.value = false
  }
}

function goPay(b?: any) {
  const target = b || unpaidBills.value[0]
  if (target) {
    const sub = target.billNo ? `&subject=${encodeURIComponent(`账单支付 - ${target.billNo}`)}` : ''
    uni.navigateTo({ url: `/pages/payment/cashier?billId=${target.billId}&amount=${target.payableAmount}${sub}` })
  } else {
    uni.navigateTo({ url: '/pages/bill/list' })
  }
}

function goUrl(url: string) {
  uni.navigateTo({ url })
}

async function submitRefund() {
  if (submittingRefund.value) return
  const amt = Number(refundAmount.value)
  if (!Number.isFinite(amt) || amt <= 0) {
    uni.showToast({ title: '请输入有效的退款金额', icon: 'none' })
    return
  }
  if (refundChannel.value === 'BANK_FALLBACK' && (!payeeName.value.trim() || !payeeAccount.value.trim())) {
    uni.showToast({ title: '超期转银行卡须填写实名姓名与卡号', icon: 'none' })
    return
  }
  submittingRefund.value = true
  try {
    const wdNo = `WD-${Date.now()}`
    await withdrawApi.create({
      withdrawNo: wdNo,
      sourceType: refundSourceType.value,
      sourceId: Number(refundSourceId.value || (agreements.value[0]?.agreementId ?? 0)),
      channel: refundChannel.value,
      amount: amt,
      currency: 'CNY',
      originalPaymentNo: originalPaymentNo.value.trim() || undefined,
      payeeName: payeeName.value.trim() || undefined,
      payeeAccount: payeeAccount.value.trim() || undefined,
      payeeBankName: payeeBankName.value.trim() || undefined
    })
    uni.showToast({ title: '申请已提交，等待审核/通道处理', icon: 'none' })
    showRefundForm.value = false
    refundAmount.value = ''
    await loadWallet()
  } catch (err: any) {
    uni.showToast({ title: err?.message || '提交退款申请失败', icon: 'none' })
  } finally {
    submittingRefund.value = false
  }
}

async function confirmReceipt(item: WithdrawOrderItem) {
  try {
    await withdrawApi.confirmReceipt(item.id, item.version)
    uni.showToast({ title: '已确认收款', icon: 'success' })
    await loadWallet()
  } catch (err: any) {
    uni.showToast({ title: err?.message || '确认收款失败', icon: 'none' })
  }
}

onLoad((query) => {
  if (query?.action === 'refund') {
    showRefundForm.value = true
    if (query?.agreementId) {
      refundSourceType.value = 'DEPOSIT_REFUND'
      refundSourceId.value = String(query.agreementId)
    }
    if (query?.amount) {
      refundAmount.value = String(query.amount)
    }
  }
})

onShow(() => {
  loadWallet()
})
</script>

<template>
  <view class="wallet-page">
    <!-- Custom Clean Navigation Bar -->
    <view class="nav-row">
      <view class="nav-back" @click="goBack">
        <image class="nav-back-icon" src="/static/icons/back-dark.png" mode="aspectFit" />
      </view>
      <text class="nav-title">我的钱包</text>
      <view class="nav-spacer" />
    </view>

    <view class="content-wrap">
      <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>

      <!-- Apple-Wallet Obsidian & Pine Metallic Card -->
      <view class="metal-card">
        <view class="metal-head">
          <view class="metal-brand">
            <image class="spark-icon" src="/static/icons/spark.png" mode="aspectFit" />
            <text class="metal-brand-text">ALOP Living 资产账户</text>
          </view>
          <text class="metal-pill">{{ unpaidBills.length }} 笔待缴</text>
        </view>

        <view class="metal-label">当前待缴总额 (CNY)</view>
        <view class="metal-amount">¥{{ fmtMoney(totalDue) }}</view>

        <view class="metal-footer">
          <view class="mf-col" @click="goUrl('/pages/agreement/list')">
            <text class="mf-key">在押保证金</text>
            <text class="mf-val">¥{{ fmtMoney(totalDeposit) }}</text>
          </view>
          <view class="mf-col" @click="goUrl('/pages/invoice/list')">
            <text class="mf-key">电子发票</text>
            <text class="mf-val">{{ invoices.length }} 张</text>
          </view>
          <view class="mf-col" @click="goUrl('/pages/agreement/list')">
            <text class="mf-key">有效合同</text>
            <text class="mf-val">{{ agreements.length }} 份</text>
          </view>
        </view>
      </view>

      <!-- Icon Quick Action Bar -->
      <view class="quick-bar">
        <view class="q-btn" @click="goPay()">
          <view class="q-well"><image class="q-ico" src="/static/icons/bill.png" mode="aspectFit" /></view>
          <text class="q-label">去缴费</text>
        </view>
        <view class="q-btn" @click="goUrl('/pages/invoice/list')">
          <view class="q-well"><image class="q-ico" src="/static/icons/invoice.png" mode="aspectFit" /></view>
          <text class="q-label">看发票</text>
        </view>
        <view class="q-btn" @click="goUrl('/pages/invoice/apply')">
          <view class="q-well"><image class="q-ico" src="/static/icons/wallet.png" mode="aspectFit" /></view>
          <text class="q-label">申请开票</text>
        </view>
        <view class="q-btn" @click="showRefundForm = !showRefundForm">
          <view class="q-well"><image class="q-ico" src="/static/icons/contract.png" mode="aspectFit" /></view>
          <text class="q-label">退押金/退款</text>
        </view>
      </view>

      <!-- Refund / Withdraw Request Card -->
      <view v-if="showRefundForm" class="m-card" style="margin-bottom: 24rpx;">
        <view class="m-card-top">
          <text class="m-card-title">申请退押金 / 多收款退回</text>
          <text class="m-meta" @click="showRefundForm = false">收起</text>
        </view>
        <view style="font-size: 22rpx; color: #64748b; margin-bottom: 14rpx; line-height: 1.45;">
          无支付牌照平台严禁私设储值资金池；优先按原支付租户商户号原路退回，若超过1年无法原路退回，请选择「超期转实名银行卡」由财务复核代付。
        </view>
        <view style="display: flex; gap: 12rpx; margin-bottom: 12rpx; flex-wrap: wrap;">
          <text
            class="m-badge"
            :style="refundSourceType === 'DEPOSIT_REFUND' ? 'background:#0f172a;color:#fff;' : ''"
            @click="refundSourceType = 'DEPOSIT_REFUND'"
          >退租押金</text>
          <text
            class="m-badge"
            :style="refundSourceType === 'OVERPAYMENT_REFUND' ? 'background:#0f172a;color:#fff;' : ''"
            @click="refundSourceType = 'OVERPAYMENT_REFUND'"
          >多收款退回</text>
        </view>
        <view style="display: flex; gap: 12rpx; margin-bottom: 12rpx; flex-wrap: wrap;">
          <text
            class="m-badge"
            :style="refundChannel === 'WECHAT_REFUND' ? 'background:#0f766e;color:#fff;' : ''"
            @click="refundChannel = 'WECHAT_REFUND'"
          >微信原路退回</text>
          <text
            class="m-badge"
            :style="refundChannel === 'ALIPAY_REFUND' ? 'background:#0f766e;color:#fff;' : ''"
            @click="refundChannel = 'ALIPAY_REFUND'"
          >支付宝原路退回</text>
          <text
            class="m-badge"
            :style="refundChannel === 'BANK_FALLBACK' ? 'background:#c2410c;color:#fff;' : ''"
            @click="refundChannel = 'BANK_FALLBACK'"
          >超期转实名银行卡</text>
        </view>
        <input
          v-model="refundSourceId"
          type="number"
          placeholder="关联合同 ID / 收款单 ID"
          style="background:#f8fafc;border:1rpx solid #cbd5e1;border-radius:10rpx;padding:12rpx 16rpx;font-size:24rpx;margin-bottom:10rpx;"
        />
        <input
          v-model="refundAmount"
          type="digit"
          placeholder="申请退回金额 (CNY)"
          style="background:#f8fafc;border:1rpx solid #cbd5e1;border-radius:10rpx;padding:12rpx 16rpx;font-size:24rpx;margin-bottom:10rpx;"
        />
        <input
          v-if="refundChannel !== 'BANK_FALLBACK'"
          v-model="originalPaymentNo"
          placeholder="原支付单号（可选，用于原路校验）"
          style="background:#f8fafc;border:1rpx solid #cbd5e1;border-radius:10rpx;padding:12rpx 16rpx;font-size:24rpx;margin-bottom:10rpx;"
        />
        <template v-else>
          <input
            v-model="payeeName"
            placeholder="实名收款人姓名（必填）"
            style="background:#f8fafc;border:1rpx solid #cbd5e1;border-radius:10rpx;padding:12rpx 16rpx;font-size:24rpx;margin-bottom:10rpx;"
          />
          <input
            v-model="payeeBankName"
            placeholder="开户银行（如 招商银行）"
            style="background:#f8fafc;border:1rpx solid #cbd5e1;border-radius:10rpx;padding:12rpx 16rpx;font-size:24rpx;margin-bottom:10rpx;"
          />
          <input
            v-model="payeeAccount"
            placeholder="银行卡号（仅脱敏展示后4位）"
            style="background:#f8fafc;border:1rpx solid #cbd5e1;border-radius:10rpx;padding:12rpx 16rpx;font-size:24rpx;margin-bottom:10rpx;"
          />
        </template>
        <button class="m-btn-sm" style="width: 100%; margin-top: 8rpx;" :disabled="submittingRefund" @click="submitRefund">
          {{ submittingRefund ? '提交中...' : '提交退款/提现申请' }}
        </button>
      </view>

      <!-- My Withdraw / Refund Records -->
      <view v-if="withdraws.length > 0" style="margin-bottom: 24rpx;">
        <view class="seg-head" style="margin-bottom: 12rpx;">
          <text class="seg-title">退款 / 提现进度</text>
          <text class="m-meta">{{ withdraws.length }} 笔</text>
        </view>
        <view v-for="w in withdraws" :key="w.id" class="m-card">
          <view class="m-card-top">
            <text class="m-card-title">{{ w.withdrawNo }}</text>
            <text
              class="m-badge"
              :class="{
                'm-badge-warn': w.status === 'PENDING_REVIEW' || w.status === 'WAIT_USER_CONFIRM' || w.status === 'UNKNOWN',
                'm-badge-danger': w.status === 'FAILED'
              }"
            >
              {{ WITHDRAW_STATUS_LABEL[w.status] || w.status }}
            </text>
          </view>
          <view class="bill-row">
            <view>
              <text class="m-amount" style="font-size: 32rpx">¥{{ Number(w.amount).toFixed(2) }}</text>
              <text class="m-meta" style="display: block">
                {{ WITHDRAW_CHANNEL_LABEL[w.channel] || w.channel }} {{ w.payeeAccountMasked ? `· ${w.payeeAccountMasked}` : '' }}
              </text>
            </view>
            <button
              v-if="w.status === 'WAIT_USER_CONFIRM'"
              class="m-btn-sm"
              @click="confirmReceipt(w)"
            >
              确认收款
            </button>
          </view>
        </view>
      </view>

      <!-- Segmented Switch -->
      <view class="seg-head">
        <text class="seg-title">账单明细</text>
        <view class="seg-box">
          <view class="seg-item" :class="{ 'is-active': activeTab === 'UNPAID' }" @click="activeTab = 'UNPAID'">
            待缴 {{ unpaidBills.length }}
          </view>
          <view class="seg-item" :class="{ 'is-active': activeTab === 'PAID' }" @click="activeTab = 'PAID'">
            已缴 {{ paidBills.length }}
          </view>
        </view>
      </view>

      <view v-if="loading && bills.length === 0" class="m-empty">正在加载账单...</view>
      <view v-else-if="visibleBills.length === 0" class="m-empty">
        {{ activeTab === 'UNPAID' ? '当前没有待缴账单，轻松无忧' : '暂无已缴费记录' }}
      </view>

      <view
        v-for="b in visibleBills"
        :key="b.billId"
        class="m-card"
        @click="goUrl(`/pages/bill/detail?id=${b.billId}`)"
      >
        <view class="m-card-top">
          <text class="m-card-title">{{ b.billNo }}</text>
          <text
            class="m-badge"
            :class="{
              'm-badge-danger': b.status === 'OVERDUE',
              'm-badge-warn': b.status === 'ISSUED' || b.status === 'PARTIALLY_PAID'
            }"
          >
            {{ STATUS_LABEL[b.status] || b.status }}
          </text>
        </view>
        <view class="bill-row">
          <view>
            <text class="m-amount" style="font-size: 36rpx">¥{{ b.payableAmount }}</text>
            <text class="m-meta" style="display: block">到期日 {{ b.dueDate || '-' }}</text>
          </view>
          <button
            v-if="b.status !== 'PAID' && b.status !== 'CLOSED'"
            class="m-btn-sm"
            @click.stop="goPay(b)"
          >
            立即缴费
          </button>
        </view>
      </view>
    </view>
  </view>
</template>

<style scoped>
.wallet-page {
  min-height: 100vh;
  background: var(--m-bg, #f6f7f6);
  padding-bottom: calc(56rpx + env(safe-area-inset-bottom));
}
.nav-row {
  padding: calc(30rpx + env(safe-area-inset-top)) 30rpx 18rpx;
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.nav-back {
  width: 72rpx;
  height: 72rpx;
  border-radius: 999rpx;
  background: var(--m-surface, #ffffff);
  box-shadow: 0 4rpx 14rpx rgba(17, 24, 22, 0.06);
  display: flex;
  align-items: center;
  justify-content: center;
}
.nav-back-icon {
  width: 34rpx;
  height: 34rpx;
}
.nav-title {
  font-size: 34rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
}
.nav-spacer {
  width: 72rpx;
}
.content-wrap {
  padding: 10rpx 30rpx 0;
}
.metal-card {
  border-radius: 34rpx;
  padding: 34rpx 32rpx 30rpx;
  background: linear-gradient(135deg, #0d1d1b 0%, #123e38 56%, #0e6f64 100%);
  border: 1px solid rgba(255, 255, 255, 0.14);
  color: #ffffff;
  box-shadow: 0 18rpx 44rpx rgba(13, 29, 27, 0.24);
  margin-bottom: 24rpx;
}
.metal-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 28rpx;
}
.metal-brand {
  display: flex;
  align-items: center;
  gap: 10rpx;
}
.spark-icon {
  width: 28rpx;
  height: 28rpx;
}
.metal-brand-text {
  font-size: 23rpx;
  font-weight: 600;
  color: #e8cfa9;
}
.metal-pill {
  padding: 6rpx 16rpx;
  border-radius: 999rpx;
  background: rgba(255, 255, 255, 0.14);
  font-size: 21rpx;
  font-weight: 600;
}
.metal-label {
  font-size: 23rpx;
  color: rgba(255, 255, 255, 0.72);
}
.metal-amount {
  font-size: 60rpx;
  font-weight: 700;
  letter-spacing: -1.5rpx;
  margin: 8rpx 0 28rpx;
  font-variant-numeric: tabular-nums;
}
.metal-footer {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 12rpx;
  padding-top: 22rpx;
  border-top: 1px solid rgba(255, 255, 255, 0.14);
}
.mf-col {
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}
.mf-key {
  font-size: 20rpx;
  color: rgba(255, 255, 255, 0.68);
}
.mf-val {
  font-size: 27rpx;
  font-weight: 700;
  color: #ffffff;
  font-variant-numeric: tabular-nums;
}
.quick-bar {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 12rpx;
  background: var(--m-surface, #ffffff);
  border-radius: 28rpx;
  padding: 24rpx 14rpx;
  margin-bottom: 28rpx;
  box-shadow: var(--m-shadow-card);
}
.q-btn {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10rpx;
}
.q-well {
  width: 80rpx;
  height: 80rpx;
  border-radius: 24rpx;
  background: var(--m-accent-soft, #e9f4f2);
  display: flex;
  align-items: center;
  justify-content: center;
}
.q-ico {
  width: 38rpx;
  height: 38rpx;
}
.q-label {
  font-size: 23rpx;
  font-weight: 600;
  color: var(--m-ink, #111816);
}
.seg-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 18rpx;
}
.seg-title {
  font-size: 32rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
}
.seg-box {
  display: inline-flex;
  padding: 6rpx;
  border-radius: 999rpx;
  background: var(--m-surface-subtle, #f2f4f3);
}
.seg-item {
  height: 56rpx;
  line-height: 56rpx;
  padding: 0 22rpx;
  border-radius: 999rpx;
  font-size: 23rpx;
  font-weight: 600;
  color: var(--m-ink-muted, #7c8b86);
}
.seg-item.is-active {
  background: var(--m-surface, #ffffff);
  color: var(--m-ink, #111816);
  box-shadow: 0 2rpx 10rpx rgba(17, 24, 22, 0.08);
}
.bill-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding-top: 12rpx;
  border-top: 1px solid var(--m-border, #ecefed);
}
</style>
