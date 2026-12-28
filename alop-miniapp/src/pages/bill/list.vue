<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listBills } from '@/api/billing'

const STATUS_LABEL: Record<string, string> = {
  DRAFT: '待发布',
  ISSUED: '待支付',
  UNPAID: '待支付',
  PARTIALLY_PAID: '部分已付',
  OVERDUE: '已逾期',
  PAID: '已支付',
  CLOSED: '已结清'
}

const items = ref<any[]>([])
const errorMessage = ref('')

async function fetchList() {
  errorMessage.value = ''
  try {
    const res = await listBills()
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '获取账单失败'
  }
}

function goDetail(id: number) {
  uni.navigateTo({ url: `/pages/bill/detail?id=${id}` })
}

function goPay(b: any) {
  const sub = b?.billNo ? `&subject=${encodeURIComponent(`账单支付 - ${b.billNo}`)}` : ''
  uni.navigateTo({ url: `/pages/payment/cashier?billId=${b.billId}&amount=${b.payableAmount}${sub}` })
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="m-page">
    <view class="m-head-row">
      <view>
        <view class="m-page-title">我的账单</view>
        <view class="m-page-sub">涵盖租金、物业管理费、水电及车位费用明细</view>
      </view>
      <text class="m-badge">{{ items.length }} 笔</text>
    </view>

    <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>
    <view v-if="items.length === 0" class="m-empty">当前暂无待办账单记录</view>

    <view v-for="b in items" :key="b.billId" class="m-card">
      <view class="m-card-top" @click="goDetail(b.billId)">
        <text class="m-card-title">{{ b.billNo }}</text>
        <text
          class="m-badge"
          :class="{
            'm-badge-danger': b.status === 'OVERDUE',
            'm-badge-warn': b.status === 'ISSUED' || b.status === 'UNPAID' || b.status === 'PARTIALLY_PAID'
          }"
        >
          {{ STATUS_LABEL[b.status] || b.status }}
        </text>
      </view>

      <view class="bill-foot" @click="goDetail(b.billId)">
        <view>
          <text class="m-kv-label" style="display: block">应付金额</text>
          <text class="m-amount">¥{{ b.payableAmount }}</text>
        </view>
        <view style="text-align: right">
          <text class="m-kv-label" style="display: block">最晚到期日</text>
          <text class="m-kv-val">{{ b.dueDate || '-' }}</text>
        </view>
      </view>

      <view v-if="b.status !== 'PAID' && b.status !== 'CLOSED'" class="m-actions" style="margin-top: 18rpx">
        <button class="m-btn-secondary" @click="goDetail(b.billId)">查看明细</button>
        <button class="m-btn-primary" @click="goPay(b)">立即支付</button>
      </view>
    </view>
  </view>
</template>

<style scoped>
.bill-foot {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  padding-top: 12rpx;
  border-top: 1px solid var(--m-border);
}
</style>
