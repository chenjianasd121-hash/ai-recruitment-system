<script setup lang="ts">
defineProps<{ title?: string; description?: string }>()
</script>

<template>
  <div class="flex min-h-48 flex-col items-center justify-center rounded-xl border border-dashed border-outline-variant bg-white p-8 text-center">
    <p class="font-medium text-on-surface">{{ title || '暂无数据' }}</p>
    <p v-if="description" class="mt-1 text-sm text-on-surface-variant">{{ description }}</p>
    <div v-if="$slots.default" class="mt-4">
      <slot />
    </div>
  </div>
</template>
