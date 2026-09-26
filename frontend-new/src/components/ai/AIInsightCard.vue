<script setup lang="ts">
defineProps<{ title: string; description?: string; isMock?: boolean }>()
</script>

<template>
  <div class="rounded-xl border border-ai-accent/20 bg-gradient-to-br from-ai-accent/10 to-primary/5 p-5">
    <div class="mb-3 flex items-center justify-between gap-3">
      <h3 class="font-semibold text-on-surface">{{ title }}</h3>
      <span v-if="isMock" class="rounded-full bg-status-warning/10 px-2 py-1 text-xs font-semibold text-status-warning">演示数据</span>
    </div>
    <p v-if="description" class="text-sm leading-6 text-on-surface-variant">{{ description }}</p>
    <slot />
  </div>
</template>
