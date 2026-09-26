<script setup lang="ts">
defineProps<{ title?: string; subtitle?: string; dense?: boolean }>()
</script>

<template>
  <section class="rounded-2xl border border-slate-200 bg-white shadow-sm shadow-slate-200/60" :class="dense ? 'p-4' : 'p-5'">
    <div v-if="title || subtitle || $slots.actions" class="mb-4 flex items-start justify-between gap-4">
      <div>
        <h2 v-if="title" class="font-headline text-lg font-bold text-slate-950">{{ title }}</h2>
        <p v-if="subtitle" class="mt-1 text-sm leading-5 text-slate-500">{{ subtitle }}</p>
      </div>
      <slot name="actions" />
    </div>
    <slot />
  </section>
</template>
