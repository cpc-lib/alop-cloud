<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { login } from '@/api/auth'
import { useAuthStore } from '@/store/auth'

const TAB_PAGES = [
  '/pages/home/index',
  '/pages/resource/list',
  '/pages/notification/list',
  '/pages/mine/index'
]

const account = ref('')
const password = ref('')
const redirectUrl = ref('')
const loading = ref(false)
const errorMessage = ref('')
const authStore = useAuthStore()

onLoad((query) => {
  if (query?.redirect) {
    try {
      redirectUrl.value = decodeURIComponent(String(query.redirect))
    } catch {
      redirectUrl.value = String(query.redirect)
    }
  }
})

function goHome() {
  uni.switchTab({ url: '/pages/home/index' })
}

async function handleSubmit() {
  if (!account.value.trim() || !password.value) {
    errorMessage.value = '请输入账号和密码'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    const res = await login({
      account: account.value.trim(),
      password: password.value
    })
    authStore.login(res.token)
    const defaultMembership = res.memberships?.find((m) => m.isDefault) ?? res.memberships?.[0]
    const resolvedTenantId = res.tenantId ?? defaultMembership?.tenantId
    if (resolvedTenantId !== undefined && resolvedTenantId !== null) {
      uni.setStorageSync('alop_tenant_id', String(resolvedTenantId))
    }
    const target = redirectUrl.value
    if (target && !TAB_PAGES.includes(target)) {
      uni.redirectTo({ url: target })
    } else if (target && TAB_PAGES.includes(target)) {
      uni.switchTab({ url: target })
    } else {
      uni.switchTab({ url: '/pages/home/index' })
    }
  } catch (err: any) {
    errorMessage.value = err?.message || '登录失败，请检查账号或密码'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <view class="login-page">
    <view class="hero-media">
      <image class="hero-img" src="/static/images/miniapp-hero-loft.jpg" mode="aspectFill" />
      <view class="hero-scrim" />
      <view class="back-btn m-glass-back" @click="goHome">
        <image class="back-icon" src="/static/icons/back-white.png" mode="aspectFit" />
      </view>
      <view class="brand-float">
        <view class="brand-badge">A</view>
        <text class="brand-name">ALOP Living</text>
      </view>
    </view>

    <view class="login-sheet">
      <view class="title">欢迎登录</view>
      <view class="desc">登录后即可预约看房、电子签约、账单缴费与开具电子发票。</view>

      <view class="form-stack">
        <view class="m-field">
          <text class="m-label">账号 / 手机号</text>
          <input
            v-model="account"
            class="m-input"
            placeholder="请输入账号或手机号"
          />
        </view>

        <view class="m-field">
          <text class="m-label">登录密码</text>
          <input
            v-model="password"
            class="m-input"
            password
            placeholder="请输入登录密码"
          />
        </view>

        <view v-if="errorMessage" class="m-error" style="margin-bottom: 0">{{ errorMessage }}</view>

        <button class="m-btn-primary" style="margin-top: 12rpx" :disabled="loading" @click="handleSubmit">
          {{ loading ? '正在登录...' : '登录' }}
        </button>
      </view>

      <view class="guest-link" @click="goHome">暂不登录，先去逛逛精选房源 ›</view>
    </view>
  </view>
</template>

<style scoped>
.login-page {
  min-height: 100vh;
  background: var(--m-surface, #ffffff);
}
.hero-media {
  position: relative;
  width: 100%;
  height: 440rpx;
  overflow: hidden;
  background: #10201d;
}
.hero-img {
  width: 100%;
  height: 100%;
  display: block;
}
.hero-scrim {
  position: absolute;
  inset: 0;
  background: linear-gradient(180deg, rgba(12, 22, 20, 0.36) 0%, rgba(12, 22, 20, 0.16) 50%, rgba(12, 22, 20, 0.62) 100%);
}
.back-btn {
  position: absolute;
  top: calc(32rpx + env(safe-area-inset-top));
  left: 28rpx;
  z-index: 4;
}
.back-icon {
  width: 34rpx;
  height: 34rpx;
}
.brand-float {
  position: absolute;
  left: 34rpx;
  bottom: 72rpx;
  z-index: 4;
  display: flex;
  align-items: center;
  gap: 14rpx;
}
.brand-badge {
  width: 52rpx;
  height: 52rpx;
  line-height: 52rpx;
  text-align: center;
  border-radius: 16rpx;
  background: rgba(255, 255, 255, 0.94);
  color: #0e6f64;
  font-size: 28rpx;
  font-weight: 800;
}
.brand-name {
  font-size: 32rpx;
  font-weight: 700;
  color: #ffffff;
}
.login-sheet {
  position: relative;
  z-index: 5;
  margin-top: -46rpx;
  border-radius: 44rpx 44rpx 0 0;
  background: var(--m-surface, #ffffff);
  padding: 44rpx 36rpx calc(56rpx + env(safe-area-inset-bottom));
}
.title {
  font-size: 46rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  letter-spacing: -1rpx;
}
.desc {
  margin-top: 10rpx;
  margin-bottom: 36rpx;
  font-size: 25rpx;
  line-height: 1.55;
  color: var(--m-ink-secondary, #4c5b56);
}
.form-stack {
  display: flex;
  flex-direction: column;
  gap: 24rpx;
}
.guest-link {
  margin-top: 36rpx;
  text-align: center;
  font-size: 25rpx;
  font-weight: 600;
  color: var(--m-accent, #0e6f64);
  padding: 14rpx;
}
</style>
