<script setup lang="ts">
defineProps<{
  title?: string
}>()
</script>

<template>
  <view class="m-page">
    <view v-if="title" class="m-head-row">
      <text class="m-page-title">{{ title }}</text>
    </view>
    <slot />
  </view>
</template>
