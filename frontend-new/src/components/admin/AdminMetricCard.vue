<script setup lang="ts">
import type { Component } from 'vue'

defineProps<{
  title: string
  value: string | number
  caption?: string
  trend?: string
  icon?: Component
  tone?: 'blue' | 'green' | 'amber' | 'red' | 'slate'
  mock?: boolean
}>()
</script>

<template>
  <div class="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm shadow-slate-200/60">
    <div class="flex items-start justify-between gap-3">
      <div>
        <p class="text-sm font-medium text-slate-500">{{ title }}</p>
        <p class="mt-3 font-headline text-3xl font-black tracking-tight text-slate-950">{{ value }}</p>
      </div>
      <div
        class="grid h-11 w-11 place-items-center rounded-xl"
        :class="{
          'bg-blue-50 text-primary': !tone || tone === 'blue',
          'bg-emerald-50 text-emerald-600': tone === 'green',
          'bg-amber-50 text-amber-600': tone === 'amber',
          'bg-red-50 text-red-600': tone === 'red',
          'bg-slate-100 text-slate-600': tone === 'slate'
        }"
      >
        <component :is="icon" v-if="icon" class="h-5 w-5" />
      </div>
    </div>
    <div class="mt-4 flex items-center justify-between gap-3 text-xs">
      <span class="text-slate-500">{{ caption }}</span>
      <span v-if="trend" class="font-semibold text-emerald-600">{{ trend }}</span>
      <span v-if="mock" class="rounded-full bg-amber-50 px-2 py-0.5 font-semibold text-amber-700">演示数据</span>
    </div>
  </div>
</template>
