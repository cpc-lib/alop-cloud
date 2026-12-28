<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listWorkOrders } from '@/api/workorder'

const TYPE_LABEL: Record<string, string> = {
  REPAIR: '设施报修',
  MAINTENANCE: '维修保养',
  INSPECTION: '巡检核验',
  SERVICE: '综合服务',
  CLEANING: '保洁服务',
  RENOVATION: '装修改造',
  HANDOVER: '房屋交接',
  SECURITY: '安防事务',
  CUSTOMER_ISSUE: '租客诉求'
}

const PRIORITY_LABEL: Record<string, string> = {
  LOW: '低优先级',
  MEDIUM: '普通',
  HIGH: '加急',
  URGENT: '紧急'
}

const STATUS_LABEL: Record<string, string> = {
  OPEN: '待处理',
  ASSIGNED: '已派单',
  IN_PROGRESS: '处理中',
  WAITING_VERIFICATION: '待验收确认',
  COMPLETED: '已完成·待评价',
  CLOSED: '已验收关闭',
  CANCELLED: '已取消'
}

const items = ref<any[]>([])
const errorMessage = ref('')

async function fetchList() {
  errorMessage.value = ''
  try {
    const res = await listWorkOrders()
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '获取工单列表失败'
  }
}

function goCreate() {
  uni.navigateTo({ url: '/pages/workorder/create' })
}

function goDetail(id: number) {
  uni.navigateTo({ url: `/pages/workorder/detail?id=${id}` })
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="m-page">
    <view class="m-head-row">
      <view>
        <view class="m-page-title">我的物业工单</view>
        <view class="m-page-sub">查看报修响应进度与服务记录</view>
      </view>
      <button class="m-btn-sm" @click="goCreate">发起报修</button>
    </view>

    <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>
    <view v-if="items.length === 0" class="m-empty">暂无工单记录，如需设施维护请点击「发起报修」</view>

    <view v-for="w in items" :key="w.workOrderId" class="m-card" @click="goDetail(w.workOrderId)">
      <view class="m-card-top">
        <text class="m-card-title">{{ w.workOrderNo }}</text>
        <text
          class="m-badge"
          :class="{
            'm-badge-danger': w.priority === 'HIGH' || w.priority === 'URGENT',
            'm-badge-info': w.priority === 'MEDIUM'
          }"
        >
          {{ STATUS_LABEL[w.status] || w.status }}
        </text>
      </view>
      <view class="m-meta">
        {{ TYPE_LABEL[w.workOrderType] || w.workOrderType }} · {{ PRIORITY_LABEL[w.priority] || w.priority }}
      </view>
      <view class="m-meta" style="color: var(--m-ink)">{{ w.description || '-' }}</view>
    </view>
  </view>
</template>
