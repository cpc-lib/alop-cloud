<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import {
  confirmWorkOrderQuote,
  getWorkOrder,
  getWorkOrderBillingSummary,
  rejectWorkOrderQuote,
  verifyAndRateWorkOrder,
  type WorkOrderChargeSummary,
  type WorkOrderDispatchEvidence,
  type WorkOrderVerificationSummary,
} from '@/api/workorder'

const detail = ref<any>(null)
const charge = ref<WorkOrderChargeSummary | null>(null)
const dispatch = ref<WorkOrderDispatchEvidence | null>(null)
const verification = ref<WorkOrderVerificationSummary | null>(null)
const errorMessage = ref('')
const confirming = ref(false)
const rejecting = ref(false)
const showRejectBox = ref(false)
const rejectReason = ref('')
const verifying = ref(false)
const rating = ref(5)
const verifyComment = ref('')
const currentId = ref('')

const isPaid = computed(() => charge.value?.chargeMode === 'PAID')
const quoteApprovalStatus = computed(() => charge.value?.quoteApprovalStatus || 'NOT_REQUIRED')
const isQuoteInternallyApproved = computed(
  () => quoteApprovalStatus.value === 'NOT_REQUIRED' || quoteApprovalStatus.value === 'APPROVED',
)
const isQuotePendingQuoteAction = computed(
  () => isPaid.value && (charge.value?.paymentStatus === 'QUOTED' || charge.value?.paymentStatus === 'PENDING_QUOTE'),
)
const canConfirmQuote = computed(() => isQuotePendingQuoteAction.value && isQuoteInternallyApproved.value)
const canRejectQuote = computed(() => isQuotePendingQuoteAction.value)
const canGoPay = computed(() => isPaid.value && (charge.value?.paymentStatus === 'BILLED' || charge.value?.paymentStatus === 'UNPAID'))
const canVerifyAndRate = computed(
  () =>
    !verification.value &&
    (detail.value?.status === 'COMPLETED' || detail.value?.status === 'WAITING_VERIFICATION'),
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

const formatDateTime = (val: string | null | undefined) => {
  if (!val) return '-'
  const s = String(val).replace('T', ' ').replace('Z', '')
  return s.length >= 16 ? s.slice(0, 16) : s
}

const WORK_ORDER_STATUS_LABEL: Record<string, string> = {
  OPEN: '待处理',
  ASSIGNED: '已派单',
  IN_PROGRESS: '处理中',
  WAITING_VERIFICATION: '待验收确认',
  COMPLETED: '已完成·待评价',
  CLOSED: '已验收关闭',
  CANCELLED: '已取消',
}

const WORK_ORDER_TYPE_LABEL: Record<string, string> = {
  REPAIR: '设施报修',
  MAINTENANCE: '维修保养',
  INSPECTION: '巡检核验',
  SERVICE: '综合服务',
  CLEANING: '保洁服务',
  RENOVATION: '装修改造',
  HANDOVER: '房屋交接',
  SECURITY: '安防事务',
  CUSTOMER_ISSUE: '租客诉求',
}

const PRIORITY_LABEL: Record<string, string> = {
  LOW: '低优先级',
  MEDIUM: '普通',
  HIGH: '加急',
  URGENT: '紧急',
}

const PAYER_TYPE_LABEL: Record<string, string> = {
  TENANT: '租客承担',
  OWNER: '业主承担',
  PLATFORM: '平台承担',
  PROPERTY: '物业承担',
}

const DISPATCH_STATUS_LABEL: Record<string, string> = {
  OFFERED: '待师傅抢单',
  POOL_OPEN: '待师傅抢单',
  ACCEPTED: '师傅已接单',
  ARRIVED: '已到场维修',
  COMPLETED: '已提交完工',
}

const QUOTE_APPROVAL_LABEL: Record<string, string> = {
  NOT_REQUIRED: '无需内部复核',
  PENDING_SUBMIT: '等待物业提交内部复核',
  RUNNING: '物业内部复核中',
  APPROVED: '物业内部已复核通过',
  REJECTED: '内部复核已退回',
  UNAVAILABLE: '复核状态同步中',
}

const RATING_TEXT: Record<number, string> = {
  1: '1分 · 很不满意',
  2: '2分 · 不满意',
  3: '3分 · 一般',
  4: '4分 · 比较满意',
  5: '5分 · 非常满意',
}

const paymentStatusLabel = (status: string) => {
  const map: Record<string, string> = {
    NOT_REQUIRED: '无需付款',
    PENDING_QUOTE: '待报价',
    QUOTED: '待租客确认报价',
    QUOTE_REJECTED: '已拒绝报价·待重新核价',
    UNPAID: '待支付',
    BILLED: '已确认报价·待支付',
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
      verification.value = summary?.verification ?? null
    } catch {
      charge.value = null
      dispatch.value = null
      verification.value = null
    }
  } catch (err: any) {
    errorMessage.value = err?.message || '获取工单详情失败'
  }
}

