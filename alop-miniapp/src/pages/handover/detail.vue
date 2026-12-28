<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import {
  confirmHandover,
  getHandover,
  listAgreementHandovers,
  listHandoverItems
} from '@/api/agreement'

const STATUS_LABEL: Record<string, string> = {
  DRAFT: '草稿待发起',
  PENDING: '待验收',
  IN_PROGRESS: '验收中',
  PENDING_CONFIRMATION: '待租客确认',
  COMPLETED: '已完成',
  SIGNED: '已签字归档',
  CANCELLED: '已取消'
}

const ITEM_TYPE_LABEL: Record<string, string> = {
  WATER_METER: '水表抄表',
  ELECTRIC_METER: '电表抄表',
  GAS_METER: '燃气抄表',
  DAMAGE: '房屋损耗',
  CLEANING: '保洁费',
  KEY_CARD: '门禁/钥匙',
  OTHER: '其他费用'
}

const handoverId = ref('')
const agreementId = ref('')
const handovers = ref<any[]>([])
const loading = ref(false)
const confirmingId = ref<number | null>(null)
const remarkMap = ref<Record<number, string>>({})
const errorMessage = ref('')

function canConfirm(ho: any) {
  return ho?.status === 'IN_PROGRESS' || ho?.status === 'PENDING_CONFIRMATION'
}

function formatDateTime(val: string | null | undefined) {
  if (!val) return '-'
  const s = String(val).replace('T', ' ').replace('Z', '')
  return s.length >= 16 ? s.slice(0, 16) : s
}

async function loadByAgreement(agId: string) {
  loading.value = true
  errorMessage.value = ''
  try {
    const res = await listAgreementHandovers(agId)
    handovers.value = Array.isArray(res?.items) ? res.items : []
  } catch (err: any) {
    handovers.value = []
    errorMessage.value = err?.message || '获取合同交接单失败'
  } finally {
    loading.value = false
  }
}

async function loadByHandoverId() {
  if (!handoverId.value.trim()) return
  loading.value = true
  errorMessage.value = ''
  try {
    const [ho, itemsRes] = await Promise.all([
      getHandover(handoverId.value.trim()),
      listHandoverItems(handoverId.value.trim()).catch(() => ({ items: [] }))
    ])
    const items = Array.isArray(itemsRes?.items) ? itemsRes.items : []
    const totalAmount = items.reduce((s: number, i: any) => s + Number(i.amount || 0), 0)
    handovers.value = ho ? [{ ...ho, totalAmount, items }] : []
  } catch (err: any) {
    handovers.value = []
    errorMessage.value = err?.message || '获取交接单失败'
  } finally {
    loading.value = false
  }
}

async function executeConfirm(ho: any) {
  const id = Number(ho.handoverId)
  if (!id || confirmingId.value !== null) return
  confirmingId.value = id
  errorMessage.value = ''
  try {
    const remark = (remarkMap.value[id] || '').trim() || '租客核对水电读数与验收项无误，确认签字归档'
    const updated = await confirmHandover(id, { remark })
    handovers.value = handovers.value.map((row) =>
      Number(row.handoverId) === id ? { ...row, ...updated } : row
    )
    uni.showToast({ title: '交接单已确认归档', icon: 'success' })
  } catch (err: any) {
    const msg = err?.message || '确认交接单失败'
    errorMessage.value = msg
    uni.showToast({ title: msg, icon: 'none' })
  } finally {
    confirmingId.value = null
  }
}

function handleConfirmClick(ho: any) {
  const amtText = Number(ho.totalAmount || 0) > 0
    ? `，抄表及验收费用合计 ¥${Number(ho.totalAmount).toFixed(2)}`
    : ''
  uni.showModal({
    title: '确认房屋交接单',
    content: `确认交接单 ${ho.handoverNo} 的水电抄表与查验明细无误${amtText}？确认后状态将归档为「已完成」。`,
    confirmText: '确认归档',
    cancelText: '再核对',
    success: (res) => {
      if (res.confirm) {
        void executeConfirm(ho)
      }
    }
  })
}

