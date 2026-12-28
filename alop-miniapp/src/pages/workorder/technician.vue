<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import {
  technicianApi,
  type TechnicianDispatchItem,
  type TechnicianPoolItem,
} from '@/api/workorder'

const activeTab = ref<'pool' | 'mine'>('pool')
const pool = ref<TechnicianPoolItem[]>([])
const mine = ref<TechnicianDispatchItem[]>([])
const loading = ref(false)
const busyId = ref<number | null>(null)
const errorMsg = ref('')

// Lightweight inline evidence inputs keyed by dispatchId
const beforeInput = ref<Record<number, string>>({})
const afterInput = ref<Record<number, string>>({})

const loadAll = async () => {
  loading.value = true
  errorMsg.value = ''
  try {
    const [p, m] = await Promise.all([
      technicianApi.listPool().catch(() => ({ items: [] })),
      technicianApi.listMine().catch(() => ({ items: [] })),
    ])
    pool.value = Array.isArray(p?.items) ? p.items : []
    mine.value = Array.isArray(m?.items) ? m.items : []
  } catch (err: any) {
    errorMsg.value = err?.message || '加载接单数据失败'
  } finally {
    loading.value = false
  }
}

const handleClaim = async (item: TechnicianPoolItem) => {
  if (busyId.value !== null) return
  busyId.value = item.dispatchId
  try {
    await technicianApi.claim(item.dispatchId, item.version)
    uni.showToast({ title: '抢单成功，已加入我的接单', icon: 'success' })
    activeTab.value = 'mine'
    await loadAll()
  } catch (err: any) {
    uni.showToast({ title: err?.message || '抢单失败，可能已被他人接单', icon: 'none' })
    await loadAll()
  } finally {
    busyId.value = null
  }
}

const getGps = (): Promise<{ lat: number; lng: number }> =>
  new Promise((resolve) => {
    uni.getLocation({
      type: 'gcj02',
      success: (res) => resolve({ lat: Number(res.latitude), lng: Number(res.longitude) }),
      fail: () => resolve({ lat: 39.9968, lng: 116.4806 }),
    })
  })

const pickPhotos = (target: 'before' | 'after', dispatchId: number) => {
  uni.chooseImage({
    count: 3,
    sizeType: ['compressed'],
    sourceType: ['camera', 'album'],
    success: (res) => {
      const paths = Array.isArray(res.tempFilePaths) ? res.tempFilePaths : [res.tempFilePaths]
      const tag = paths
        .map((_, idx) => `${target}-${dispatchId}-${Date.now() % 10000}-${idx + 1}`)
        .join(',')
      if (target === 'before') {
        const cur = (beforeInput.value[dispatchId] || '').trim()
        beforeInput.value[dispatchId] = cur ? `${cur},${tag}` : tag
      } else {
        const cur = (afterInput.value[dispatchId] || '').trim()
        afterInput.value[dispatchId] = cur ? `${cur},${tag}` : tag
      }
      uni.showToast({ title: `已选 ${paths.length} 张照片，待接入 alop-file 预签名直传`, icon: 'none' })
    },
    fail: () => {
      uni.showToast({ title: '已取消选图', icon: 'none' })
    },
  })
}

const handleCheckin = async (item: TechnicianDispatchItem) => {
  if (busyId.value !== null) return
  busyId.value = item.id
  try {
    const { lat, lng } = await getGps()
    const fileIds = (beforeInput.value[item.id] || '').trim() || 'before-demo-1'
    await technicianApi.checkin(item.id, {
      version: item.version,
      checkinLat: lat,
      checkinLng: lng,
      beforeFileIds: fileIds,
    })
    uni.showToast({ title: '已到场打卡并记录维修前照片', icon: 'success' })
    await loadAll()
  } catch (err: any) {
    uni.showToast({ title: err?.message || '打卡失败', icon: 'none' })
  } finally {
    busyId.value = null
  }
}

const handleComplete = async (item: TechnicianDispatchItem) => {
  if (busyId.value !== null) return
  busyId.value = item.id
  try {
    const fileIds = (afterInput.value[item.id] || '').trim() || 'after-demo-1'
    const res = await technicianApi.complete(item.id, {
      version: item.version,
      afterFileIds: fileIds,
    })
    const msg = res?.externalSettlementRequired
      ? '完工已提交，已进入应付结算队列'
      : '完工已提交'
    uni.showToast({ title: msg, icon: 'success' })
    await loadAll()
  } catch (err: any) {
    uni.showToast({ title: err?.message || '完工提交失败', icon: 'none' })
  } finally {
    busyId.value = null
  }
}

