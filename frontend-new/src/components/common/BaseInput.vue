<script setup lang="ts">
defineProps<{ label?: string; error?: string; placeholder?: string; type?: string }>()
const model = defineModel<string | number>()
</script>

<template>
  <label class="block space-y-1.5">
    <span v-if="label" class="text-sm font-medium text-on-surface">{{ label }}</span>
    <input v-model="model" :type="type || 'text'" :placeholder="placeholder" class="w-full rounded-lg border border-outline-variant bg-white px-3 py-2 text-sm outline-none transition focus:border-primary focus:ring-2 focus:ring-primary/10" />
    <span v-if="error" class="text-xs text-status-error">{{ error }}</span>
  </label>
</template>
