<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getHandover, listAgreementHandovers, listHandoverItems } from '@/api/agreement'

const STATUS_LABEL: Record<string, string> = {
  PENDING: '待验收',
  IN_PROGRESS: '验收中',
  COMPLETED: '已完成',
  SIGNED: '已签字归档'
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
const errorMessage = ref('')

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
        <text class="m-badge">{{ STATUS_LABEL[ho.status] || ho.status }}</text>
      </view>

      <view class="m-kv-list">
        <view class="m-kv-row">
          <text class="m-kv-label">关联合同 ID</text>
          <text class="m-kv-val">#{{ ho.agreementId }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">签字文件凭证</text>
          <text class="m-kv-val">{{ ho.signedFileId ? `文件 #${ho.signedFileId}` : '待双方签字归档' }}</text>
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
</style>