function typeLabel(t: string) {
  if (t === 'MOVE_IN') return '入住交房验收'
  if (t === 'MOVE_OUT') return '退租收房验收'
  return t || '房屋交接'
}

onLoad((query) => {
  if (query?.agreementId) {
    agreementId.value = String(query.agreementId)
    loadByAgreement(agreementId.value)
  } else if (query?.id) {
    handoverId.value = String(query.id)
    loadByHandoverId()
  }
})
</script>

<template>
  <view class="m-page">
    <view class="m-head-row">
      <view>
        <view class="m-page-title">房屋交接与水电抄表</view>
        <view class="m-page-sub">
          {{ agreementId ? `已自动加载合同 #${agreementId} 的入驻与退租查验记录` : '支持按交接单 ID 查询查验与水电读数' }}
        </view>
      </view>
      <text v-if="handovers.length > 0" class="m-badge">{{ handovers.length }} 份</text>
    </view>

    <view v-if="!agreementId" class="m-card search-row">
      <input v-model="handoverId" class="m-input" style="flex: 1" placeholder="输入交接单 ID（示例：988903）" />
      <button class="m-btn-sm" style="height: 84rpx; line-height: 84rpx" @click="loadByHandoverId">查询</button>
    </view>

    <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>
    <view v-if="loading && handovers.length === 0" class="m-empty">正在加载交接单与水电明细...</view>
    <view v-else-if="!loading && handovers.length === 0 && !errorMessage" class="m-empty">
      {{ agreementId ? '当前合同暂未生成入驻或退租交接单' : '输入交接单 ID 查看入驻/退租查验记录' }}
    </view>

    <view v-for="ho in handovers" :key="ho.handoverId" class="m-card ho-card">
      <view class="m-card-top">
        <view>
          <text class="m-card-title">{{ ho.handoverNo }}</text>
          <text class="ho-type-tag">{{ typeLabel(ho.handoverType) }}</text>
        </view>
        <text
          class="m-badge"
          :class="{
            'ho-badge-done': ho.status === 'COMPLETED' || ho.status === 'SIGNED',
            'ho-badge-warn': ho.status === 'PENDING_CONFIRMATION' || ho.status === 'IN_PROGRESS'
          }"
        >
          {{ STATUS_LABEL[ho.status] || ho.status }}
        </text>
      </view>

      <view class="m-kv-list">
        <view class="m-kv-row">
          <text class="m-kv-label">关联合同 ID</text>
          <text class="m-kv-val">#{{ ho.agreementId }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">签字文件凭证</text>
          <text class="m-kv-val">
            {{ ho.signedFileId ? `文件 #${ho.signedFileId}` : (ho.status === 'COMPLETED' ? '租客已在线签字确认' : '待双方签字归档') }}
          </text>
        </view>
        <view v-if="ho.completedAt" class="m-kv-row">
          <text class="m-kv-label">确认归档时间</text>
          <text class="m-kv-val">{{ formatDateTime(ho.completedAt) }}</text>
        </view>
        <view v-if="Number(ho.totalAmount || 0) > 0" class="m-kv-row">
          <text class="m-kv-label">抄表/验收费用合计</text>
          <text class="m-amount" style="font-size: 30rpx">¥{{ Number(ho.totalAmount).toFixed(2) }}</text>
        </view>
      </view>

      <view v-if="Array.isArray(ho.items) && ho.items.length > 0" class="items-box">
        <text class="items-head">水电抄表与损耗明细（{{ ho.items.length }} 项）</text>
        <view v-for="it in ho.items" :key="it.id" class="item-row">
          <view class="item-left">
            <text class="item-type">{{ ITEM_TYPE_LABEL[it.itemType] || it.itemType }}</text>
            <text class="item-name">{{ it.itemName }}</text>
          </view>
          <view class="item-right">
            <text v-if="it.beforeValue || it.afterValue" class="item-reading">
              {{ it.beforeValue ?? '-' }} → {{ it.afterValue ?? '-' }}
            </text>
            <text class="item-amt">¥{{ Number(it.amount || 0).toFixed(2) }}</text>
          </view>
        </view>
      </view>
      <view v-else class="items-empty">暂无抄表或损耗计费项</view>

      <!-- Online Tenant Confirmation Section -->
      <view v-if="canConfirm(ho)" class="confirm-box">
        <text class="confirm-tip">
          请核对以上水电燃气表底读数与费用明细；确认无误后点击下方按钮完成在线签字归档，同步留存审计凭证。
        </text>
        <input
          v-model="remarkMap[ho.handoverId]"
          class="m-input confirm-input"
          placeholder="可选：填写确认备注（如：水电表底核对无误）"
        />
        <button
          class="m-btn-primary confirm-btn"
          :disabled="confirmingId === ho.handoverId"
          @click="handleConfirmClick(ho)"
        >
          {{ confirmingId === ho.handoverId ? '正在签字归档...' : '核对无误，在线签字确认交接单' }}
        </button>
      </view>
      <view v-else-if="ho.status === 'COMPLETED' || ho.status === 'SIGNED'" class="confirmed-banner">
        已完成在线确认归档，相关水电抄表记录将作为退租押金结算依据。
      </view>
    </view>
  </view>
