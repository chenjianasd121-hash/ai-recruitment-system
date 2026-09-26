<script setup lang="ts">
defineProps<{ open: boolean; title?: string }>()
defineEmits<{ close: [] }>()
</script>

<template>
  <Teleport to="body">
    <div v-if="open" class="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4 backdrop-blur-sm" @click.self="$emit('close')">
      <div class="w-full max-w-xl rounded-2xl border border-outline-variant bg-white p-6 shadow-2xl">
        <div v-if="title" class="mb-4 flex items-center justify-between">
          <h3 class="font-headline text-xl font-bold text-on-surface">{{ title }}</h3>
          <button class="rounded-lg px-2 py-1 text-on-surface-variant hover:bg-surface" @click="$emit('close')">×</button>
        </div>
        <slot />
      </div>
    </div>
  </Teleport>
</template>
