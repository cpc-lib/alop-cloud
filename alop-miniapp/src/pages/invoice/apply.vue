<script setup lang="ts">
import { ref } from 'vue'
import { applyInvoice } from '@/api/invoice'

const INVOICE_TYPES = [
  { code: 'VAT_NORMAL', label: '增值税普票 (VAT_NORMAL)' },
  { code: 'VAT_SPECIAL', label: '增值税专票 (VAT_SPECIAL)' }
]

const invoiceType = ref('VAT_NORMAL')
const title = ref('')
const allocationId = ref('1')
const requestedAmount = ref('')
const loading = ref(false)
const errorMessage = ref('')

async function submit() {
  if (!title.value.trim() || !requestedAmount.value.trim()) {
    errorMessage.value = '请输入发票抬头与申请金额'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    await applyInvoice({
      invoiceType: invoiceType.value,
      title: title.value.trim(),
      requestedAmount: Number(requestedAmount.value),
      items: [
        {
          allocationId: Number(allocationId.value || 1),
          amount: Number(requestedAmount.value)
        }
      ]
    })
    uni.showToast({ title: '开票申请已提交', icon: 'success' })
    uni.navigateTo({ url: '/pages/invoice/list' })
  } catch (err: any) {
    errorMessage.value = err?.message || '申请开票失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <view class="m-page">
    <view class="m-head-row">
      <view>
        <view class="m-page-title">提交开票申请</view>
        <view class="m-page-sub">系统将校验关联核销明细的可用开票额度并预占</view>
      </view>
    </view>

    <view class="m-card m-form">
      <view class="m-field">
        <text class="m-label">发票类型</text>
        <view class="m-chip-row">
          <view
            v-for="t in INVOICE_TYPES"
            :key="t.code"
            class="m-chip"
            :class="{ 'is-active': invoiceType === t.code }"
            @click="invoiceType = t.code"
          >
            {{ t.label }}
          </view>
        </view>
      </view>

      <view class="m-field">
        <text class="m-label">发票抬头名称</text>
        <input v-model="title" class="m-input" placeholder="输入企业全称或个人姓名" />
      </view>

      <view class="m-field">
        <text class="m-label">关联核销明细 ID (allocationId)</text>
        <input v-model="allocationId" class="m-input" placeholder="例如 1" />
      </view>

      <view class="m-field">
        <text class="m-label">申请开票金额 (CNY)</text>
        <input v-model="requestedAmount" class="m-input" placeholder="输入开票金额" />
      </view>

      <view v-if="errorMessage" class="m-error" style="margin-bottom: 0">{{ errorMessage }}</view>

      <button class="m-btn-primary" :disabled="loading" @click="submit">
        {{ loading ? '提交审核中...' : '提交开票申请' }}
      </button>
    </view>
  </view>
</template>
