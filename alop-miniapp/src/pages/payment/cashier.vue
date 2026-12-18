<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { createPayment, createPaymentAttempt } from '@/api/payment'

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
  <view class="page">
    <view class="title">收银台</view>
    <view class="form">
      <input v-model="businessType" class="input" placeholder="业务类型 (BILL / AGREEMENT)" />
      <input v-model="businessId" class="input" placeholder="业务单 ID" />
      <input v-model="amount" class="input" placeholder="支付金额" />
      <input v-model="paymentMethod" class="input" placeholder="支付方式 WECHAT_MINIAPP / ALIPAY_APP" />
      <input v-model="subject" class="input" placeholder="付款说明" />
      <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
      <button class="btn" :disabled="loading" @click="handlePay">{{ loading ? '拉起支付中...' : '确认支付' }}</button>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.title { font-size: 34rpx; font-weight: 600; margin-bottom: 20rpx; }
.form { display: flex; flex-direction: column; gap: 14rpx; }
.input { border: 1px solid #d9d9d9; border-radius: 10rpx; padding: 14rpx; background: #fff; font-size: 26rpx; }
.btn { background: #1677ff; color: #fff; border-radius: 10rpx; font-size: 28rpx; }
.error { color: #cf1322; font-size: 24rpx; }
</style>