</template>

<style scoped>
.search-row {
  display: flex;
  align-items: center;
  gap: 14rpx;
  padding: 20rpx;
}
.ho-card {
  margin-bottom: 18rpx;
}
.ho-type-tag {
  display: block;
  font-size: 22rpx;
  color: var(--m-ink-muted, #627069);
  margin-top: 4rpx;
}
.ho-badge-done {
  background: #e6f7ee;
  color: #0f7644;
}
.ho-badge-warn {
  background: #e0f2fe;
  color: #0369a1;
}
.items-box {
  margin-top: 16rpx;
  padding-top: 14rpx;
  border-top: 1px dashed var(--m-border, #dfe4e1);
  display: flex;
  flex-direction: column;
  gap: 10rpx;
}
.items-head {
  font-size: 23rpx;
  font-weight: 700;
  color: var(--m-ink, #141b18);
  margin-bottom: 4rpx;
}
.item-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12rpx;
  padding: 12rpx 14rpx;
  border-radius: 12rpx;
  background: var(--m-surface-subtle, #f7f9f8);
}
.item-left {
  display: flex;
  flex-direction: column;
  gap: 4rpx;
}
.item-type {
  font-size: 20rpx;
  color: #0f766e;
  font-weight: 600;
}
.item-name {
  font-size: 24rpx;
  color: var(--m-ink, #141b18);
  font-weight: 600;
}
.item-right {
  text-align: right;
  display: flex;
  flex-direction: column;
  gap: 4rpx;
}
.item-reading {
  font-size: 21rpx;
  color: var(--m-ink-muted, #627069);
}
.item-amt {
  font-size: 25rpx;
  font-weight: 700;
  color: #0f172a;
}
.items-empty {
  margin-top: 12rpx;
  font-size: 22rpx;
  color: var(--m-ink-muted, #627069);
}
.confirm-box {
  margin-top: 18rpx;
  padding-top: 16rpx;
  border-top: 1px solid #edf2f0;
  display: flex;
  flex-direction: column;
  gap: 12rpx;
}
.confirm-tip {
  font-size: 22rpx;
  color: #475569;
  line-height: 1.5;
  background: #f0fdfa;
  border: 1rpx solid #ccfbf1;
  border-radius: 10rpx;
  padding: 12rpx 14rpx;
}
.confirm-input {
  font-size: 24rpx;
}
.confirm-btn {
  margin-top: 2rpx;
}
.confirmed-banner {
  margin-top: 16rpx;
  padding: 12rpx 14rpx;
  border-radius: 10rpx;
  background: #ecfdf5;
  color: #065f46;
  font-size: 22rpx;
  line-height: 1.45;
}
</style>
