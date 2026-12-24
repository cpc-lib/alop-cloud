<script setup lang="ts">
import { ref } from 'vue'
import { createWorkOrder } from '@/api/workorder'

const WO_TYPES = [
  { code: 'REPAIR', label: '设施报修' },
  { code: 'INSPECTION', label: '巡检核验' },
  { code: 'SERVICE', label: '物业服务' }
]

const PRIORITIES = [
  { code: 'LOW', label: '低' },
  { code: 'MEDIUM', label: '中' },
  { code: 'HIGH', label: '高（加急）' }
]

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
  <view class="m-page">
    <view class="m-head-row">
      <view>
        <view class="m-page-title">发起工单报修</view>
        <view class="m-page-sub">提交后物业管家与工程团队将尽快响应处理</view>
      </view>
    </view>

    <view class="m-card m-form">
      <view class="m-field">
        <text class="m-label">服务类型</text>
        <view class="m-chip-row">
          <view
            v-for="t in WO_TYPES"
            :key="t.code"
            class="m-chip"
            :class="{ 'is-active': workOrderType === t.code }"
            @click="workOrderType = t.code"
          >
            {{ t.label }}
          </view>
        </view>
      </view>

      <view class="m-field">
        <text class="m-label">紧急程度</text>
        <view class="m-chip-row">
          <view
            v-for="p in PRIORITIES"
            :key="p.code"
            class="m-chip"
            :class="{ 'is-active': priority === p.code }"
            @click="priority = p.code"
          >
            {{ p.label }}
          </view>
        </view>
      </view>

      <view class="m-field">
        <text class="m-label">关联房源 ID（可选）</text>
        <input v-model="resourceUnitId" class="m-input" placeholder="如针对特定单元可填写 ID" />
      </view>

      <view class="m-field">
        <text class="m-label">故障或服务需求描述</text>
        <textarea v-model="description" class="m-textarea" placeholder="请详细描述现场位置、设备故障现象及方便上门时段" />
      </view>

      <view v-if="errorMessage" class="m-error" style="margin-bottom: 0">{{ errorMessage }}</view>

      <button class="m-btn-primary" :disabled="loading" @click="submit">
        {{ loading ? '提交派单中...' : '提交工单' }}
      </button>
    </view>
  </view>
</template>
