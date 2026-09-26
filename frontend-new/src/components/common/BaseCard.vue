<script setup lang="ts">
withDefaults(defineProps<{ padded?: boolean; subtle?: boolean }>(), { padded: true })
</script>

<template>
  <section
    class="rounded-xl border shadow-sm"
    :class="[
      subtle ? 'border-outline-variant/70 bg-surface' : 'border-outline-variant bg-white',
      padded && 'p-5'
    ]"
  >
    <slot />
  </section>
</template>
