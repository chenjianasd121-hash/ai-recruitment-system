<script setup lang="ts">
import { computed, ref } from 'vue'
import AuthInfoDialog from '@/components/auth/AuthInfoDialog.vue'

type InfoType = 'terms' | 'privacy' | 'security' | 'support' | 'help'
type FooterInfoLink = { label: string; type: InfoType }

const defaultLinks: FooterInfoLink[] = [
  { label: '隐私政策', type: 'privacy' },
  { label: '帮助文档', type: 'help' },
  { label: '联系支持', type: 'support' }
]

const props = defineProps<{
  links?: FooterInfoLink[]
}>()

const infoDialog = ref<InfoType | ''>('')
const footerLinks = computed(() => props.links ?? defaultLinks)
const dialogType = computed<InfoType>(() => infoDialog.value || 'help')
</script>

<template>
  <footer class="mt-8 flex w-full items-center justify-center gap-4 border-t border-[#c4c5d7]/30 py-4 text-center text-[#585f6c]">
    <button
      v-for="link in footerLinks"
      :key="link.type"
      class="text-[12px] leading-[18px] underline transition-colors hover:text-[#0037b0]"
      type="button"
      @click="infoDialog = link.type"
    >
      {{ link.label }}
    </button>
  </footer>
  <AuthInfoDialog v-if="infoDialog" :open="Boolean(infoDialog)" :type="dialogType" @close="infoDialog = ''" />
</template>
