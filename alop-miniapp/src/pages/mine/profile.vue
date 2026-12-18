<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { getProfile, updateProfile } from '@/api/profile'

const displayName = ref('')
const phone = ref('')
const email = ref('')
const loading = ref(false)
const errorMessage = ref('')

onShow(async () => {
  try {
    const res = await getProfile()
    if (res?.displayName) displayName.value = res.displayName
    if (res?.phone) phone.value = res.phone
    if (res?.email) email.value = res.email
  } catch {
    // ignore unauthenticated preview
  }
})

async function handleSave() {
  if (!displayName.value.trim()) {
    errorMessage.value = '请输入显示名称'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    await updateProfile({
      displayName: displayName.value.trim(),
      phone: phone.value.trim() || undefined,
      email: email.value.trim() || undefined
    })
    uni.showToast({ title: '资料已保存', icon: 'success' })
  } catch (err: any) {
    errorMessage.value = err?.message || '保存资料失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <view class="page">
    <view class="title">个人资料设置</view>
    <view class="form">
      <input v-model="displayName" class="input" placeholder="显示名称" />
      <input v-model="phone" class="input" placeholder="联系电话（可选）" />
      <input v-model="email" class="input" placeholder="邮箱（可选）" />
      <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
      <button class="btn" :disabled="loading" @click="handleSave">{{ loading ? '保存中...' : '保存修改' }}</button>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.title { font-size: 34rpx; font-weight: 600; margin-bottom: 20rpx; }
.form { display: flex; flex-direction: column; gap: 14rpx; }
.input { border: 1px solid #d9d9d9; border-radius: 10rpx; padding: 14rpx; background: #fff; font-size: 26rpx; }
.btn { background: #1677ff; color: #fff; border-radius: 10rpx; font-size: 28rpx; }
.error { color: #cf1322; font-size: 24rpx; }
</style>