const handleConfirmAndPay = async () => {
  if (!charge.value || !currentId.value || confirming.value) return
  confirming.value = true
  try {
    let updated = await confirmWorkOrderQuote(currentId.value, charge.value.version)
    charge.value = updated
    // Poll briefly for async RabbitMQ back-write of BILL-WO-* -> work_order_charge.bill_id
    if (!updated.billId) {
      for (let i = 0; i < 6; i++) {
        await new Promise((r) => setTimeout(r, 500))
        try {
          const fresh = await getWorkOrderBillingSummary(currentId.value)
          if (fresh?.charge?.billId) {
            updated = fresh.charge
            charge.value = updated
            break
          }
        } catch {
          // ignore transient poll error
        }
      }
    }
    uni.showToast({
      title: updated.billId ? `已关联维修账单 #${updated.billId}，前往收银台` : '报价已确认，正在前往支付',
      icon: 'none',
    })
    const query = updated.billId
      ? `businessType=BILL&billId=${updated.billId}&businessId=${updated.billId}&amount=${updated.totalAmount}&subject=${encodeURIComponent(`维修账单-${detail.value?.workOrderNo || currentId.value}`)}`
      : `workOrderId=${currentId.value}&amount=${updated.totalAmount}&subject=${encodeURIComponent(`维修工单-${detail.value?.workOrderNo || currentId.value}`)}`
    uni.navigateTo({ url: `/pages/payment/cashier?${query}` })
  } catch (err: any) {
    uni.showToast({ title: err?.message || '确认报价失败', icon: 'none' })
  } finally {
    confirming.value = false
  }
}

const goToBillDetail = () => {
  if (!charge.value?.billId) return
  uni.navigateTo({ url: `/pages/bill/detail?id=${charge.value.billId}` })
}

const handleRejectQuote = async () => {
  if (!charge.value || !currentId.value || rejecting.value) return
  rejecting.value = true
  try {
    const reason = rejectReason.value.trim() || '对报价明细存疑，申请物业重新核价'
    const updated = await rejectWorkOrderQuote(currentId.value, charge.value.version, reason)
    charge.value = updated
    showRejectBox.value = false
    rejectReason.value = ''
    uni.showToast({ title: '已拒绝报价，物业将重新核价', icon: 'none' })
  } catch (err: any) {
    uni.showToast({ title: err?.message || '拒绝报价失败', icon: 'none' })
  } finally {
    rejecting.value = false
  }
}

const handleVerifyAndRate = async () => {
  if (!currentId.value || verifying.value) return
  verifying.value = true
  try {
    const res = await verifyAndRateWorkOrder(
      currentId.value,
      rating.value,
      verifyComment.value.trim() || '维修及时，问题已解决',
    )
    verification.value = res
    if (detail.value) {
      detail.value = { ...detail.value, status: res.status || 'CLOSED' }
    }
    uni.showToast({ title: '已确认验收并提交评价', icon: 'success' })
  } catch (err: any) {
    uni.showToast({ title: err?.message || '验收提交失败', icon: 'none' })
  } finally {
    verifying.value = false
  }
}

