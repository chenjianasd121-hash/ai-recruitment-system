<script setup lang="ts">
import type { Component } from 'vue'

defineProps<{ title: string; value: string | number; description?: string; icon?: Component; tone?: 'primary' | 'success' | 'warning' | 'info' }>()
</script>

<template>
  <div class="rounded-xl border border-outline-variant bg-white p-5 shadow-sm">
    <div class="flex items-start justify-between gap-4">
      <div>
        <p class="text-sm text-on-surface-variant">{{ title }}</p>
        <p class="mt-2 font-headline text-3xl font-extrabold text-on-surface">{{ value }}</p>
        <p v-if="description" class="mt-1 text-xs text-on-surface-variant">{{ description }}</p>
      </div>
      <div class="rounded-xl p-3" :class="[
        (!tone || tone === 'primary') && 'bg-primary/10 text-primary',
        tone === 'success' && 'bg-status-success/10 text-status-success',
        tone === 'warning' && 'bg-status-warning/10 text-status-warning',
        tone === 'info' && 'bg-status-info/10 text-status-info'
      ]">
        <component :is="icon" v-if="icon" class="h-5 w-5" />
      </div>
    </div>
  </div>
</template>
