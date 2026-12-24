<script setup lang="ts">
import { onLaunch } from '@dcloudio/uni-app'

onLaunch(() => {
  // ALOP Living consumer root
})
</script>

<style lang="scss">
:root {
  --m-bg: #f6f7f6;
  --m-outer: #e9ecea;
  --m-surface: #ffffff;
  --m-surface-subtle: #f2f4f3;
  --m-border: #ecefed;
  --m-border-strong: #d5dcd9;
  --m-ink: #111816;
  --m-ink-secondary: #4c5b56;
  --m-ink-muted: #7c8b86;
  --m-accent: #0e6f64;
  --m-accent-hover: #0a584f;
  --m-accent-soft: #e9f4f2;
  --m-accent-border: #bde0d9;
  --m-gold: #b8864b;
  --m-gold-soft: #fbf5ec;
  --m-info: #0369a1;
  --m-info-soft: #e0f2fe;
  --m-info-border: #bae6fd;
  --m-warn: #b45309;
  --m-warn-soft: #fef3c7;
  --m-warn-border: #fcd34d;
  --m-danger: #dc2626;
  --m-danger-soft: #fef2f2;
  --m-danger-border: #fecaca;
  --m-shadow-card: 0 10rpx 36rpx rgba(17, 24, 22, 0.055);
  --m-shadow-float: 0 16rpx 40rpx rgba(17, 24, 22, 0.11);
}

@media (prefers-color-scheme: dark) {
  :root {
    --m-bg: #0a0f0e;
    --m-outer: #050807;
    --m-surface: #131b19;
    --m-surface-subtle: #1b2623;
    --m-border: #22302d;
    --m-border-strong: #324540;
    --m-ink: #f1f6f4;
    --m-ink-secondary: #a7b8b3;
    --m-ink-muted: #7c8e89;
    --m-accent: #2dd4bf;
    --m-accent-hover: #5eead4;
    --m-accent-soft: rgba(45, 212, 191, 0.14);
    --m-accent-border: rgba(45, 212, 191, 0.36);
    --m-gold: #e0b377;
    --m-gold-soft: rgba(224, 179, 119, 0.15);
    --m-info: #38bdf8;
    --m-info-soft: rgba(56, 189, 248, 0.14);
    --m-info-border: rgba(56, 189, 248, 0.34);
    --m-warn: #fbbf24;
    --m-warn-soft: rgba(251, 191, 36, 0.14);
    --m-warn-border: rgba(251, 191, 36, 0.34);
    --m-danger: #f87171;
    --m-danger-soft: rgba(248, 113, 113, 0.14);
    --m-danger-border: rgba(248, 113, 113, 0.34);
    --m-shadow-card: 0 12rpx 32rpx rgba(0, 0, 0, 0.36);
    --m-shadow-float: 0 18rpx 44rpx rgba(0, 0, 0, 0.48);
  }
}

page {
  background: var(--m-bg);
  color: var(--m-ink);
  font-size: 28rpx;
  font-family: "PingFang SC", "SF Pro Display", "IBM Plex Sans", "Hiragino Sans GB", "Microsoft YaHei", -apple-system, BlinkMacSystemFont, sans-serif;
  min-height: 100%;
  -webkit-font-smoothing: antialiased;
}

/* Modern Editorial Mobile Primitives */
.m-page {
  padding: 28rpx 30rpx calc(56rpx + env(safe-area-inset-bottom));
  box-sizing: border-box;
}

.m-head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  margin-bottom: 24rpx;
}

.m-page-title {
  font-size: 38rpx;
  font-weight: 700;
  color: var(--m-ink);
  letter-spacing: -0.8rpx;
}

.m-page-sub {
  font-size: 24rpx;
  color: var(--m-ink-muted);
  margin-top: 6rpx;
}

.m-card {
  background: var(--m-surface);
  border-radius: 28rpx;
  padding: 28rpx;
  margin-bottom: 20rpx;
  box-shadow: var(--m-shadow-card);
}

.m-card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
  margin-bottom: 14rpx;
}

