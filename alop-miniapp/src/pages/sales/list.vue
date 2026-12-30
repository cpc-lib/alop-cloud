<script setup lang="ts">
import { onMounted, ref } from 'vue'
import AlopEmpty from '@/components/AlopEmpty.vue'
import AlopPage from '@/components/AlopPage.vue'
import { fetchMySaleProgress, type AppSaleProgressItem } from '@/api/sales'

const STATUS_LABEL: Record<string, string> = {
  DRAFT: '草稿待签',
  SIGNED: '已签署合同',
  FILED: '已网签备案',
  DELIVERED: '已交付验收',
  TITLE_TRANSFERRED: '已办结产权过户',
  CANCELLED: '已退房解约',
  NOT_STARTED: '待发起',
  NOT_SUBMITTED: '未提交备案',
  SUBMITTING: '提交备案中',
  REJECTED: '备案已驳回',
  REVOKED: '备案已撤销',
  APPROVED: '已备案通过',
  COMPLETED: '已完成',
  PENDING: '处理中',
  SETTLED: '已结清补退差',
  NOT_REQUIRED: '无需补退差',
  ACTIVE: '监管中',
  RELEASED: '已解除监管',
  UNKNOWN: '状态核验中'
}

const loading = ref(true)
const items = ref<AppSaleProgressItem[]>([])

function label(v?: string) {
  if (!v) return '-'
  return STATUS_LABEL[v] || v
}

function formatDate(v?: string) {
  if (!v) return '-'
  const s = String(v)
  return s.length >= 10 ? s.slice(0, 10) : s
}

onMounted(async () => {
  try {
    items.value = (await fetchMySaleProgress()) || []
  } catch {
    items.value = []
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <AlopPage title="我的购房进度">
    <view v-if="loading" class="m-empty">正在加载预售进度...</view>
    <AlopEmpty v-else-if="items.length === 0" text="暂无认购或购房合同记录" />
    <view v-for="item in items" :key="item.contractNo" class="m-card">
      <view class="m-card-top">
        <text class="m-card-title">{{ item.contractNo }}</text>
        <text class="m-badge">{{ label(item.status) }}</text>
      </view>
      <view class="m-kv-list">
        <view class="m-kv-row">
          <text class="m-kv-label">住建网签备案</text>
          <text class="m-kv-val">{{ label(item.filingStatus) }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">实测面积补退差</text>
          <text class="m-kv-val">{{ label(item.areaSettlementStatus) }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">预售资金监管专户</text>
          <text class="m-kv-val">{{ label(item.escrowStatus) }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">预计交付日期</text>
          <text class="m-kv-val">{{ formatDate(item.plannedDeliveryDate) }}</text>
        </view>
      </view>
    </view>
  </AlopPage>
</template>
