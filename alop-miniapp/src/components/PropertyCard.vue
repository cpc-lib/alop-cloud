<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{
  item: any
}>()

const emit = defineEmits<{
  (e: 'select', id: number | string): void
}>()

const TYPE_LABEL: Record<string, string> = {
  OFFICE_UNIT: '办公空间',
  RETAIL_SHOP: '临街商铺',
  APARTMENT_UNIT: '品质公寓',
  PARKING_SPACE: '充电车位',
  MEETING_ROOM: '会议空间',
  WAREHOUSE: '仓储空间'
}

const ORIENTATION_LABEL: Record<string, string> = {
  SOUTH: '朝南',
  NORTH_SOUTH: '南北通透',
  SOUTHEAST: '东南',
  SOUTHWEST: '西南',
  EAST: '朝东',
  WEST: '朝西',
  NORTH: '朝北'
}

const STATUS_LABEL: Record<string, string> = {
  AVAILABLE: '随时入住',
  OCCUPIED: '租期中',
  RENOVATING: '焕新装修',
  MAINTENANCE: '维护中',
  FROZEN: '暂不可租'
}

const coverImage = computed(() => {
  if (props.item?.coverUrl) return props.item.coverUrl
  if (props.item?.coverImage) return props.item.coverImage
  switch (props.item?.resourceType) {
    case 'APARTMENT_UNIT':
      return '/static/images/listing-apartment.jpg'
    case 'OFFICE_UNIT':
      return '/static/images/listing-office.jpg'
    case 'RETAIL_SHOP':
      return '/static/images/listing-shop.jpg'
    case 'PARKING_SPACE':
      return '/static/images/listing-parking.jpg'
    default:
      return '/static/images/listing-apartment.jpg'
  }
})

const isPrelisted = computed(() => Boolean(props.item?.prelisted))
const typeText = computed(() => TYPE_LABEL[props.item?.resourceType] || '精选空间')
const statusText = computed(() => {
  if (isPrelisted.value) {
    const d = String(props.item?.availableFromDate || '').slice(5, 10)
    return d ? `即将可租 · ${d}起` : '即将可租'
  }
  return STATUS_LABEL[props.item?.physicalStatus || 'AVAILABLE'] || '可租'
})
const orientationText = computed(() =>
  props.item?.orientation ? ORIENTATION_LABEL[props.item.orientation] || props.item.orientation : ''
)

const distanceText = computed(() => {
  const m = props.item?.distanceMeters
  if (m === null || m === undefined || m === '') return ''
  const num = Number(m)
  if (!Number.isFinite(num)) return ''
  const distStr = num >= 1000 ? `${(num / 1000).toFixed(1)}km` : `${num}m`
  if (props.item?.distanceSource === 'USER_LOCATION') {
    const refLoc = props.item?.referenceLocation || '定位点'
    return `距${refLoc} ${distStr}`
  }
  const lm = props.item?.nearbyLandmark
  return lm ? `距${lm} ${distStr}` : `距地铁 ${distStr}`
})

const displayTags = computed<string[]>(() => {
  const tags: string[] = []
  if (isPrelisted.value && props.item?.incumbentCanBid) tags.push('原租户可竞租')
  if (orientationText.value) tags.push(orientationText.value)
  if (Array.isArray(props.item?.highlights)) {
    for (const h of props.item.highlights) {
      if (tags.length < 3 && h && !tags.includes(h)) tags.push(h)
    }
  }
  if (tags.length === 0 && props.item?.area) {
    tags.push(`${props.item.area} ㎡`)
  }
  return tags
})

const formattedPrice = computed(() => {
  if (props.item?.monthlyRent !== null && props.item?.monthlyRent !== undefined && props.item?.monthlyRent !== '') {
    const num = Number(props.item.monthlyRent)
    if (Number.isFinite(num)) {
      return `¥${num.toLocaleString('zh-CN')}`
    }
  }
  return ''
})
</script>

<template>
  <view class="prop-card" @click="emit('select', item.resourceUnitId)">
    <view class="photo-wrap">
      <image class="photo" :src="coverImage" mode="aspectFill" />
      <view class="photo-scrim" />
      <view class="photo-badges">
        <text class="glass-pill">{{ typeText }}</text>
        <text :class="['status-pill', isPrelisted ? 'status-prelist' : '']">{{ statusText }}</text>
      </view>
    </view>

    <view class="card-body">
      <view class="title-line">
        <text class="title">{{ item.resourceName }}</text>
      </view>

      <view v-if="item.cityName || item.districtName || distanceText" class="loc-line">
        <text v-if="item.cityName" class="loc-city">{{ item.cityName }}</text>
        <text v-if="item.cityName && item.districtName" class="loc-sep">·</text>
        <text v-if="item.districtName" class="loc-text">{{ item.districtName }}</text>
        <text v-if="(item.cityName || item.districtName) && distanceText" class="loc-sep">·</text>
        <text v-if="distanceText" class="loc-dist">{{ distanceText }}</text>
      </view>

      <view class="tag-row">
        <text v-for="tag in displayTags" :key="tag" class="tag">{{ tag }}</text>
      </view>

      <view class="bottom-row">
        <view class="price-col">
          <template v-if="formattedPrice">
            <text class="price-num">{{ formattedPrice }}</text>
            <text class="price-unit">/月</text>
          </template>
          <text v-else class="area-emphasis">{{ item.area ?? '-' }} ㎡</text>
          <text class="sub-spec">
            {{ formattedPrice ? `${item.area ?? '-'} ㎡` : `容纳 ${item.capacity ?? '-'} 人` }}
          </text>
        </view>

        <view class="detail-pill">
          <text class="detail-pill-text">看详情</text>
        </view>
      </view>
    </view>
  </view>
