<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { createPayment, createPaymentAttempt } from '@/api/payment'

const BUSINESS_TYPES = [
  { code: 'BILL', label: '租金/物业账单' },
  { code: 'AGREEMENT', label: '合同保证金' }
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

onLoad((query) => {
  if (query?.billId) {
    businessType.value = 'BILL'
    businessId.value = String(query.billId)
  }
  if (query?.amount) amount.value = String(query.amount)
})

async function handlePay() {
  if (!businessId.value.trim() || !amount.value.trim()) {
    errorMessage.value = '请填写业务单号和支付金额'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    const order = await createPayment({
      targets: [
        {
          businessType: businessType.value,
          businessId: Number(businessId.value),
          expectedAmount: Number(amount.value)
        }
      ],
      paymentMethod: paymentMethod.value,
      expectedTotalAmount: Number(amount.value),
      subject: subject.value,
      returnUrl: '/pages/payment/result'
    })
    const paymentNo = order?.paymentNo
    if (paymentNo) {
      await createPaymentAttempt(paymentNo, {
        paymentMethod: paymentMethod.value,
        returnUrl: '/pages/payment/result'
      }).catch(() => null)
    }
    uni.navigateTo({ url: `/pages/payment/result?paymentNo=${paymentNo || ''}` })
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
        <view class="m-page-sub">在线核验应付金额并保障交易防重扣</view>
      </view>
    </view>

    <view class="m-callout">
      提示：支付完成后将自动同步银行与支付渠道结果，页面将先进入「确认中」状态。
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
            @click="businessType = t.code"
          >
            {{ t.label }}
          </view>
        </view>
      </view>

      <view class="m-field">
        <text class="m-label">业务单 ID</text>
        <input v-model="businessId" class="m-input" placeholder="输入账单或合同 ID" />
      </view>

      <view class="m-field">
        <text class="m-label">支付金额 (CNY)</text>
        <input v-model="amount" class="m-input" placeholder="输入应付金额" />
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