const goToPay = () => {
  if (!charge.value) return
  const query = charge.value.billId
    ? `businessType=BILL&billId=${charge.value.billId}&businessId=${charge.value.billId}&amount=${charge.value.totalAmount}&subject=${encodeURIComponent(`维修账单-${detail.value?.workOrderNo || currentId.value}`)}`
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
            <text class="m-kv-label">费用承担方</text>
            <text class="m-kv-val">{{ PAYER_TYPE_LABEL[charge.payerType] || charge.payerType }}</text>
          </view>
          <view v-if="isPaid" class="m-kv-row">
            <text class="m-kv-label">报价内部复核</text>
            <text class="wo-approval-pill" :class="isQuoteInternallyApproved ? 'is-ok' : 'is-wait'">
              {{ QUOTE_APPROVAL_LABEL[quoteApprovalStatus] || quoteApprovalStatus }}
            </text>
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
          <view v-if="charge.billId" class="m-kv-row" @tap="goToBillDetail">
            <text class="m-kv-label">关联维修账单</text>
            <text class="wo-bill-link">账单 #{{ charge.billId }} · 查看账单 ›</text>
          </view>
          <view class="m-kv-row wo-total-row">
            <text class="m-kv-label">应付合计</text>
            <text class="wo-total-price" :class="isPaid ? 'is-paid' : 'is-free'">
              {{ isPaid ? formatYuan(charge.totalAmount) : '¥0.00（免费维修）' }}
            </text>
          </view>

          <view v-if="isQuotePendingQuoteAction && !isQuoteInternallyApproved" class="wo-gate-warn">
            该报价正在等待物业内部复核通过，复核完成后将开放「确认报价并去支付」；如对报价有异议，也可先点击下方「拒绝报价」反馈。
          </view>

          <view v-else class="wo-tip-box">
            {{ isPaid
              ? '平台统一收款保障：请勿向维修师傅私下支付现金，确认报价后通过线上收银台支付。'
              : '本次报修属于免费维保范围，您无需支付任何费用。' }}
          </view>

          <view v-if="isQuotePendingQuoteAction" class="wo-action-row">
            <button
              class="wo-cta-btn wo-action-primary"
              :disabled="confirming || !canConfirmQuote"
              @tap="handleConfirmAndPay"
            >
              {{ confirming ? '确认中...' : (canConfirmQuote ? '同意报价并去支付' : '等待内部复核') }}
            </button>
            <button
              v-if="canRejectQuote"
              class="wo-reject-btn"
              :disabled="rejecting"
              @tap="showRejectBox = !showRejectBox"
            >
              {{ showRejectBox ? '取消' : '拒绝报价' }}
            </button>
          </view>

          <view v-if="showRejectBox && canRejectQuote" class="wo-reject-panel">
            <input
              v-model="rejectReason"
              class="m-input"
              placeholder="请填写拒绝原因（如：材料费偏高，申请重新核价）"
            />
            <button
              class="wo-reject-confirm"
              :disabled="rejecting"
              @tap="handleRejectQuote"
            >
              {{ rejecting ? '提交中...' : '确认拒绝当前报价' }}
            </button>
          </view>

          <view v-if="canGoPay" class="wo-action-row">
            <button
              class="wo-cta-btn wo-action-primary"
              @tap="goToPay"
            >
              {{ charge.billId ? `一键跳转账单收银台缴费 ${formatYuan(charge.totalAmount)}` : `去支付 ${formatYuan(charge.totalAmount)}` }}
            </button>
            <button
              v-if="charge.billId"
              class="wo-bill-btn"
              @tap="goToBillDetail"
            >
              查看账单
            </button>
          </view>
        </view>
        <view v-else class="wo-muted">工程师上门检测后将确认是否产生费用，暂无需付款。</view>
      </view>

      <!-- Before / After Evidence & Warranty -->
      <view class="m-card">
        <view class="m-card-top">
          <text class="m-card-title">维修照片与质保</text>
          <text v-if="dispatch" class="wo-warranty-badge">质保 {{ dispatch.warrantyDays }} 天</text>
        </view>

        <view v-if="dispatch" class="wo-evidence-section">
          <view class="m-kv-list">
            <view class="m-kv-row">
              <text class="m-kv-label">派单进度</text>
              <text class="m-kv-val">{{ DISPATCH_STATUS_LABEL[dispatch.status] || dispatch.status }}</text>
            </view>
            <view v-if="dispatch.arrivedAt" class="m-kv-row">
              <text class="m-kv-label">到场时间</text>
              <text class="m-kv-val wo-nowrap">{{ formatDateTime(dispatch.arrivedAt) }}</text>
            </view>
            <view v-if="dispatch.completedAt" class="m-kv-row">
              <text class="m-kv-label">完工时间</text>
              <text class="m-kv-val wo-nowrap">{{ formatDateTime(dispatch.completedAt) }}</text>
            </view>
          </view>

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

      <!-- Verification & Service Rating Card -->
      <view v-if="canVerifyAndRate || verification || detail.status === 'CLOSED'" class="m-card">
        <view class="m-card-top">
          <text class="m-card-title">完工验收与服务评价</text>
          <text class="wo-mode-tag" :class="verification || detail.status === 'CLOSED' ? 'is-free' : 'is-paid'">
            {{ verification || detail.status === 'CLOSED' ? '已验收评价' : '待您验收' }}
          </text>
        </view>

        <view v-if="verification" class="m-kv-list">
          <view class="m-kv-row">
            <text class="m-kv-label">服务评分</text>
            <text class="wo-stars-val">{{ '★'.repeat(verification.rating) }}{{ '☆'.repeat(5 - verification.rating) }}（{{ verification.rating }}分）</text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">评价内容</text>
            <text class="m-kv-val">{{ verification.comment || '维修验收通过' }}</text>
          </view>
          <view v-if="verification.verifiedAt" class="m-kv-row">
            <text class="m-kv-label">验收时间</text>
            <text class="m-kv-val">{{ formatDateTime(verification.verifiedAt) }}</text>
          </view>
        </view>

        <view v-else-if="canVerifyAndRate" class="wo-verify-form">
          <text class="wo-muted">维修已完工，请确认现场修复效果并给出服务评分（提交后工单将归档关闭）：</text>
          <view class="wo-star-row">
            <view
              v-for="s in [1, 2, 3, 4, 5]"
              :key="s"
              class="wo-star-chip"
              :class="{ 'is-active': rating >= s }"
              @tap="rating = s"
            >
              ★
            </view>
            <text class="wo-rating-hint">{{ RATING_TEXT[rating] }}</text>
          </view>
          <textarea
            v-model="verifyComment"
            class="m-textarea wo-verify-textarea"
            placeholder="请输入验收评价（如：响应迅速，龙头渗水已彻底修好）"
          />
          <button
            class="wo-cta-btn"
            :disabled="verifying"
            @tap="handleVerifyAndRate"
          >
            {{ verifying ? '提交验收中...' : '确认完工验收并评价' }}
          </button>
        </view>
        <view v-else class="wo-muted">工单已完成验收并归档关闭。</view>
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

.wo-approval-pill {
  font-size: 22rpx;
  font-weight: 600;
  padding: 4rpx 12rpx;
  border-radius: 8rpx;
}

.wo-approval-pill.is-ok {
  background: #ecfdf5;
  color: #047857;
}

.wo-approval-pill.is-wait {
  background: #fffbeb;
  color: #b45309;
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

.wo-gate-warn {
  margin-top: 16rpx;
  padding: 16rpx;
  border-radius: 12rpx;
  background: #fffbeb;
  border: 1rpx solid #fde68a;
  color: #92400e;
  font-size: 24rpx;
  line-height: 1.5;
}

.wo-action-row {
  display: flex;
  gap: 12rpx;
  margin-top: 18rpx;
  align-items: stretch;
}

.wo-cta-btn {
  margin-top: 16rpx;
  background: #0f172a;
  color: #ffffff;
  border-radius: 14rpx;
  font-size: 25rpx;
  font-weight: 600;
  padding: 18rpx 16rpx;
  line-height: 1.3;
  white-space: nowrap;
}

.wo-action-primary {
  flex: 1.5;
  margin-top: 0;
}

.wo-cta-btn[disabled] {
  opacity: 0.55;
}

.wo-bill-link {
  font-size: 25rpx;
  font-weight: 600;
  color: var(--m-accent, #0f766e);
  white-space: nowrap;
}

.wo-bill-btn {
  flex: 0.7;
  background: #f0fdfa;
  color: #0f766e;
  border: 1rpx solid #99f6e4;
  border-radius: 14rpx;
  font-size: 25rpx;
  font-weight: 600;
  padding: 18rpx 14rpx;
  line-height: 1.3;
  white-space: nowrap;
}

.wo-reject-btn {
  flex: 1;
  background: #fff1f2;
  color: #be123c;
  border: 1rpx solid #fecdd3;
  border-radius: 14rpx;
  font-size: 25rpx;
  font-weight: 600;
  padding: 18rpx 16rpx;
  line-height: 1.3;
  white-space: nowrap;
}

.wo-reject-panel {
  margin-top: 14rpx;
  padding: 16rpx;
  border-radius: 12rpx;
  background: #fff5f5;
  border: 1rpx solid #fecdd3;
  display: flex;
  flex-direction: column;
  gap: 12rpx;
}

.wo-reject-confirm {
  background: #be123c;
  color: #ffffff;
  border-radius: 12rpx;
  font-size: 26rpx;
  font-weight: 600;
  padding: 14rpx 0;
  line-height: 1.3;
}

.wo-warranty-badge {
  font-size: 22rpx;
  color: #0369a1;
  background: #e0f2fe;
  padding: 6rpx 14rpx;
  border-radius: 999rpx;
  white-space: nowrap;
  flex-shrink: 0;
}

.wo-nowrap {
  white-space: nowrap;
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

.wo-verify-form {
  display: flex;
  flex-direction: column;
  gap: 14rpx;
}

.wo-star-row {
  display: flex;
  align-items: center;
  gap: 10rpx;
}

.wo-star-chip {
  font-size: 40rpx;
  color: #cbd5e1;
  line-height: 1;
}

.wo-star-chip.is-active {
  color: #f59e0b;
}

.wo-rating-hint {
  margin-left: 8rpx;
  font-size: 24rpx;
  color: #b45309;
  font-weight: 600;
}

.wo-stars-val {
  font-size: 26rpx;
  color: #d97706;
  font-weight: 700;
}

.wo-verify-textarea {
  min-height: 120rpx;
}
</style>
