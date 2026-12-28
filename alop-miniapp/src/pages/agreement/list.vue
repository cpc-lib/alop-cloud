<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listAgreements } from '@/api/agreement'

const STATUS_LABEL: Record<string, string> = {
  DRAFT: '草稿待审',
  SUBMITTED: '审批中',
  APPROVING: '审批中',
  PENDING_APPROVAL: '待审批',
  APPROVED: '已通过待签署',
  WAITING_SIGNATURE: '待签署',
  SIGNED: '已签署',
  EFFECTIVE: '生效履约中',
  ACTIVE: '生效履约中',
  EXPIRING: '即将到期',
  TERMINATING: '退租结算中',
  EXPIRED: '已到期',
  TERMINATED: '已解约',
  CLOSED: '已结清关闭'
}

const TYPE_LABEL: Record<string, string> = {
  LEASE: '标准租赁合同',
  RENEWAL: '续租合同',
  SALE: '房屋买卖合同'
}

function fmtDate(v?: string | null) {
  return v ? String(v).slice(0, 10) : '-'
}

const items = ref<any[]>([])
const errorMessage = ref('')

async function fetchList() {
  errorMessage.value = ''
  try {
    const res = await listAgreements()
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '获取合同列表失败'
  }
}

function goDetail(id: number) {
  uni.navigateTo({ url: `/pages/agreement/detail?id=${id}` })
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="m-page">
    <view class="m-head-row">
      <view>
        <view class="m-page-title">我的租赁合同</view>
        <view class="m-page-sub">点击任意合同查看履约进度、电子签署或交接单</view>
      </view>
      <text class="m-badge">{{ items.length }} 份</text>
    </view>

    <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>
    <view v-if="items.length === 0" class="m-empty">暂无合同记录</view>

    <view v-for="a in items" :key="a.agreementId" class="m-card" @click="goDetail(a.agreementId)">
      <view class="m-card-top">
        <text class="m-card-title">{{ a.agreementNo }}</text>
        <text
          class="m-badge"
          :class="{
            'm-badge-danger': a.status === 'TERMINATED',
            'm-badge-info': a.status === 'DRAFT' || a.status === 'APPROVING'
          }"
        >
          {{ STATUS_LABEL[a.status] || a.status }}
        </text>
      </view>
      <view class="m-kv-list">
        <view class="m-kv-row">
          <text class="m-kv-label">合同类型</text>
          <text class="m-kv-val">{{ TYPE_LABEL[a.agreementType] || a.agreementType }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">合同总额</text>
          <text class="m-amount">¥{{ a.totalAmount ?? '-' }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">租期起止</text>
          <text class="m-kv-val">{{ fmtDate(a.startTime) }} 至 {{ fmtDate(a.endTime) }}</text>
        </view>
      </view>
    </view>
  </view>
</template>
