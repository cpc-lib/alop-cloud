<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import {
  confirmWorkOrderQuote,
  getWorkOrder,
  getWorkOrderBillingSummary,
  type WorkOrderChargeSummary,
  type WorkOrderDispatchEvidence,
} from '@/api/workorder'

const detail = ref<any>(null)
const charge = ref<WorkOrderChargeSummary | null>(null)
const dispatch = ref<WorkOrderDispatchEvidence | null>(null)
const errorMessage = ref('')
const confirming = ref(false)
const currentId = ref('')

const isPaid = computed(() => charge.value?.chargeMode === 'PAID')
const canConfirmQuote = computed(() =>
  isPaid.value && (charge.value?.paymentStatus === 'QUOTED' || charge.value?.paymentStatus === 'PENDING_QUOTE'),
)
const canGoPay = computed(() =>
  isPaid.value && charge.value?.paymentStatus === 'BILLED',
)

const splitFileIds = (raw: string | null | undefined): string[] => {
  if (!raw) return []
  return raw.split(',').map((s) => s.trim()).filter(Boolean)
}

const beforePhotos = computed(() => splitFileIds(dispatch.value?.beforeFileIds))
const afterPhotos = computed(() => splitFileIds(dispatch.value?.afterFileIds))

const formatYuan = (val: number | string | null | undefined) => {
  const num = Number(val ?? 0)
  return `¥${Number.isFinite(num) ? num.toFixed(2) : '0.00'}`
}

const WORK_ORDER_STATUS_LABEL: Record<string, string> = {
  OPEN: '待处理',
  ASSIGNED: '已派单',
  IN_PROGRESS: '处理中',
  COMPLETED: '已完成',
  CLOSED: '已关闭',
  CANCELLED: '已取消',
}

const WORK_ORDER_TYPE_LABEL: Record<string, string> = {
  REPAIR: '设施报修',
  MAINTENANCE: '维修保养',
  INSPECTION: '巡检核验',
  SERVICE: '综合服务',
  CLEANING: '保洁服务',
}

const PRIORITY_LABEL: Record<string, string> = {
  LOW: '低优先级',
  MEDIUM: '普通',
  HIGH: '加急',
  URGENT: '紧急',
}

const paymentStatusLabel = (status: string) => {
  const map: Record<string, string> = {
    NOT_REQUIRED: '无需付款',
    PENDING_QUOTE: '待报价',
    QUOTED: '待确认报价',
    UNPAID: '待支付',
    BILLED: '已确认·待支付',
    PAID: '已支付',
    WAIVED: '已减免',
  }
  return map[status] || status
}

const loadAll = async (id: string) => {
  currentId.value = id
  errorMessage.value = ''
  try {
    detail.value = await getWorkOrder(id)
    try {
      const summary = await getWorkOrderBillingSummary(id)
      charge.value = summary?.charge ?? null
      dispatch.value = summary?.dispatch ?? null
    } catch {
      charge.value = null
      dispatch.value = null
    }
  } catch (err: any) {
    errorMessage.value = err?.message || '获取工单详情失败'
  }
}

const handleConfirmAndPay = async () => {
  if (!charge.value || !currentId.value || confirming.value) return
  confirming.value = true
  try {
    const updated = await confirmWorkOrderQuote(currentId.value, charge.value.version)
    charge.value = updated
    uni.showToast({ title: '报价已确认，正在前往支付', icon: 'none' })
    const query = updated.billId
      ? `billId=${updated.billId}&amount=${updated.totalAmount}&subject=${encodeURIComponent(`维修工单-${detail.value?.workOrderNo || currentId.value}`)}`
      : `workOrderId=${currentId.value}&amount=${updated.totalAmount}&subject=${encodeURIComponent(`维修工单-${detail.value?.workOrderNo || currentId.value}`)}`
    uni.navigateTo({ url: `/pages/payment/cashier?${query}` })
  } catch (err: any) {
    uni.showToast({ title: err?.message || '确认报价失败', icon: 'none' })
  } finally {
    confirming.value = false
  }
}

