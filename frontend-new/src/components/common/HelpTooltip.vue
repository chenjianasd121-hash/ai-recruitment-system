<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref } from 'vue'

defineProps<{
  content: string
}>()

const triggerRef = ref<HTMLElement | null>(null)
const panelRef = ref<HTMLElement | null>(null)
const visible = ref(false)
const panelStyle = ref<Record<string, string>>({})

function updatePosition() {
  const trigger = triggerRef.value
  const panel = panelRef.value
  if (!trigger || !panel) return

  const triggerRect = trigger.getBoundingClientRect()
  const panelRect = panel.getBoundingClientRect()
  const viewportPadding = 14
  const idealLeft = triggerRect.left + triggerRect.width / 2
  const halfWidth = panelRect.width / 2
  const left = Math.min(
    window.innerWidth - viewportPadding - halfWidth,
    Math.max(viewportPadding + halfWidth, idealLeft)
  )

  panelStyle.value = {
    left: `${left}px`,
    top: `${Math.max(viewportPadding, triggerRect.top - 9)}px`
  }
}

async function show() {
  visible.value = true
  await nextTick()
  updatePosition()
  window.addEventListener('scroll', updatePosition, true)
  window.addEventListener('resize', updatePosition)
}

function hide() {
  visible.value = false
  window.removeEventListener('scroll', updatePosition, true)
  window.removeEventListener('resize', updatePosition)
}

onBeforeUnmount(hide)
</script>

<template>
  <span
    ref="triggerRef"
    class="help-tooltip-trigger"
    @mouseenter="show"
    @mouseleave="hide"
    @focusin="show"
    @focusout="hide"
  >
    <slot />
  </span>

  <Teleport to="body">
    <Transition name="help-tooltip-fade">
      <div
        v-if="visible"
        ref="panelRef"
        class="help-tooltip-panel"
        :style="panelStyle"
        role="tooltip"
      >
        {{ content }}
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.help-tooltip-trigger {
  display: inline-flex;
  flex: none;
  align-items: center;
}

.help-tooltip-panel {
  position: fixed;
  z-index: 10000;
  width: max-content;
  max-width: min(380px, calc(100vw - 28px));
  transform: translateY(-100%);
  pointer-events: none;
  border: 1px solid #d8e2f0;
  border-radius: 7px;
  padding: 9px 12px;
  color: #334155;
  background: #ffffff;
  box-shadow: 0 12px 30px rgba(37, 52, 78, 0.16);
  font-size: 12px;
  font-weight: 500;
  line-height: 1.7;
  text-align: left;
  white-space: normal;
}

.help-tooltip-fade-enter-active,
.help-tooltip-fade-leave-active {
  transition: opacity 120ms ease, transform 120ms ease;
}

.help-tooltip-fade-enter-from,
.help-tooltip-fade-leave-to {
  opacity: 0;
  transform: translateY(calc(-100% + 4px));
}
</style>
