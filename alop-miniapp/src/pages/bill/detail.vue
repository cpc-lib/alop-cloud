<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getBill } from '@/api/billing'

const STATUS_LABEL: Record<string, string> = {
  DRAFT: '待出账',
  ISSUED: '待支付',
  UNPAID: '待支付',
  PARTIALLY_PAID: '部分已付',
  OVERDUE: '已逾期',
  PAID: '已支付',
  CLOSED: '已结清'
}

const billId = ref('')
const detail = ref<any>(null)
const errorMessage = ref('')

async function loadDetail(id: string) {
  errorMessage.value = ''
  try {
    detail.value = await getBill(id)
  } catch (err: any) {
    errorMessage.value = err?.message || '获取账单详情失败'
  }
}

function goPay() {
  const amt = detail.value?.payableAmount ?? ''
  const sub = detail.value?.billNo ? `&subject=${encodeURIComponent(`账单支付 - ${detail.value.billNo}`)}` : ''
  uni.navigateTo({ url: `/pages/payment/cashier?billId=${billId.value}&amount=${amt}${sub}` })
}

onLoad((query) => {
  if (query?.id) {
    billId.value = String(query.id)
    loadDetail(billId.value)
  }
})
</script>

<template>
  <view class="m-page">
    <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>

    <template v-if="detail">
      <view class="amount-hero">
        <view class="hero-top">
          <text class="hero-label">本期应付总额 ({{ detail.currency || 'CNY' }})</text>
          <text class="hero-pill">{{ STATUS_LABEL[detail.status] || detail.status }}</text>
        </view>
        <view class="hero-num">¥{{ detail.payableAmount ?? '-' }}</view>
        <view class="hero-no">账单编号 {{ detail.billNo }}</view>
      </view>

      <view class="m-card">
        <view class="m-kv-list">
          <view class="m-kv-row">
            <text class="m-kv-label">账单编号</text>
            <text class="m-kv-val">{{ detail.billNo }}</text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">关联合同 ID</text>
            <text class="m-kv-val">{{ detail.agreementId ? `#${detail.agreementId}` : '-' }}</text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">最晚到期日</text>
            <text class="m-kv-val">{{ detail.dueDate || '-' }}</text>
          </view>
        </view>
      </view>

      <view v-if="detail.status !== 'PAID' && detail.status !== 'CLOSED'" class="m-actions">
        <button class="m-btn-primary" @click="goPay">前往收银台支付</button>
      </view>
    </template>

    <view v-else-if="!errorMessage" class="m-empty">正在加载账单详情...</view>
  </view>
</template>

<style scoped>
.amount-hero {
  background: linear-gradient(135deg, #0f766e 0%, #0369a1 100%);
  color: #ffffff;
  border-radius: 20rpx;
  padding: 28rpx 26rpx;
  margin-bottom: 18rpx;
}
.hero-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.hero-label {
  font-size: 23rpx;
  color: rgba(255, 255, 255, 0.85);
}
.hero-pill {
  font-size: 20rpx;
  font-weight: 600;
  padding: 4rpx 14rpx;
  border-radius: 999rpx;
  background: rgba(255, 255, 255, 0.2);
  color: #ffffff;
}
.hero-num {
  font-size: 52rpx;
  font-weight: 700;
  margin: 14rpx 0 8rpx;
  font-variant-numeric: tabular-nums;
}
.hero-no {
  font-size: 22rpx;
  color: rgba(255, 255, 255, 0.8);
}
</style>