</template>

<style scoped>
.prop-card {
  background: var(--m-surface, #ffffff);
  border-radius: 30rpx;
  overflow: hidden;
  margin-bottom: 26rpx;
  box-shadow: var(--m-shadow-card, 0 10rpx 36rpx rgba(17, 24, 22, 0.055));
  transition: transform 0.16s ease;
}
.prop-card:active {
  transform: scale(0.988);
}
.photo-wrap {
  position: relative;
  width: 100%;
  height: 368rpx;
  background: var(--m-surface-subtle, #f2f4f3);
  overflow: hidden;
}
.photo {
  width: 100%;
  height: 100%;
  display: block;
}
.photo-scrim {
  position: absolute;
  inset: 0;
  background: linear-gradient(180deg, rgba(17, 24, 22, 0.18) 0%, rgba(17, 24, 22, 0) 42%, rgba(17, 24, 22, 0.24) 100%);
  pointer-events: none;
}
.photo-badges {
  position: absolute;
  top: 20rpx;
  left: 20rpx;
  right: 20rpx;
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.glass-pill {
  padding: 8rpx 18rpx;
  border-radius: 999rpx;
  background: rgba(17, 24, 22, 0.46);
  backdrop-filter: blur(12px);
  color: #ffffff;
  font-size: 21rpx;
  font-weight: 600;
}
.status-pill {
  padding: 8rpx 18rpx;
  border-radius: 999rpx;
  background: rgba(255, 255, 255, 0.92);
  color: #0e6f64;
  font-size: 21rpx;
  font-weight: 700;
}
.status-prelist {
  background: rgba(254, 243, 199, 0.96);
  color: #b45309;
  border: 1px solid rgba(217, 119, 6, 0.35);
}
.card-body {
  padding: 24rpx 26rpx 26rpx;
}
.title-line {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12rpx;
}
.title {
  font-size: 32rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  letter-spacing: -0.5rpx;
  line-height: 1.35;
}
.loc-line {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8rpx;
  margin-top: 8rpx;
}
.loc-city {
  font-size: 23rpx;
  font-weight: 600;
  color: var(--m-ink-secondary, #4c5b56);
}
.loc-text {
  font-size: 23rpx;
  color: var(--m-ink-muted, #7c8b86);
}
.loc-sep {
  font-size: 22rpx;
  color: var(--m-border-strong, #d5dcd9);
}
.loc-dist {
  font-size: 23rpx;
  font-weight: 600;
  color: var(--m-accent, #0e6f64);
}
.tag-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10rpx;
  margin-top: 14rpx;
}
.tag {
  font-size: 21rpx;
  padding: 6rpx 14rpx;
  border-radius: 10rpx;
  background: var(--m-surface-subtle, #f2f4f3);
  color: var(--m-ink-secondary, #4c5b56);
  font-weight: 500;
}
.bottom-row {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  margin-top: 22rpx;
  padding-top: 18rpx;
  border-top: 1px solid var(--m-border, #ecefed);
}
.price-col {
  display: flex;
  align-items: baseline;
  gap: 6rpx;
  flex-wrap: wrap;
}
.price-num {
  font-size: 38rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  letter-spacing: -0.8rpx;
  font-variant-numeric: tabular-nums;
}
.price-unit {
  font-size: 22rpx;
  color: var(--m-ink-muted, #7c8b86);
  font-weight: 500;
}
.area-emphasis {
  font-size: 34rpx;
  font-weight: 700;
  color: var(--m-ink, #111816);
  font-variant-numeric: tabular-nums;
}
.sub-spec {
  font-size: 22rpx;
  color: var(--m-ink-muted, #7c8b86);
  margin-left: 10rpx;
}
.detail-pill {
  padding: 10rpx 22rpx;
  border-radius: 999rpx;
  background: var(--m-accent-soft, #e9f4f2);
}
.detail-pill-text {
  font-size: 22rpx;
  font-weight: 700;
  color: var(--m-accent, #0e6f64);
}
</style>
