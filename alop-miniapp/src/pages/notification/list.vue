<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listNotifications, markNotificationRead } from '@/api/notification'
import { isLoggedIn } from '@/utils/authGuard'

const loggedIn = ref(false)
const items = ref<any[]>([])
const errorMessage = ref('')

async function fetchList() {
  loggedIn.value = isLoggedIn()
  errorMessage.value = ''
  if (!loggedIn.value) {
    items.value = []
    return
  }
  try {
    const res = await listNotifications()
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '获取消息失败'
  }
}

async function readItem(id: number | string) {
  try {
    await markNotificationRead(Number(id))
    fetchList()
  } catch (err: any) {
    errorMessage.value = err?.message || '标记已读失败'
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
      <text class="msg-title">消息</text>
      <text class="msg-sub">看房提醒、账单出账与电子合同动态</text>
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
        <view v-for="n in items" :key="n.notificationId" class="m-card">
          <view class="m-card-top">
            <text class="m-card-title">{{ n.ruleCode || n.category }}</text>
            <text class="m-badge" :class="{ 'm-badge-info': n.status !== 'READ' }">
              {{ n.status === 'READ' ? '已读' : '未读' }}
            </text>
          </view>
          <view class="m-meta">单号 {{ n.messageNo }} · {{ n.businessType }} #{{ n.businessId }}</view>
          <view class="m-meta">{{ n.createdAt }}</view>
          <button
            v-if="n.status !== 'READ'"
            class="m-btn-secondary"
            style="margin-top: 18rpx; height: 76rpx; line-height: 76rpx; font-size: 25rpx"
            @click="readItem(n.notificationId)"
          >
            标记已读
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
  display: flex;
  flex-direction: column;
  gap: 8rpx;
}
.msg-title {
  font-size: 44rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  letter-spacing: -1rpx;
}
.msg-sub {
  font-size: 24rpx;
  color: var(--m-ink-muted, #7c8b86);
}
.msg-body {
  padding: 8rpx 30rpx 0;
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
