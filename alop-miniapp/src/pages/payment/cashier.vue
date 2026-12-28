<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { createPayment, createPaymentAttempt } from '@/api/payment'

const BUSINESS_TYPES = [
  { code: 'BILL', label: '租金/物业账单' },
  { code: 'DEPOSIT_TOP_UP', label: '续租押金补差' },
  { code: 'AGREEMENT', label: '合同履约押金' }
]

const PAYMENT_METHODS = [
  { code: 'WECHAT_MINIAPP', label: '微信支付', desc: '推荐 · 实时拉起小程序收银' },
  { code: 'ALIPAY_APP', label: '支付宝支付', desc: '支持个人与企业账户付款' }
]

const businessType = ref('BILL')
const businessId = ref('')
const amount = ref('')
const paymentMethod = ref('WECHAT_MINIAPP')
const subject = ref('ALOP 账单支付')
const loading = ref(false)
const errorMessage = ref('')
const sessionNonce = ref(String(Date.now()))

const activeTypeLabel = computed(
  () => BUSINESS_TYPES.find((t) => t.code === businessType.value)?.label || businessType.value
)

function selectBusinessType(code: string) {
  businessType.value = code
  if (code === 'DEPOSIT_TOP_UP' && (!subject.value || subject.value === 'ALOP 账单支付')) {
    subject.value = '续租押金补差支付'
  } else if (code === 'BILL' && subject.value === '续租押金补差支付') {
    subject.value = 'ALOP 账单支付'
  }
}

onLoad((query) => {
  if (query?.businessType) {
    const t = String(query.businessType).trim().toUpperCase()
    if (BUSINESS_TYPES.some((item) => item.code === t)) {
      businessType.value = t
    }
  }
  if (query?.billId) {
    businessType.value = 'BILL'
    businessId.value = String(query.billId)
  } else if (query?.businessId) {
    businessId.value = String(query.businessId)
  } else if (query?.agreementId) {
    if (!query?.businessType) businessType.value = 'AGREEMENT'
    businessId.value = String(query.agreementId)
  } else if (query?.workOrderId) {
    businessType.value = 'BILL'
    businessId.value = String(query.workOrderId)
  }
  if (query?.amount) amount.value = String(query.amount)
  if (query?.subject) {
    try {
      subject.value = decodeURIComponent(String(query.subject))
    } catch {
      subject.value = String(query.subject)
    }
  } else if (businessType.value === 'DEPOSIT_TOP_UP') {
    subject.value = `续租押金补差 - 合同 #${businessId.value || ''}`
  }
})