const goToPay = () => {
  if (!charge.value) return
  const query = charge.value.billId
    ? `billId=${charge.value.billId}&amount=${charge.value.totalAmount}&subject=${encodeURIComponent(`维修工单-${detail.value?.workOrderNo || currentId.value}`)}`
    : `workOrderId=${currentId.value}&amount=${charge.value.totalAmount}&subject=${encodeURIComponent(`维修工单-${detail.value?.workOrderNo || currentId.value}`)}`
  uni.navigateTo({ url: `/pages/payment/cashier?${query}` })
}

onLoad(async (query) => {
  if (!query?.id) return
  await loadAll(String(query.id))
})
</script>

<template>
  <view class="m-page wo-detail-page">
    <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>

    <view v-if="detail" class="wo-stack">
      <!-- Base Info -->
      <view class="m-card">
        <view class="m-card-top">
          <text class="m-card-title">{{ detail.workOrderNo }}</text>
          <text class="m-badge">{{ WORK_ORDER_STATUS_LABEL[detail.status] || detail.status }}</text>
        </view>
        <view class="m-kv-list">
          <view class="m-kv-row">
            <text class="m-kv-label">工单类型</text>
            <text class="m-kv-val">{{ WORK_ORDER_TYPE_LABEL[detail.workOrderType] || detail.workOrderType }}</text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">紧急程度</text>
            <text class="m-kv-val">{{ PRIORITY_LABEL[detail.priority] || detail.priority }}</text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">关联房源 ID</text>
            <text class="m-kv-val">{{ detail.resourceUnitId ?? '-' }}</text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">问题描述</text>
            <text class="m-kv-val">{{ detail.description || '-' }}</text>
          </view>
        </view>
      </view>

      <!-- Charge Mode & Quote Card -->
      <view class="m-card">
        <view class="m-card-top">
          <text class="m-card-title">费用判定与报价</text>
          <text
            v-if="charge"
            class="wo-mode-tag"
            :class="isPaid ? 'is-paid' : 'is-free'"
          >
            {{ isPaid ? '需付款' : '无需付款' }}
          </text>
          <text v-else class="wo-mode-tag is-pending">待判定</text>
        </view>

        <view v-if="charge" class="m-kv-list">
          <view class="m-kv-row">
            <text class="m-kv-label">支付状态</text>
            <text class="m-kv-val">{{ paymentStatusLabel(charge.paymentStatus) }}</text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">判定依据</text>
            <text class="m-kv-val">{{ charge.responsibilityReason || (isPaid ? '超保/人为损坏' : '质保期内/自然损耗') }}</text>
          </view>
          <view v-if="isPaid" class="m-kv-row">
            <text class="m-kv-label">材料费</text>
            <text class="m-kv-val">{{ formatYuan(charge.materialFee) }}</text>
          </view>
          <view v-if="isPaid" class="m-kv-row">
            <text class="m-kv-label">人工费</text>
            <text class="m-kv-val">{{ formatYuan(charge.laborFee) }}</text>
          </view>
          <view class="m-kv-row wo-total-row">
            <text class="m-kv-label">应付合计</text>
            <text class="wo-total-price" :class="isPaid ? 'is-paid' : 'is-free'">
              {{ isPaid ? formatYuan(charge.totalAmount) : '¥0.00（免费维修）' }}
            </text>
          </view>

          <view class="wo-tip-box">
            {{ isPaid
              ? '平台统一收款保障：请勿向维修师傅私下支付现金，确认报价后通过线上收银台支付。'
              : '本次报修属于免费维保范围，您无需支付任何费用。' }}
          </view>

          <button
            v-if="canConfirmQuote"
            class="wo-cta-btn"
            :disabled="confirming"
            @tap="handleConfirmAndPay"
          >
            {{ confirming ? '确认中...' : '确认报价并去支付' }}
          </button>
          <button
            v-else-if="canGoPay"
            class="wo-cta-btn"
            @tap="goToPay"
          >
            去支付 {{ formatYuan(charge.totalAmount) }}
          </button>
        </view>
        <view v-else class="wo-muted">工程师上门检测后将确认是否产生费用，暂无需付款。</view>
      </view>

      <!-- Before / After Evidence & Warranty -->
      <view class="m-card">
        <view class="m-card-top">
          <text class="m-card-title">维修前后照片与质保</text>
          <text v-if="dispatch" class="wo-warranty-badge">质保 {{ dispatch.warrantyDays }} 天</text>
        </view>

        <view v-if="dispatch" class="wo-evidence-section">
          <view class="wo-photo-group">
            <text class="wo-photo-title">维修前记录（{{ beforePhotos.length }}）</text>
            <view v-if="beforePhotos.length > 0" class="wo-photo-grid">
              <view v-for="fid in beforePhotos" :key="`b-${fid}`" class="wo-photo-chip">
                附件 #{{ fid }}
              </view>
            </view>
            <text v-else class="wo-muted">师傅到场打卡后上传维修前照片</text>
          </view>

          <view class="wo-photo-group">
            <text class="wo-photo-title">维修后记录（{{ afterPhotos.length }}）</text>
            <view v-if="afterPhotos.length > 0" class="wo-photo-grid">
              <view v-for="fid in afterPhotos" :key="`a-${fid}`" class="wo-photo-chip is-after">
                附件 #{{ fid }}
              </view>
            </view>
            <text v-else class="wo-muted">完工后将展示维修后验收照片</text>
          </view>
        </view>
        <view v-else class="wo-muted">暂未指派维修人员，接单后将同步上门记录。</view>
      </view>
    </view>

    <view v-else-if="!errorMessage" class="m-empty">正在加载工单详情...</view>
  </view>
