<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listNotifications, markNotificationRead } from '@/api/notification'
import { isLoggedIn } from '@/utils/authGuard'
import { syncMessageTabBadge } from '@/utils/tabBadge'

const RULE_TITLE: Record<string, string> = {
  BILL_DUE_SOON: '账单即将到期提醒',
  BILL_ISSUED: '新账单出账通知',
  BILL_OVERDUE: '账单逾期提醒',
  WORK_ORDER_QUOTED: '报修工单已出具报价',
  WORK_ORDER_COMPLETED: '报修工单完工待验收',
  AGREEMENT_SIGNED: '电子合同签署完成',
  AGREEMENT_EXPIRING: '合同即将到期提醒',
  DEPOSIT_TOP_UP: '续租押金补差通知',
  PAYMENT_SUCCEEDED: '在线支付成功通知',
  INVOICE_ISSUED: '电子发票已开具（点击查看与下载 PDF）',
  INVOICE_RED_FLUSHED: '电子发票已红冲作废',
  VIEWING_CONFIRMED: '看房预约已确认',
  INVOICE: '电子发票动态',
  BILLING: '账单与缴费动态',
  OPERATIONS: '物业报修动态',
  AGREEMENT: '合同履约动态',
  FINANCE: '资金与押金动态',
  SYSTEM: '平台系统通知'
}

const BUSINESS_TYPE_LABEL: Record<string, string> = {
  BILL: '租金/费用账单',
  WORK_ORDER: '物业报修工单',
  AGREEMENT: '电子租赁合同',
  INVOICE: '电子发票',
  RESERVATION: '房源预订',
  VIEWING: '看房预约',
  PAYMENT: '支付交易',
  DEPOSIT: '履约押金'
}

const loggedIn = ref(false)
const items = ref<any[]>([])
const markingAll = ref(false)
const errorMessage = ref('')

const unreadItems = computed(() => items.value.filter((n) => n.status !== 'READ'))

function formatDateTime(val?: string) {
  if (!val) return '-'
  const s = String(val).replace('T', ' ').replace('Z', '')
  return s.length >= 16 ? s.slice(0, 16) : s
}

function resolveBusinessUrl(n: any): string | null {
  const bType = String(n?.businessType || '').toUpperCase()
  const bId = n?.businessId
  if (bType === 'WORK_ORDER' && bId) return `/pages/workorder/detail?id=${bId}`
  if (bType === 'BILL' && bId) return `/pages/bill/detail?id=${bId}`
  if (bType === 'AGREEMENT' && bId) return `/pages/agreement/detail?id=${bId}`
  if (bType === 'DEPOSIT' && bId) return `/pages/agreement/detail?id=${bId}`
  if (bType === 'INVOICE') return '/pages/invoice/list'
  if (bType === 'RESERVATION') return '/pages/reservation/list'
  if (bType === 'VIEWING') return '/pages/viewing/list'
  return null
}

async function fetchList() {
  loggedIn.value = isLoggedIn()
  errorMessage.value = ''
  if (!loggedIn.value) {
    items.value = []
    syncMessageTabBadge(0)
    return
  }
  try {
    const res = await listNotifications()
    items.value = Array.isArray(res) ? res : []
    syncMessageTabBadge(unreadItems.value.length)
  } catch (err: any) {
    errorMessage.value = err?.message || '获取消息失败'
  }
}

async function readItem(id: number | string) {
  try {
    await markNotificationRead(Number(id))
    await fetchList()
  } catch (err: any) {
    errorMessage.value = err?.message || '标记已读失败'
  }
}

async function openMessageTarget(n: any) {
  const targetUrl = resolveBusinessUrl(n)
  if (n.status !== 'READ') {
    await markNotificationRead(Number(n.notificationId)).catch(() => null)
    n.status = 'READ'
    syncMessageTabBadge(unreadItems.value.length)
  }
  if (targetUrl) {
    uni.navigateTo({ url: targetUrl })
  }
}

async function markAllRead() {
  if (markingAll.value || unreadItems.value.length === 0) return
  markingAll.value = true
  try {
    await Promise.all(
      unreadItems.value.map((n) => markNotificationRead(Number(n.notificationId)).catch(() => null))
    )
    uni.showToast({ title: '已全部标为已读', icon: 'success' })
    await fetchList()
  } finally {
    markingAll.value = false
  }
}

