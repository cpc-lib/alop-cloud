<template>
  <AlopPage title="我的购房进度">
    <view v-if="loading" class="hint">正在加载预售进度...</view>
    <AlopEmpty v-else-if="items.length === 0" text="暂无认购或购房合同" />
    <view v-for="item in items" :key="item.contractNo" class="card">
      <view class="row">
        <text class="title">{{ item.contractNo }}</text>
        <text class="badge">{{ item.status }}</text>
      </view>
      <view class="meta">网签备案：{{ item.filingStatus }}</view>
      <view class="meta">面积补退差：{{ item.areaSettlementStatus }}</view>
      <view class="meta">监管专户：{{ item.escrowStatus }}</view>
      <view class="meta">预计交房：{{ item.plannedDeliveryDate }}</view>
    </view>
  </AlopPage>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import AlopEmpty from '@/components/AlopEmpty.vue'
import AlopPage from '@/components/AlopPage.vue'
import { fetchMySaleProgress, type AppSaleProgressItem } from '@/api/sales'

const loading = ref(true)
const items = ref<AppSaleProgressItem[]>([])

onMounted(async () => {
  try {
    items.value = (await fetchMySaleProgress()) || []
  } catch {
    items.value = []
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.hint { padding: 24rpx; color: #6b7280; }
.card { margin: 16rpx; padding: 24rpx; background: #ffffff; border-radius: 12rpx; }
.row { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12rpx; }
.title { font-size: 30rpx; font-weight: 600; color: #111827; }
.badge { font-size: 24rpx; color: #059669; }
.meta { font-size: 26rpx; color: #4b5563; margin-top: 6rpx; }
</style>