.m-card-title {
  font-size: 30rpx;
  font-weight: 700;
  color: var(--m-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.m-badge {
  font-size: 21rpx;
  font-weight: 600;
  padding: 6rpx 16rpx;
  border-radius: 999rpx;
  background: var(--m-accent-soft);
  color: var(--m-accent);
  flex-shrink: 0;
}

.m-badge-info {
  background: var(--m-info-soft);
  color: var(--m-info);
}

.m-badge-warn {
  background: var(--m-warn-soft);
  color: var(--m-warn);
}

.m-badge-danger {
  background: var(--m-danger-soft);
  color: var(--m-danger);
}

.m-kv-list {
  display: flex;
  flex-direction: column;
  gap: 16rpx;
}

.m-kv-row {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 16rpx;
  padding-bottom: 14rpx;
  border-bottom: 1px solid var(--m-border);
}

.m-kv-row:last-child {
  padding-bottom: 0;
  border-bottom: none;
}

.m-kv-label {
  font-size: 25rpx;
  color: var(--m-ink-muted);
  flex-shrink: 0;
}

.m-kv-val {
  font-size: 26rpx;
  font-weight: 600;
  color: var(--m-ink);
  text-align: right;
  word-break: break-all;
}

.m-amount {
  font-size: 38rpx;
  font-weight: 700;
  color: var(--m-ink);
  letter-spacing: -0.6rpx;
  font-variant-numeric: tabular-nums;
}

.m-meta {
  font-size: 24rpx;
  color: var(--m-ink-secondary);
  line-height: 1.55;
  margin-top: 6rpx;
}

.m-form {
  display: flex;
  flex-direction: column;
  gap: 22rpx;
}

.m-field {
  display: flex;
  flex-direction: column;
  gap: 10rpx;
}

.m-label {
  font-size: 25rpx;
  font-weight: 600;
  color: var(--m-ink);
}

.m-input {
  height: 92rpx;
  padding: 0 26rpx;
  border-radius: 20rpx;
  border: 2rpx solid transparent;
  background: var(--m-surface-subtle);
  color: var(--m-ink);
  font-size: 28rpx;
  box-sizing: border-box;
}

.m-textarea {
  width: 100%;
  min-height: 184rpx;
  padding: 22rpx 26rpx;
  border-radius: 20rpx;
  border: 2rpx solid transparent;
  background: var(--m-surface-subtle);
  color: var(--m-ink);
  font-size: 28rpx;
  box-sizing: border-box;
}

.m-chip-row {
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
}

.m-chip {
  min-height: 70rpx;
  padding: 0 26rpx;
  border-radius: 999rpx;
  background: var(--m-surface-subtle);
  color: var(--m-ink-secondary);
  font-size: 24rpx;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.m-chip.is-active {
  background: var(--m-ink);
  color: var(--m-surface);
}

.m-actions {
  display: flex;
  gap: 16rpx;
  margin-top: 24rpx;
}

.m-btn-primary {
  width: 100%;
  height: 94rpx;
  line-height: 94rpx;
  border-radius: 999rpx;
  background: var(--m-accent);
  color: #ffffff;
  font-size: 30rpx;
  font-weight: 600;
  margin: 0;
  padding: 0 28rpx;
  box-shadow: 0 10rpx 24rpx rgba(14, 111, 100, 0.22);
}

.m-btn-primary::after,
.m-btn-secondary::after,
.m-btn-sm::after {
  border: none;
}

.m-btn-primary:active,
.m-btn-secondary:active,
.m-btn-sm:active {
  opacity: 0.88;
}

.m-btn-secondary {
  width: 100%;
  height: 94rpx;
  line-height: 94rpx;
  border-radius: 999rpx;
  background: var(--m-accent-soft);
  color: var(--m-accent);
  font-size: 30rpx;
  font-weight: 600;
  margin: 0;
  padding: 0 28rpx;
}

.m-btn-sm {
  height: 68rpx;
  line-height: 68rpx;
  padding: 0 26rpx;
  border-radius: 999rpx;
  background: var(--m-accent);
  color: #ffffff;
  font-size: 24rpx;
  font-weight: 600;
  margin: 0;
  flex-shrink: 0;
}

.m-callout {
  padding: 18rpx 22rpx;
  border-radius: 20rpx;
  font-size: 24rpx;
  line-height: 1.55;
  margin-bottom: 20rpx;
  background: var(--m-accent-soft);
  color: var(--m-accent);
}

.m-callout-warn {
  background: var(--m-warn-soft);
  color: var(--m-warn);
}

.m-error {
  padding: 18rpx 22rpx;
  border-radius: 20rpx;
  background: var(--m-danger-soft);
  color: var(--m-danger);
  font-size: 24rpx;
  margin-bottom: 20rpx;
}

.m-empty {
  background: var(--m-surface);
  border-radius: 28rpx;
  padding: 64rpx 32rpx;
  text-align: center;
  color: var(--m-ink-muted);
  font-size: 26rpx;
  box-shadow: var(--m-shadow-card);
}

.m-glass-back {
  width: 72rpx;
  height: 72rpx;
  border-radius: 999rpx;
  background: rgba(17, 24, 22, 0.36);
  backdrop-filter: blur(14px);
  display: flex;
  align-items: center;
  justify-content: center;
}

/* #ifdef H5 */
body {
  background: var(--m-outer);
  color: var(--m-ink);
  margin: 0;
}

.uni-tabbar {
  box-shadow: 0 -4px 20px rgba(17, 24, 22, 0.05) !important;
  backdrop-filter: blur(18px);
}

.uni-tabbar__icon {
  width: 22px !important;
  height: 22px !important;
}

.uni-tabbar__label {
  font-size: 11px !important;
  font-weight: 600 !important;
  margin-top: 2px !important;
}

@media (min-width: 640px) {
  uni-app {
    max-width: 440px;
    min-height: 100dvh;
    margin: 0 auto;
    background: var(--m-bg);
    box-shadow: 0 24px 64px -16px rgba(17, 24, 22, 0.24);
    position: relative;
  }

  uni-page-head .uni-page-head,
  .uni-tabbar {
    max-width: 440px;
    left: 50% !important;
    transform: translateX(-50%);
  }
}
/* #endif */

@media (prefers-reduced-motion: reduce) {
  * {
    transition-duration: 0.01ms !important;
    animation-duration: 0.01ms !important;
  }
}
</style>
