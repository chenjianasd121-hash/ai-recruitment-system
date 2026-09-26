<script setup lang="ts">
defineProps<{ values: number[]; tone?: 'blue' | 'green' | 'amber' | 'red' }>()
</script>

<template>
  <div class="flex h-20 items-end gap-2">
    <div
      v-for="(value, index) in values"
      :key="index"
      class="flex-1 rounded-t-md opacity-90"
      :class="{
        'bg-primary': !tone || tone === 'blue',
        'bg-emerald-500': tone === 'green',
        'bg-amber-500': tone === 'amber',
        'bg-red-500': tone === 'red'
      }"
      :style="{ height: `${Math.max(10, Math.min(100, value))}%` }"
    />
  </div>
</template>
