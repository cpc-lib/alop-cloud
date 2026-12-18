<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getResource } from '@/api/resource'

const resourceId = ref<string>('')
const detail = ref<any>(null)
const errorMessage = ref('')

async function loadDetail(id: string) {
  if (!id) return
  errorMessage.value = ''
  try {
    detail.value = await getResource(id)
  } catch (err: any) {
    errorMessage.value = err?.message || '获取房源详情失败'
  }
}

function goViewing() {
  uni.navigateTo({ url: `/pages/viewing/create?resourceUnitId=${resourceId.value}` })
}

function goReserve() {
  uni.navigateTo({ url: `/pages/reservation/create?resourceUnitId=${resourceId.value}` })
}

onLoad((query) => {
  if (query?.id) {
    resourceId.value = String(query.id)
    loadDetail(resourceId.value)
  }
})
</script>

<template>
  <view class="page">
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="detail" class="card">
      <view class="title">{{ detail.resourceName }}</view>
      <view class="row">房源编码: {{ detail.resourceCode }}</view>
      <view class="row">资源类型: {{ detail.resourceType }}</view>
      <view class="row">建筑面积: {{ detail.area ?? '-' }} ㎡</view>
      <view class="row">容纳人数: {{ detail.capacity ?? '-' }}</view>
      <view class="row">可租: {{ detail.rentable ? '是' : '否' }} · 可售: {{ detail.sellable ? '是' : '否' }}</view>
      <view class="row">物理状态: {{ detail.physicalStatus }} · 租售状态: {{ detail.saleStatus }}</view>
      <view class="actions">
        <button class="btn secondary" @click="goViewing">预约看房</button>
        <button class="btn primary" @click="goReserve">立即预订</button>
      </view>
    </view>
    <view v-else-if="!errorMessage" class="empty">正在加载房源详情...</view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.card { background: #fff; border-radius: 12rpx; padding: 24rpx; border: 1px solid #eee; }
.title { font-size: 34rpx; font-weight: 600; margin-bottom: 16rpx; }
.row { font-size: 26rpx; color: #333; line-height: 1.8; }
.actions { display: flex; gap: 16rpx; margin-top: 24rpx; }
.btn { flex: 1; border-radius: 10rpx; font-size: 28rpx; }
.primary { background: #1677ff; color: #fff; }
.secondary { background: #f0f5ff; color: #1677ff; }
.empty { color: #999; font-size: 26rpx; padding: 40rpx 0; text-align: center; }
.error { color: #cf1322; font-size: 24rpx; margin-bottom: 12rpx; }
</style>
