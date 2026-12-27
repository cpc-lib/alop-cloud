<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getHandover } from '@/api/agreement'

const handoverId = ref('')
const agreementHintId = ref('')
const detail = ref<any>(null)
const errorMessage = ref('')

async function loadDetail() {
  if (!handoverId.value.trim()) return
  errorMessage.value = ''
  try {
    detail.value = await getHandover(handoverId.value.trim())
  } catch (err: any) {
    detail.value = null
    errorMessage.value = err?.message || '获取交接单失败'
  }
}

onLoad((query) => {
  if (query?.id) {
    handoverId.value = String(query.id)
    loadDetail()
  } else if (query?.agreementId) {
    agreementHintId.value = String(query.agreementId)
  }
})
</script>

<template>
  <view class="m-page">
    <view v-if="agreementHintId && !detail" class="m-card" style="margin-bottom: 16rpx; font-size: 24rpx; color: #475569;">
      当前关联合同 #{{ agreementHintId }}。请输入物业管家提供的入住/退租交接单 ID 查询明细（示例：988901）。
    </view>
    <view class="m-card search-row">
      <input v-model="handoverId" class="m-input" style="flex: 1" placeholder="输入交接单 ID" />
      <button class="m-btn-sm" style="height: 84rpx; line-height: 84rpx" @click="loadDetail">查询</button>
    </view>

    <view v-if="errorMessage" class="m-error">{{ errorMessage }}</view>

    <view v-if="detail" class="m-card">
      <view class="m-card-top">
        <text class="m-card-title">{{ detail.handoverNo }}</text>
        <text class="m-badge">{{ detail.status }}</text>
      </view>
      <view class="m-kv-list">
        <view class="m-kv-row">
          <text class="m-kv-label">关联合同 ID</text>
          <text class="m-kv-val">#{{ detail.agreementId }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">交接类型</text>
          <text class="m-kv-val">{{ detail.handoverType === 'MOVE_IN' ? '入住交房' : detail.handoverType === 'MOVE_OUT' ? '退租收房' : detail.handoverType }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">签字文件凭证</text>
          <text class="m-kv-val">{{ detail.signedFileId ?? '待归档' }}</text>
        </view>
      </view>
    </view>
    <view v-else-if="!errorMessage" class="m-empty">输入交接单 ID 查看入驻/退租查验记录</view>
  </view>
</template>

<style scoped>
.search-row {
  display: flex;
  align-items: center;
  gap: 14rpx;
  padding: 20rpx;
}
</style>