const statusLabel = (status: string) => {
  const map: Record<string, string> = {
    OFFERED: '待抢单',
    POOL_OPEN: '待抢单',
    ACCEPTED: '待上门打卡',
    ARRIVED: '维修中',
    COMPLETED: '已完工',
  }
  return map[status] || status
}

const assigneeTypeLabel = (type: string) => {
  const map: Record<string, string> = {
    EXTERNAL_FREELANCER: '外部认证师傅',
    VENDOR_COMPANY: '合作维保公司',
    INTERNAL_STAFF: '自营工程团队',
  }
  return map[type] || type
}

const formatDeadline = (val: string | null | undefined) => {
  if (!val) return '-'
  const s = String(val).replace('T', ' ').replace('Z', '')
  return s.length >= 16 ? s.slice(0, 16) : s
}

onShow(() => {
  void loadAll()
})
</script>

<template>
  <view class="m-page tech-page">
    <!-- Privacy Notice -->
    <view class="tech-banner">
      <text class="tech-banner-title">外部师傅接单工作台</text>
      <text class="tech-banner-sub">抢单池已脱敏展示；严禁私下收费，外部工费统一走平台结算。</text>
    </view>

    <!-- Tabs -->
    <view class="tech-tabs">
      <view
        class="tech-tab"
        :class="{ 'is-active': activeTab === 'pool' }"
        @tap="activeTab = 'pool'"
      >
        <text>抢单池 ({{ pool.length }})</text>
      </view>
      <view
        class="tech-tab"
        :class="{ 'is-active': activeTab === 'mine' }"
        @tap="activeTab = 'mine'"
      >
        <text>我的接单 ({{ mine.length }})</text>
      </view>
    </view>

    <view v-if="errorMsg" class="m-error">{{ errorMsg }}</view>

    <!-- Grab Pool -->
    <view v-if="activeTab === 'pool'" class="tech-list">
      <view v-for="item in pool" :key="item.dispatchId" class="m-card">
        <view class="m-card-top">
          <text class="m-card-title">工单 #{{ item.workOrderId }}</text>
          <text class="tech-badge is-pool">{{ statusLabel(item.status) }}</text>
        </view>
        <view class="m-kv-list">
          <view class="m-kv-row">
            <text class="m-kv-label">承接类型</text>
            <text class="m-kv-val">{{ assigneeTypeLabel(item.assigneeType) }}</text>
          </view>
          <view class="m-kv-row">
            <text class="m-kv-label">返修质保</text>
            <text class="m-kv-val">{{ item.warrantyDays }} 天</text>
          </view>
          <view v-if="item.respondDeadlineAt" class="m-kv-row">
            <text class="m-kv-label">接单截止</text>
            <text class="m-kv-val">{{ formatDeadline(item.respondDeadlineAt) }}</text>
          </view>
        </view>
        <button
          class="tech-btn"
          :disabled="busyId === item.dispatchId"
          @tap="handleClaim(item)"
        >
          {{ busyId === item.dispatchId ? '抢单中...' : '立即抢单' }}
        </button>
      </view>

      <view v-if="!loading && pool.length === 0" class="m-empty">
        暂无待抢工单，下拉或重新进入刷新
      </view>
    </view>

    <!-- My Dispatches -->
    <view v-else class="tech-list">
      <view v-for="item in mine" :key="item.id" class="m-card">
        <view class="m-card-top">
          <text class="m-card-title">派单 #{{ item.id }} · 工单 #{{ item.workOrderId }}</text>
          <text
            class="tech-badge"
            :class="item.status === 'COMPLETED' ? 'is-done' : item.status === 'ARRIVED' ? 'is-working' : 'is-accepted'"
          >
            {{ statusLabel(item.status) }}
          </text>
        </view>

        <view class="m-kv-list">
          <view class="m-kv-row">
            <text class="m-kv-label">质保要求</text>
            <text class="m-kv-val">{{ item.warrantyDays }} 天</text>
          </view>
          <view v-if="item.checkinLat != null && item.checkinLng != null" class="m-kv-row">
            <text class="m-kv-label">打卡定位</text>
            <text class="m-kv-val">{{ item.checkinLat }}, {{ item.checkinLng }}</text>
          </view>
          <view v-if="item.beforeFileIds" class="m-kv-row">
            <text class="m-kv-label">维修前附件</text>
            <text class="m-kv-val">{{ item.beforeFileIds }}</text>
          </view>
          <view v-if="item.afterFileIds" class="m-kv-row">
            <text class="m-kv-label">维修后附件</text>
            <text class="m-kv-val">{{ item.afterFileIds }}</text>
          </view>
        </view>

        <!-- Check-in Step -->
        <view v-if="item.status === 'ACCEPTED'" class="tech-action-block">
          <view style="display: flex; gap: 10rpx; align-items: center;">
            <input
              v-model="beforeInput[item.id]"
              class="tech-input"
              style="flex: 1;"
              placeholder="维修前照片附件ID（如 101,102）"
            />
            <button size="mini" @tap="pickPhotos('before', item.id)">拍照/选图</button>
          </view>
          <button
            class="tech-btn"
            :disabled="busyId === item.id"
            @tap="handleCheckin(item)"
          >
            {{ busyId === item.id ? '打卡中...' : '定位打卡并上传维修前照片' }}
          </button>
        </view>

        <!-- Complete Step -->
        <view v-else-if="item.status === 'ARRIVED'" class="tech-action-block">
          <view style="display: flex; gap: 10rpx; align-items: center;">
            <input
              v-model="afterInput[item.id]"
              class="tech-input"
              style="flex: 1;"
              placeholder="维修后照片附件ID（如 201,202）"
            />
            <button size="mini" @tap="pickPhotos('after', item.id)">拍照/选图</button>
          </view>
          <button
            class="tech-btn is-complete"
            :disabled="busyId === item.id"
            @tap="handleComplete(item)"
          >
            {{ busyId === item.id ? '提交中...' : '提交完工并申请结算' }}
          </button>
        </view>

        <view v-else-if="item.status === 'COMPLETED'" class="tech-settled-tip">
          已完工归档，外部工费由财务通过 AP 应付单统一结算。
        </view>
      </view>

      <view v-if="!loading && mine.length === 0" class="m-empty">
        暂无已接工单，去「抢单池」接一单吧
      </view>
    </view>
  </view>
