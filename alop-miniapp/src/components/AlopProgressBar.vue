<script setup lang="ts">
import { computed } from 'vue'

export interface ProgressStep {
  key: string
  label: string
  desc?: string
  state: 'done' | 'active' | 'pending' | 'error'
  url?: string
  tab?: boolean
}

const props = defineProps<{
  title: string
  subtitle?: string
  steps: ProgressStep[]
}>()

const emit = defineEmits<{
  (e: 'step-click', step: ProgressStep): void
}>()

const doneCount = computed(() => props.steps.filter((s) => s.state === 'done').length)
const activeCount = computed(() => props.steps.filter((s) => s.state === 'active').length)
const percent = computed(() => {
  if (!props.steps.length) return 0
  return Math.min(100, Math.round(((doneCount.value + activeCount.value * 0.5) / props.steps.length) * 100))
})

function onTapStep(step: ProgressStep) {
  emit('step-click', step)
  if (!step.url) return
  if (step.tab) {
    uni.switchTab({ url: step.url })
  } else {
    uni.navigateTo({ url: step.url })
  }
}

function symbolOf(step: ProgressStep, index: number): string {
  if (step.state === 'done') return '✓'
  if (step.state === 'error') return '!'
  return String(index + 1)
}
</script>

<template>
  <view class="progress-card">
    <view class="progress-head">
      <view class="head-left">
        <text class="progress-title">{{ title }}</text>
        <text v-if="subtitle" class="progress-sub">{{ subtitle }}</text>
      </view>
      <view class="pct-pill" :class="{ full: percent === 100 }">
        {{ percent }}%
      </view>
    </view>

    <view class="track">
      <view class="track-fill" :style="{ width: `${percent}%` }" />
    </view>

    <view class="steps-row">
      <view
        v-for="(step, idx) in steps"
        :key="step.key"
        class="step-item"
        :class="step.state"
        @click="onTapStep(step)"
      >
        <view class="step-dot" :class="step.state">{{ symbolOf(step, idx) }}</view>
        <text class="step-label">{{ step.label }}</text>
        <text v-if="step.desc" class="step-desc">{{ step.desc }}</text>
      </view>
    </view>
  </view>
</template>

<style scoped>
.progress-card {
  background: var(--m-surface, #ffffff);
  border: 1px solid var(--m-border, #dfe4e1);
  border-radius: 20rpx;
  padding: 24rpx;
  margin-bottom: 22rpx;
  box-shadow: 0 2rpx 8rpx rgba(20, 27, 24, 0.04);
}
.progress-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 14rpx;
  gap: 12rpx;
}
.head-left {
  display: flex;
  flex-direction: column;
}
.progress-title {
  font-size: 28rpx;
  font-weight: 700;
  color: var(--m-ink, #141b18);
  letter-spacing: -0.5rpx;
}
.progress-sub {
  font-size: 22rpx;
  color: var(--m-ink-muted, #627069);
  margin-top: 4rpx;
}
.pct-pill {
  font-size: 22rpx;
  font-weight: 700;
  color: var(--m-accent, #0f766e);
  background: var(--m-accent-soft, #e6f5f3);
  border: 1px solid var(--m-accent-border, #99d5cc);
  padding: 4rpx 14rpx;
  border-radius: 10rpx;
  flex-shrink: 0;
}
.pct-pill.full {
  background: var(--m-accent, #0f766e);
  color: #ffffff;
  border-color: var(--m-accent, #0f766e);
}
.track {
  width: 100%;
  height: 6rpx;
  background: var(--m-border, #dfe4e1);
  border-radius: 999rpx;
  overflow: hidden;
  margin-bottom: 18rpx;
}
.track-fill {
  height: 100%;
  background: var(--m-accent, #0f766e);
  border-radius: 999rpx;
  transition: width 0.28s ease;
}
.steps-row {
  display: flex;
  justify-content: space-between;
  gap: 8rpx;
}
.step-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  padding: 12rpx 4rpx;
  border-radius: 14rpx;
  background: var(--m-surface-subtle, #f7f9f8);
  border: 1px solid var(--m-border, #dfe4e1);
}
.step-item.active {
  background: var(--m-accent-soft, #e6f5f3);
  border-color: var(--m-accent, #0f766e);
}
.step-item.done {
  background: var(--m-surface, #ffffff);
  border-color: var(--m-accent-border, #99d5cc);
}
.step-item.error {
  background: var(--m-danger-soft, #fef2f2);
  border-color: #fca5a5;
}
.step-dot {
  width: 38rpx;
  height: 38rpx;
  line-height: 38rpx;
  border-radius: 10rpx;
  font-size: 20rpx;
  font-weight: 700;
  text-align: center;
  margin-bottom: 8rpx;
  background: var(--m-border, #dfe4e1);
  color: var(--m-ink-muted, #627069);
}
.step-dot.done,
.step-dot.active {
  background: var(--m-accent, #0f766e);
  color: #ffffff;
}
.step-dot.error {
  background: var(--m-danger, #b91c1c);
  color: #ffffff;
}
.step-label {
  font-size: 21rpx;
  font-weight: 600;
  color: var(--m-ink, #141b18);
}
.step-desc {
  font-size: 18rpx;
  color: var(--m-ink-muted, #627069);
  margin-top: 3rpx;
}
</style>
