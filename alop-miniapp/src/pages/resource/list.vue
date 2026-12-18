<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listResources } from '@/api/resource'

const keyword = ref('')
const resourceType = ref('')
const items = ref<any[]>([])
const loading = ref(false)
const errorMessage = ref('')

async function fetchList() {
  loading.value = true
  errorMessage.value = ''
  try {
    const params: Record<string, any> = { pageNo: 1, pageSize: 50 }
    if (keyword.value.trim()) params.keyword = keyword.value.trim()
    if (resourceType.value.trim()) params.resourceType = resourceType.value.trim()
    const res = await listResources(params)
    items.value = Array.isArray(res) ? res : []
  } catch (err: any) {
    errorMessage.value = err?.message || '加载房源失败'
  } finally {
    loading.value = false
  }
}

function goDetail(id: number) {
  uni.navigateTo({ url: `/pages/resource/detail?id=${id}` })
}

onShow(() => {
  fetchList()
})
</script>

<template>
  <view class="page">
    <view class="search-bar">
      <input v-model="keyword" class="input" placeholder="名称 / 编码关键词" />
      <input v-model="resourceType" class="input" placeholder="类型（如 OFFICE_UNIT）" />
      <button class="btn" :disabled="loading" @click="fetchList">查询</button>
    </view>
    <view v-if="errorMessage" class="error">{{ errorMessage }}</view>
    <view v-if="!loading && items.length === 0" class="empty">暂无匹配房源</view>
    <view v-for="item in items" :key="item.resourceUnitId" class="card" @click="goDetail(item.resourceUnitId)">
      <view class="title">{{ item.resourceName }} ({{ item.resourceCode }})</view>
      <view class="meta">类型: {{ item.resourceType }} · 面积: {{ item.area ?? '-' }}㎡ · 容量: {{ item.capacity ?? '-' }}</view>
      <view class="meta">物理状态: {{ item.physicalStatus }} · 租售状态: {{ item.saleStatus }}</view>
    </view>
  </view>
</template>

<style scoped>
.page { padding: 24rpx; }
.search-bar { display: flex; flex-direction: column; gap: 12rpx; margin-bottom: 20rpx; }
.input { border: 1px solid #d9d9d9; border-radius: 10rpx; padding: 14rpx 18rpx; background: #fff; font-size: 26rpx; }
.btn { background: #1677ff; color: #fff; border-radius: 10rpx; font-size: 28rpx; }
.card { background: #fff; border: 1px solid #eee; border-radius: 12rpx; padding: 20rpx; margin-bottom: 14rpx; }
.title { font-size: 30rpx; font-weight: 600; margin-bottom: 8rpx; }
.meta { font-size: 24rpx; color: #666; line-height: 1.5; }
.empty { color: #999; font-size: 26rpx; text-align: center; padding: 40rpx 0; }
.error { color: #cf1322; font-size: 24rpx; margin-bottom: 12rpx; }
</style>
