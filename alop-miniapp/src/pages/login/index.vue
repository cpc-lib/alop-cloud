<script setup lang="ts">
import { ref } from 'vue'
import { login } from '@/api/auth'
import { useAuthStore } from '@/store/auth'

const account = ref('')
const password = ref('')
const tenantCode = ref('')
const loading = ref(false)
const errorMessage = ref('')
const authStore = useAuthStore()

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
      password: password.value,
      ...(tenantCode.value.trim() ? { tenantCode: tenantCode.value.trim() } : {})
    })
    authStore.login(res.token)
    const defaultMembership = res.memberships?.find((m) => m.isDefault) ?? res.memberships?.[0]
    const resolvedTenantId = res.tenantId ?? defaultMembership?.tenantId
    if (resolvedTenantId !== undefined && resolvedTenantId !== null) {
      uni.setStorageSync('alop_tenant_id', String(resolvedTenantId))
    }
    uni.reLaunch({ url: '/pages/home/index' })
  } catch (err: any) {
    errorMessage.value = err?.message || '登录失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <view class="page">
    <view class="title">C 端门户登录</view>
    <view class="desc">登录后由服务端 membership 解析租户上下文并签发令牌。</view>
    <view class="form">
      <input v-model="account" class="input" placeholder="账号 / 手机号" />
      <input v-model="password" class="input" password placeholder="密码" />
      <input v-model="tenantCode" class="input" placeholder="租户编码（可选）" />
      <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
      <button class="submit" :disabled="loading" @click="handleSubmit">
        {{ loading ? '登录中...' : '登录' }}
      </button>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 32rpx; }
.title { font-size: 36rpx; font-weight: 600; margin-bottom: 12rpx; }
.desc { color: #666; line-height: 1.6; margin-bottom: 32rpx; font-size: 26rpx; }
.form { display: flex; flex-direction: column; gap: 20rpx; }
.input { border: 1px solid #d9d9d9; border-radius: 12rpx; padding: 20rpx; font-size: 28rpx; }
.error { color: #cf1322; font-size: 24rpx; }
.submit { background: #1677ff; color: #fff; border-radius: 12rpx; font-size: 30rpx; }
</style>
