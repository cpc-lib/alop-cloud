<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import {
  applyInvoice,
  listInvoiceableAllocations,
  type InvoiceableAllocationItem
} from '@/api/invoice'

const INVOICE_TYPES = [
  { code: 'VAT_NORMAL', label: '增值税普通发票' },
  { code: 'VAT_SPECIAL', label: '增值税专用发票' }
]

const CHARGE_TYPE_LABEL: Record<string, string> = {
  RENT: '房屋租金',
  PROPERTY_MANAGEMENT_FEE: '物业管理费',
  WATER: '水费',
  ELECTRICITY: '电费',
  EV_CHARGING_ELECTRICITY: '充电车位电费',
  GAS: '燃气费',
  PARKING_RENT: '车位租金',
  PARKING_MANAGEMENT_FEE: '车位管理费',
  REPAIR: '设施维修费',
  UTILITY_ADJUSTMENT: '水电补差费'
}

const invoiceType = ref('VAT_NORMAL')
const title = ref('')
const allocations = ref<InvoiceableAllocationItem[]>([])
const selectedIds = ref<number[]>([])
const loadingAllocations = ref(false)
const manualAllocationId = ref('')
const manualAmount = ref('')
const loading = ref(false)
const errorMessage = ref('')

const selectedAllocations = computed(() =>
  allocations.value.filter((a) => selectedIds.value.includes(a.allocationId))
)

const totalSelectedAmount = computed(() =>
  selectedAllocations.value.reduce(
    (sum, a) => sum + Number(a.remainingInvoiceableAmount || 0),
    0
  )
)

function formatDate(val?: string | null) {
  if (!val) return '-'
  const s = String(val)
  return s.length >= 10 ? s.slice(0, 10) : s
}

function toggleAllocation(id: number) {
  if (selectedIds.value.includes(id)) {
    selectedIds.value = selectedIds.value.filter((x) => x !== id)
  } else {
    selectedIds.value = [...selectedIds.value, id]
  }
}

function selectAll() {
  if (selectedIds.value.length === allocations.value.length) {
    selectedIds.value = []
  } else {
    selectedIds.value = allocations.value.map((a) => a.allocationId)
  }
}

async function fetchInvoiceable() {
  loadingAllocations.value = true
  try {
    const res = await listInvoiceableAllocations()
    const list = Array.isArray(res?.items) ? res.items : []
    allocations.value = list
    if (list.length > 0 && selectedIds.value.length === 0) {
      selectedIds.value = [list[0].allocationId]
    }
  } catch {
    allocations.value = []
  } finally {
    loadingAllocations.value = false
  }
}

async function submit() {
  if (!title.value.trim()) {
    errorMessage.value = '请输入发票抬头名称'
    return
  }

  let items: Array<{ allocationId: number; amount: number }> = []
  let requestedAmount = 0

  if (allocations.value.length > 0) {
    if (selectedAllocations.value.length === 0) {
      errorMessage.value = '请至少勾选一笔可开票已缴收款明细'
      return
    }
    items = selectedAllocations.value.map((a) => ({
      allocationId: a.allocationId,
      amount: Number(a.remainingInvoiceableAmount)
    }))
    requestedAmount = Number(totalSelectedAmount.value.toFixed(2))
  } else {
    if (!manualAmount.value.trim() || Number(manualAmount.value) <= 0) {
      errorMessage.value = '请输入有效的开票金额'
      return
    }
    requestedAmount = Number(manualAmount.value)
    items = [
      {
        allocationId: Number(manualAllocationId.value || 1),
        amount: requestedAmount
      }
    ]
  }

  loading.value = true
  errorMessage.value = ''
  try {
    await applyInvoice({
      invoiceType: invoiceType.value,
      title: title.value.trim(),
      requestedAmount,
      items
    })
    uni.showToast({ title: '开票申请已提交', icon: 'success' })
    uni.navigateTo({ url: '/pages/invoice/list' })
  } catch (err: any) {
    errorMessage.value = err?.message || '申请开票失败'
  } finally {
    loading.value = false
  }
}

onShow(() => {
  void fetchInvoiceable()
})
</script>

