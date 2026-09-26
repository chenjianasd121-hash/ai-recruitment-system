<script setup lang="ts">
withDefaults(defineProps<{
  variant?: 'primary' | 'secondary' | 'ghost' | 'danger'
  size?: 'sm' | 'md' | 'lg'
  loading?: boolean
  type?: 'button' | 'submit' | 'reset'
}>(), {
  variant: 'primary',
  size: 'md',
  type: 'button'
})
</script>

<template>
  <button
    :type="type"
    :disabled="loading"
    class="inline-flex items-center justify-center gap-2 rounded-lg font-medium transition disabled:opacity-60"
    :class="[
      size === 'sm' && 'px-3 py-1.5 text-sm',
      size === 'md' && 'px-4 py-2 text-sm',
      size === 'lg' && 'px-5 py-3 text-base',
      variant === 'primary' && 'bg-primary text-white shadow-sm hover:bg-primary-container',
      variant === 'secondary' && 'border border-outline-variant bg-white text-on-surface hover:bg-surface',
      variant === 'ghost' && 'text-on-surface-variant hover:bg-surface-variant/60',
      variant === 'danger' && 'bg-status-error text-white hover:brightness-95'
    ]"
  >
    <span v-if="loading" class="h-4 w-4 animate-spin rounded-full border-2 border-current border-t-transparent" />
    <slot />
  </button>
</template>