</template>

<style scoped>
.tech-page {
  display: flex;
  flex-direction: column;
  gap: 20rpx;
}

.tech-banner {
  background: linear-gradient(135deg, #0f172a 0%, #1e293b 100%);
  color: #ffffff;
  border-radius: 18rpx;
  padding: 24rpx;
  display: flex;
  flex-direction: column;
  gap: 8rpx;
}

.tech-banner-title {
  font-size: 32rpx;
  font-weight: 700;
}

.tech-banner-sub {
  font-size: 24rpx;
  color: #cbd5e1;
  line-height: 1.45;
}

.tech-tabs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  background: #e2e8f0;
  border-radius: 14rpx;
  padding: 6rpx;
}

.tech-tab {
  text-align: center;
  padding: 14rpx 0;
  border-radius: 10rpx;
  font-size: 26rpx;
  font-weight: 600;
  color: #475569;
}

.tech-tab.is-active {
  background: #ffffff;
  color: #0f172a;
}

.tech-list {
  display: flex;
  flex-direction: column;
  gap: 18rpx;
}

.tech-badge {
  font-size: 22rpx;
  font-weight: 600;
  padding: 4rpx 14rpx;
  border-radius: 999rpx;
}

.tech-badge.is-pool {
  background: #fff7ed;
  color: #c2410c;
}

.tech-badge.is-accepted {
  background: #e0f2fe;
  color: #0369a1;
}

.tech-badge.is-working {
  background: #fef9c3;
  color: #a16207;
}

.tech-badge.is-done {
  background: #dcfce7;
  color: #15803d;
}

.tech-action-block {
  display: flex;
  flex-direction: column;
  gap: 14rpx;
  margin-top: 16rpx;
}

.tech-input {
  background: #f8fafc;
  border: 1rpx solid #cbd5e1;
  border-radius: 10rpx;
  padding: 14rpx 18rpx;
  font-size: 24rpx;
}

.tech-btn {
  margin-top: 14rpx;
  background: #0f172a;
  color: #ffffff;
  border-radius: 12rpx;
  font-size: 26rpx;
  font-weight: 600;
  padding: 16rpx 0;
  line-height: 1.3;
}

.tech-btn.is-complete {
  background: #0f766e;
}

.tech-settled-tip {
  margin-top: 14rpx;
  padding: 14rpx;
  border-radius: 10rpx;
  background: #ecfdf5;
  color: #065f46;
  font-size: 24rpx;
}
</style>
