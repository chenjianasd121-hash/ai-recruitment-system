<script setup lang="ts">
defineProps<{ text?: string }>()
</script>

<template>
  <div class="flex min-h-48 items-center justify-center rounded-xl border border-outline-variant bg-white p-8 text-on-surface-variant">
    <span class="mr-3 h-5 w-5 animate-spin rounded-full border-2 border-primary border-t-transparent" />
    {{ text || '加载中...' }}
  </div>
</template>