</template>

<style scoped>
.wo-stack {
  display: flex;
  flex-direction: column;
  gap: 20rpx;
}

.wo-mode-tag {
  font-size: 22rpx;
  font-weight: 600;
  padding: 6rpx 16rpx;
  border-radius: 999rpx;
}

.wo-mode-tag.is-free {
  background: #e6f7ee;
  color: #0f7644;
}

.wo-mode-tag.is-paid {
  background: #fff2e8;
  color: #c2410c;
}

.wo-mode-tag.is-pending {
  background: #f1f5f9;
  color: #475569;
}

.wo-total-row {
  border-top: 1rpx solid #edf2f7;
  padding-top: 16rpx;
  margin-top: 8rpx;
}

.wo-total-price {
  font-size: 32rpx;
  font-weight: 700;
}

.wo-total-price.is-paid {
  color: #c2410c;
}

.wo-total-price.is-free {
  color: #0f7644;
}

.wo-tip-box {
  margin-top: 16rpx;
  padding: 16rpx;
  border-radius: 12rpx;
  background: #f8fafc;
  color: #475569;
  font-size: 24rpx;
  line-height: 1.5;
}

.wo-cta-btn {
  margin-top: 20rpx;
  background: #0f172a;
  color: #ffffff;
  border-radius: 14rpx;
  font-size: 28rpx;
  font-weight: 600;
  padding: 18rpx 0;
  line-height: 1.3;
}

.wo-warranty-badge {
  font-size: 22rpx;
  color: #0369a1;
  background: #e0f2fe;
  padding: 4rpx 14rpx;
  border-radius: 999rpx;
}

.wo-evidence-section {
  display: flex;
  flex-direction: column;
  gap: 18rpx;
}

.wo-photo-group {
  display: flex;
  flex-direction: column;
  gap: 10rpx;
}

.wo-photo-title {
  font-size: 26rpx;
  font-weight: 600;
  color: #1e293b;
}

.wo-photo-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
}

.wo-photo-chip {
  font-size: 24rpx;
  padding: 10rpx 20rpx;
  border-radius: 10rpx;
  background: #f1f5f9;
  color: #334155;
  border: 1rpx solid #e2e8f0;
}

.wo-photo-chip.is-after {
  background: #ecfdf5;
  color: #065f46;
  border-color: #a7f3d0;
}

.wo-muted {
  font-size: 24rpx;
  color: #64748b;
  line-height: 1.5;
}
</style>
