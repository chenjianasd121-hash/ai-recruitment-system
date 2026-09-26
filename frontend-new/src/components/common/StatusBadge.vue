<script setup lang="ts">
import type { BadgeVariant } from '@/services/adapters/status.adapter'
withDefaults(defineProps<{ variant?: BadgeVariant; label?: string }>(), { variant: 'neutral' })
</script>

<template>
  <span class="inline-flex items-center rounded-full px-2.5 py-1 text-xs font-semibold" :class="[
    variant === 'success' && 'bg-status-success/10 text-status-success',
    variant === 'warning' && 'bg-status-warning/10 text-status-warning',
    variant === 'error' && 'bg-status-error/10 text-status-error',
    variant === 'info' && 'bg-status-info/10 text-status-info',
    variant === 'neutral' && 'bg-surface-variant text-on-surface-variant'
  ]">
    <slot>{{ label }}</slot>
  </span>
</template>
