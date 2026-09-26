<script setup lang="ts">
import type { SelectOption } from '@/types/common'
defineProps<{ label?: string; options: SelectOption[] }>()
const model = defineModel<string | number>()
</script>

<template>
  <label class="block space-y-1.5">
    <span v-if="label" class="text-sm font-medium text-on-surface">{{ label }}</span>
    <select v-model="model" class="w-full rounded-lg border border-outline-variant bg-white px-3 py-2 text-sm outline-none transition focus:border-primary focus:ring-2 focus:ring-primary/10">
      <option v-for="option in options" :key="option.value" :value="option.value">{{ option.label }}</option>
    </select>
  </label>
</template>