<template>
  <view class="m-page">
    <view class="m-head-row">
      <view>
        <view class="m-page-title">提交开票申请</view>
        <view class="m-page-sub">勾选已核销收款明细自动汇总额度，系统将实时校验并预占开票配额</view>
      </view>
    </view>

    <!-- Selectable Invoiceable Allocations -->
    <view class="m-card alloc-card">
      <view class="m-card-top">
        <text class="m-card-title alloc-title">可开票收款（{{ allocations.length }} 笔）</text>
        <text v-if="allocations.length > 1" class="alloc-all-btn" @click="selectAll">
          {{ selectedIds.length === allocations.length ? '取消全选' : '全选' }}
        </text>
      </view>

      <view v-if="loadingAllocations" class="alloc-empty">正在加载您的可开票核销明细...</view>
      <view v-else-if="allocations.length === 0" class="alloc-empty">
        暂无待开票的已缴核销记录（押金不计入开票额度），您也可手动填写核销编号提交。
      </view>
      <view v-else class="alloc-list">
        <view
          v-for="a in allocations"
          :key="a.allocationId"
          class="alloc-item"
          :class="{ 'is-selected': selectedIds.includes(a.allocationId) }"
          @click="toggleAllocation(a.allocationId)"
        >
          <view class="alloc-check" :class="{ 'is-checked': selectedIds.includes(a.allocationId) }">
            {{ selectedIds.includes(a.allocationId) ? '✓' : '' }}
          </view>
          <view class="alloc-info">
            <view class="alloc-top-line">
              <text class="alloc-charge">{{ CHARGE_TYPE_LABEL[a.chargeType] || a.chargeType }}</text>
              <text class="alloc-amt">¥{{ Number(a.remainingInvoiceableAmount).toFixed(2) }}</text>
            </view>
            <view class="alloc-sub-line">
              <text>{{ a.receivableNo }} · 核销 #{{ a.allocationId }}</text>
              <text>入账 {{ formatDate(a.allocatedAt) }}</text>
            </view>
          </view>
        </view>
      </view>
    </view>

    <!-- Invoice Header & Submit Form -->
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
        <input v-model="title" class="m-input" placeholder="输入企业或个人抬头" />
      </view>

      <template v-if="allocations.length === 0">
        <view class="m-field">
          <text class="m-label">关联核销收款编号</text>
          <input v-model="manualAllocationId" class="m-input" placeholder="输入已核销收款明细编号（例如 984101）" />
        </view>
        <view class="m-field">
          <text class="m-label">申请开票金额（元）</text>
          <input v-model="manualAmount" class="m-input" placeholder="输入开票金额" />
        </view>
      </template>

      <view v-else class="summary-bar">
        <text class="summary-label">已选 {{ selectedAllocations.length }} 笔合计</text>
        <text class="summary-val">¥{{ totalSelectedAmount.toFixed(2) }}</text>
      </view>

      <view v-if="errorMessage" class="m-error" style="margin-bottom: 0">{{ errorMessage }}</view>

      <button class="m-btn-primary" :disabled="loading" @click="submit">
        {{ loading ? '提交审核中...' : '提交开票申请' }}
      </button>
    </view>
  </view>
</template>

<style scoped>
.alloc-card {
  margin-bottom: 20rpx;
}
.alloc-title {
  font-size: 27rpx !important;
  white-space: nowrap;
}
.alloc-all-btn {
  font-size: 23rpx;
  font-weight: 600;
  color: var(--m-accent, #0f766e);
  white-space: nowrap;
  flex-shrink: 0;
}
.alloc-empty {
  font-size: 23rpx;
  color: var(--m-ink-muted, #627069);
  line-height: 1.5;
  padding: 8rpx 0;
}
.alloc-list {
  display: flex;
  flex-direction: column;
  gap: 12rpx;
  margin-top: 8rpx;
}
.alloc-item {
  display: flex;
  align-items: center;
  gap: 16rpx;
  padding: 16rpx 18rpx;
  border-radius: 16rpx;
  border: 1px solid var(--m-border, #dfe4e1);
  background: var(--m-surface-subtle, #f7f9f8);
}
.alloc-item.is-selected {
  border-color: var(--m-accent, #0f766e);
  background: #f0fdfa;
}
.alloc-check {
  width: 36rpx;
  height: 36rpx;
  border-radius: 999rpx;
  border: 2rpx solid #cbd5e1;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 22rpx;
  font-weight: 700;
  color: #ffffff;
  flex-shrink: 0;
}
.alloc-check.is-checked {
  background: var(--m-accent, #0f766e);
  border-color: var(--m-accent, #0f766e);
}
.alloc-info {
  flex: 1;
  min-width: 0;
}
.alloc-top-line {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10rpx;
}
.alloc-charge {
  font-size: 26rpx;
  font-weight: 700;
  color: var(--m-ink, #141b18);
  white-space: nowrap;
}
.alloc-amt {
  font-size: 28rpx;
  font-weight: 700;
  color: var(--m-accent, #0f766e);
  white-space: nowrap;
}
.alloc-sub-line {
  margin-top: 6rpx;
  display: flex;
  flex-direction: column;
  gap: 4rpx;
  font-size: 21rpx;
  color: var(--m-ink-muted, #627069);
}
.summary-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12rpx;
  padding: 16rpx 20rpx;
  border-radius: 14rpx;
  background: #f0fdfa;
  border: 1px solid #ccfbf1;
}
.summary-label {
  font-size: 23rpx;
  color: #115e59;
  font-weight: 600;
  white-space: nowrap;
}
.summary-val {
  font-size: 30rpx;
  font-weight: 800;
  color: #0f766e;
  white-space: nowrap;
}
</style>
