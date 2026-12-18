<script setup lang="ts">
import { ref } from 'vue'
import { createWorkOrder } from '@/api/workorder'

const workOrderType = ref('REPAIR')
const resourceUnitId = ref('')
const priority = ref('MEDIUM')
const description = ref('')
const loading = ref(false)
const errorMessage = ref('')

async function submit() {
  if (!description.value.trim()) {
    errorMessage.value = '请填写报修/服务描述'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    await createWorkOrder({
      workOrderType: workOrderType.value,
      resourceUnitId: resourceUnitId.value ? Number(resourceUnitId.value) : undefined,
      priority: priority.value,
      slaDueAt: new Date(Date.now() + 86400_000).toISOString(),
      description: description.value.trim()
    })
    uni.showToast({ title: '工单已创建', icon: 'success' })
    uni.navigateTo({ url: '/pages/workorder/list' })
  } catch (err: any) {
    errorMessage.value = err?.message || '提交工单失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <view class="page">
    <view class="title">发起工单报修</view>
    <view class="form">
      <input v-model="workOrderType" class="input" placeholder="工单类型 REPAIR / INSPECTION / SERVICE" />
      <input v-model="resourceUnitId" class="input" placeholder="房源 ID（可选）" />
      <input v-model="priority" class="input" placeholder="优先级 LOW / MEDIUM / HIGH" />
      <textarea v-model="description" class="textarea" placeholder="请输入故障或需求描述" />
      <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
      <button class="btn" :disabled="loading" @click="submit">{{ loading ? '提交中...' : '提交工单' }}</button>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.title { font-size: 34rpx; font-weight: 600; margin-bottom: 20rpx; }
.form { display: flex; flex-direction: column; gap: 14rpx; }
.input { border: 1px solid #d9d9d9; border-radius: 10rpx; padding: 14rpx; background: #fff; font-size: 26rpx; }
.textarea { border: 1px solid #d9d9d9; border-radius: 10rpx; padding: 14rpx; background: #fff; font-size: 26rpx; width: 100%; min-height: 160rpx; box-sizing: border-box; }
.btn { background: #1677ff; color: #fff; border-radius: 10rpx; font-size: 28rpx; }
.error { color: #cf1322; font-size: 24rpx; }
</style>