async function handlePay() {
  const numBizId = Number(businessId.value)
  const numAmount = Number(amount.value)
  if (!Number.isFinite(numBizId) || numBizId <= 0 || !Number.isFinite(numAmount) || numAmount <= 0) {
    errorMessage.value = '请填写有效的业务单 ID 和正数支付金额'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    const idemKey = `C-${businessType.value}-${numBizId}-${numAmount.toFixed(2)}-${sessionNonce.value}`
    const order = await createPayment(
      {
        targets: [
          {
            businessType: businessType.value,
            businessId: numBizId,
            expectedAmount: numAmount
          }
        ],
        paymentMethod: paymentMethod.value,
        expectedTotalAmount: numAmount,
        subject: subject.value,
        returnUrl: '/pages/payment/result'
      },
      idemKey
    )
    const paymentNo = order?.paymentNo
    if (paymentNo) {
      await createPaymentAttempt(paymentNo, {
        paymentMethod: paymentMethod.value,
        returnUrl: '/pages/payment/result'
      }).catch(() => null)
    }
    const q = new URLSearchParams({
      paymentNo: String(paymentNo || ''),
      businessType: businessType.value,
      businessId: String(numBizId)
    })
    uni.navigateTo({ url: `/pages/payment/result?${q.toString()}` })
  } catch (err: any) {
    errorMessage.value = err?.message || '发起支付失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <view class="m-page">
    <view class="m-head-row">
      <view>
        <view class="m-page-title">安全收银台</view>
        <view class="m-page-sub">在线核验应付金额并保障交易幂等防重扣</view>
      </view>
    </view>

    <view v-if="businessId && amount" class="order-summary">
      <view class="summary-top">
        <text class="summary-tag">{{ activeTypeLabel }}</text>
        <text class="summary-id">单号 #{{ businessId }}</text>
      </view>
      <view class="summary-amt">¥{{ Number(amount || 0).toFixed(2) }}</view>
      <text class="summary-sub">{{ subject }}</text>
    </view>

    <view class="m-callout">
      {{
        businessType === 'DEPOSIT_TOP_UP'
          ? '续租押金补差支付成功后，系统将自动核销补差应收并将新合同押金账户转为「在押托管」。'
          : '提示：支付完成后将自动同步银行与支付渠道结果，页面将先进入「确认中」状态。'
      }}
    </view>

    <view class="m-card m-form">
      <view class="m-field">
        <text class="m-label">业务单据类型</text>
        <view class="m-chip-row">
          <view
            v-for="t in BUSINESS_TYPES"
            :key="t.code"
            class="m-chip"
            :class="{ 'is-active': businessType === t.code }"
            @click="selectBusinessType(t.code)"
          >
            {{ t.label }}
          </view>
        </view>
      </view>

      <view class="m-field">
        <text class="m-label">{{ businessType === 'BILL' ? '账单 ID' : '合同 ID' }}</text>
        <input v-model="businessId" class="m-input" placeholder="输入账单或合同 ID" />
      </view>

      <view class="m-field">
        <text class="m-label">支付金额 (CNY)</text>
        <input v-model="amount" class="m-input" type="digit" placeholder="输入应付金额" />
      </view>

      <view class="m-field">
        <text class="m-label">选择支付方式</text>
        <view class="method-list">
          <view
            v-for="m in PAYMENT_METHODS"
            :key="m.code"
            class="method-item"
            :class="{ 'is-active': paymentMethod === m.code }"
            @click="paymentMethod = m.code"
          >
            <view>
              <text class="method-name">{{ m.label }}</text>
              <text class="method-desc">{{ m.desc }}</text>
            </view>
            <view class="method-radio" :class="{ 'is-checked': paymentMethod === m.code }" />
          </view>
        </view>
      </view>

      <view class="m-field">
        <text class="m-label">付款说明</text>
        <input v-model="subject" class="m-input" placeholder="付款说明" />
      </view>

      <view v-if="errorMessage" class="m-error" style="margin-bottom: 0">{{ errorMessage }}</view>

      <button class="m-btn-primary" :disabled="loading" @click="handlePay">
        {{ loading ? '正在安全拉起支付...' : `确认支付${amount ? ` ¥${amount}` : ''}` }}
      </button>
    </view>
  </view>
</template>

<style scoped>
.order-summary {
  background: linear-gradient(135deg, #0f766e 0%, #115e59 100%);
  color: #ffffff;
  border-radius: 20rpx;
  padding: 24rpx 26rpx;
  margin-bottom: 18rpx;
}
.summary-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10rpx;
}
.summary-tag {
  font-size: 22rpx;
  font-weight: 600;
  background: rgba(255, 255, 255, 0.18);
  padding: 4rpx 14rpx;
  border-radius: 8rpx;
}
.summary-id {
  font-size: 22rpx;
  opacity: 0.85;
}
.summary-amt {
  font-size: 46rpx;
  font-weight: 700;
  letter-spacing: 0.5rpx;
  margin-bottom: 6rpx;
}
.summary-sub {
  font-size: 22rpx;
  opacity: 0.9;
}
.method-list {
  display: flex;
  flex-direction: column;
  gap: 12rpx;
}
.method-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 20rpx 22rpx;
  border-radius: 14rpx;
  border: 1px solid var(--m-border-strong);
  background: var(--m-surface-subtle);
}
.method-item.is-active {
  background: var(--m-accent-soft);
  border-color: var(--m-accent);
}
.method-name {
  display: block;
  font-size: 27rpx;
  font-weight: 700;
  color: var(--m-ink);
}
.method-desc {
  display: block;
  font-size: 21rpx;
  color: var(--m-ink-muted);
  margin-top: 4rpx;
}
.method-radio {
  width: 34rpx;
  height: 34rpx;
  border-radius: 999rpx;
  border: 2px solid var(--m-border-strong);
  flex-shrink: 0;
}
.method-radio.is-checked {
  border-color: var(--m-accent);
  background: var(--m-accent);
  box-shadow: inset 0 0 0 6rpx var(--m-surface);
}
</style>
