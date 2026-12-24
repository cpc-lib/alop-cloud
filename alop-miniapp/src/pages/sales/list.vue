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

<template>
  <AlopPage title="我的购房进度">
    <view v-if="loading" class="m-empty">正在加载预售进度...</view>
    <AlopEmpty v-else-if="items.length === 0" text="暂无认购或购房合同记录" />
    <view v-for="item in items" :key="item.contractNo" class="m-card">
      <view class="m-card-top">
        <text class="m-card-title">{{ item.contractNo }}</text>
        <text class="m-badge">{{ item.status }}</text>
      </view>
      <view class="m-kv-list">
        <view class="m-kv-row">
          <text class="m-kv-label">住建网签备案</text>
          <text class="m-kv-val">{{ item.filingStatus }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">实测面积补退差</text>
          <text class="m-kv-val">{{ item.areaSettlementStatus }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">预售资金监管专户</text>
          <text class="m-kv-val">{{ item.escrowStatus }}</text>
        </view>
        <view class="m-kv-row">
          <text class="m-kv-label">预计交付日期</text>
          <text class="m-kv-val">{{ item.plannedDeliveryDate }}</text>
        </view>
      </view>
    </view>
  </AlopPage>
</template>
