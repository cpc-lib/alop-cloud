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
  <view class="m-page">
    <view class="m-head-row">
      <view>
        <view class="m-page-title">个人资料设置</view>
        <view class="m-page-sub">用于电子合同签章通知与账单发票接收</view>
      </view>
    </view>

    <view class="m-card m-form">
      <view class="m-field">
        <text class="m-label">显示名称</text>
        <input v-model="displayName" class="m-input" placeholder="输入姓名或联系人称呼" />
      </view>

      <view class="m-field">
        <text class="m-label">联系电话（可选）</text>
        <input v-model="phone" class="m-input" placeholder="用于带看与报修回访联系" />
      </view>

      <view class="m-field">
        <text class="m-label">电子邮箱（可选）</text>
        <input v-model="email" class="m-input" placeholder="用于接收电子发票与合同副本" />
      </view>

      <view v-if="errorMessage" class="m-error" style="margin-bottom: 0">{{ errorMessage }}</view>

      <button class="m-btn-primary" :disabled="loading" @click="handleSave">
        {{ loading ? '保存修改中...' : '保存个人资料' }}
      </button>
    </view>
  </view>
</template>