function goLogin() {
  uni.navigateTo({ url: '/pages/login/index' })
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="msg-page">
    <view class="msg-head">
      <view class="msg-head-row">
        <view class="msg-head-copy">
          <text class="msg-title">消息</text>
          <text class="msg-sub">看房、账单、报修与合同动态</text>
        </view>
        <button
          v-if="loggedIn && unreadItems.length > 0"
          class="m-btn-sm msg-head-btn"
          :disabled="markingAll"
          @click="markAllRead"
        >
          {{ markingAll ? '处理中...' : '全部已读' }}
        </button>
      </view>
    </view>

    <view class="msg-body">
      <view v-if="!loggedIn" class="guest-card">
        <view class="guest-icon-well">
          <image class="guest-icon" src="/static/tabs/bell-active.png" mode="aspectFit" />
        </view>
        <view class="guest-title">登录后接收租住消息</view>
        <view class="guest-desc">实时同步预约带看确认、租金到期提醒、开票完成与物业报修进度</view>
        <button class="m-btn-primary" @click="goLogin">立即登录</button>
      </view>

      <template v-else>
        <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>
        <view v-if="items.length === 0" class="m-empty">暂无新消息，所有事项均已处理完毕</view>
        <view
          v-for="n in items"
          :key="n.notificationId"
          class="m-card"
          @click="openMessageTarget(n)"
        >
          <view class="m-card-top">
            <view class="msg-title-wrap">
              <text v-if="n.status !== 'READ'" class="msg-unread-dot" />
              <text class="m-card-title msg-card-title">{{ RULE_TITLE[n.ruleCode] || RULE_TITLE[n.category] || n.ruleCode || n.category || '租住消息' }}</text>
            </view>
            <text class="m-badge msg-badge" :class="{ 'm-badge-info': n.status !== 'READ' }">
              {{ n.status === 'READ' ? '已读' : '未读' }}
            </text>
          </view>
          <view class="m-meta">
            {{ BUSINESS_TYPE_LABEL[n.businessType] || n.businessType || '业务动态' }}
            {{ n.businessId ? `#${n.businessId}` : '' }} · {{ n.messageNo }}
          </view>
          <view class="msg-foot">
            <text class="msg-time">{{ formatDateTime(n.createdAt) }}</text>
            <text v-if="resolveBusinessUrl(n)" class="msg-link">查看详情 ›</text>
          </view>
          <button
            v-if="n.status !== 'READ'"
            class="m-btn-secondary"
            style="margin-top: 16rpx; height: 72rpx; line-height: 72rpx; font-size: 24rpx"
            @click.stop="readItem(n.notificationId)"
          >
            仅标为已读
          </button>
        </view>
      </template>
    </view>
  </view>
</template>

<style scoped>
.msg-page {
  min-height: 100vh;
  background: var(--m-bg, #f6f7f6);
  padding-bottom: calc(64rpx + env(safe-area-inset-bottom));
}
.msg-head {
  padding: calc(36rpx + env(safe-area-inset-top)) 30rpx 22rpx;
}
.msg-head-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16rpx;
}
.msg-head-copy {
  flex: 1;
  min-width: 0;
}
.msg-head-btn {
  white-space: nowrap;
  flex-shrink: 0;
}
.msg-title-wrap {
  display: flex;
  align-items: center;
  gap: 10rpx;
  flex: 1;
  min-width: 0;
}
.msg-unread-dot {
  width: 14rpx;
  height: 14rpx;
  border-radius: 999rpx;
  background: #ef4444;
  flex-shrink: 0;
}
.msg-card-title {
  font-size: 27rpx !important;
  flex: 1;
  min-width: 0;
}
.msg-badge {
  white-space: nowrap;
  flex-shrink: 0;
}
.msg-title {
  display: block;
  font-size: 44rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  letter-spacing: -1rpx;
}
.msg-sub {
  display: block;
  margin-top: 8rpx;
  font-size: 24rpx;
  color: var(--m-ink-muted, #7c8b86);
}
.msg-body {
  padding: 8rpx 30rpx 0;
}
.msg-foot {
  margin-top: 12rpx;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12rpx;
}
.msg-time {
  font-size: 22rpx;
  color: var(--m-ink-muted, #7c8b86);
  white-space: nowrap;
}
.msg-link {
  font-size: 23rpx;
  font-weight: 600;
  color: var(--m-accent, #0f766e);
  white-space: nowrap;
  flex-shrink: 0;
}
.guest-card {
  background: var(--m-surface, #ffffff);
  border-radius: 32rpx;
  padding: 56rpx 36rpx 44rpx;
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  box-shadow: var(--m-shadow-card);
}
.guest-icon-well {
  width: 112rpx;
  height: 112rpx;
  border-radius: 36rpx;
  background: var(--m-accent-soft, #e9f4f2);
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 24rpx;
}
.guest-icon {
  width: 52rpx;
  height: 52rpx;
}
.guest-title {
  font-size: 34rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
}
.guest-desc {
  margin: 12rpx 0 36rpx;
  font-size: 25rpx;
  line-height: 1.6;
  color: var(--m-ink-secondary, #4c5b56);
}
</style>
