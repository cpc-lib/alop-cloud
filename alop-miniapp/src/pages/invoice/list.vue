<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listInvoices } from '@/api/invoice'

const STATUS_LABEL: Record<string, string> = {
  ISSUED: '已开具',
  PENDING: '开票中',
  PROCESSING: '开票中',
  FAILED: '开票失败',
  RED_FLUSHED: '已红冲'
}

const items = ref<any[]>([])
const errorMessage = ref('')

async function fetchList() {
  errorMessage.value = ''
  try {
    const res = await listInvoices()
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '获取发票列表失败'
  }
}

function goApply() {
  uni.navigateTo({ url: '/pages/invoice/apply' })
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="m-page">
    <view class="m-head-row">
      <view>
        <view class="m-page-title">我的电子发票</view>
        <view class="m-page-sub">基于有效已核销款项开具的蓝字/红字发票记录</view>
      </view>
      <button class="m-btn-sm" @click="goApply">申请开票</button>
    </view>

    <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>
    <view v-if="items.length === 0" class="m-empty">暂无发票记录，可点击右上角发起开票申请</view>

    <view v-for="inv in items" :key="inv.invoiceId" class="m-card">
      <view class="m-card-top">
        <text class="m-card-title">{{ inv.invoiceNo }}</text>
        <text class="m-badge" :class="{ 'm-badge-danger': inv.blueOrRed === 'RED' }">
          {{ inv.blueOrRed === 'RED' ? '红票' : '蓝票' }} · {{ STATUS_LABEL[inv.status] || inv.status }}
        </text>
      </view>
      <view class="m-kv-list">
        <view class="m-kv-row">
          <text class="m-kv-label">发票种类</text>
          <text class="m-kv-val">{{ inv.invoiceType === 'VAT_SPECIAL' ? '增值税专票' : '增值税普票' }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">开票金额 / 税额</text>
          <text class="m-amount">¥{{ inv.amount }} <text style="font-size: 22rpx; font-weight: 500; color: var(--m-ink-muted)">(税 ¥{{ inv.taxAmount }})</text></text>
        </view>
      </view>
    </view>
  </view>
</template>
