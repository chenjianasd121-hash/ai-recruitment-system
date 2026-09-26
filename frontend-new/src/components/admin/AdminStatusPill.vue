<script setup lang="ts">
defineProps<{ tone?: 'success' | 'warning' | 'error' | 'info' | 'neutral' }>()
</script>

<template>
  <span
    class="inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-xs font-semibold"
    :class="{
      'bg-emerald-50 text-emerald-700': tone === 'success',
      'bg-amber-50 text-amber-700': tone === 'warning',
      'bg-red-50 text-red-700': tone === 'error',
      'bg-blue-50 text-blue-700': !tone || tone === 'info',
      'bg-slate-100 text-slate-600': tone === 'neutral'
    }"
  >
    <span class="h-1.5 w-1.5 rounded-full" :class="{
      'bg-emerald-500': tone === 'success',
      'bg-amber-500': tone === 'warning',
      'bg-red-500': tone === 'error',
      'bg-blue-500': !tone || tone === 'info',
      'bg-slate-400': tone === 'neutral'
    }" />
    <slot />
  </span>
</template>
