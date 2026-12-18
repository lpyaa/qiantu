<script setup lang="ts">
import { ref, watch, onUnmounted } from 'vue'
import logoUrl from '@shared/assets/logo.png'

const props = defineProps<{
  /** 是否触发动画，从 false → true 时触发一次，自动归零 */
  show: boolean
  /** 显示的版本号，如 'v2.7.0'（一般来源 SystemConfig.versions.release） */
  version: string
  /** 动画总时长（ms），默认 1800ms */
  duration?: number
}>()

const emit = defineEmits<{
  'update:show': [value: boolean]
}>()

const visible = ref(false)
let hideTimer: number | null = null

watch(
  () => props.show,
  (val) => {
    if (val) {
      visible.value = true
      if (hideTimer) clearTimeout(hideTimer)
      hideTimer = window.setTimeout(() => {
        visible.value = false
        emit('update:show', false)
      }, props.duration ?? 1800)
    } else {
      visible.value = false
    }
  }
)

onUnmounted(() => {
  if (hideTimer) clearTimeout(hideTimer)
})
</script>

<template>
  <Teleport to="body">
    <Transition name="va-fade">
      <div v-if="visible" class="va-overlay" role="status">
        <div class="va-content">
          <img :src="logoUrl" alt="钱途" class="va-logo" />
          <div class="va-app-name">钱途</div>
          <span>AI 个性化财务管家</span><div class="va-version-chip">{{ version }}</div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.va-overlay{position:fixed;inset:0;z-index:9998;display:grid;place-items:center;pointer-events:none;background:#10193666;backdrop-filter:blur(6px)}
.va-content{display:grid;justify-items:center;padding:36px 24px 0;box-sizing:border-box;width:min(84vw,400px);aspect-ratio:1;background:#e3e4ff url('/qiantu.webp') center/cover;border-radius:28px;align-content:start;color:#182852;position:relative;box-shadow:0 18px 60px #11193655}
.va-logo{width:52px}.va-app-name{font-size:26px;font-weight:800;margin:6px 0}.va-content span{font-size:13px}
.va-version-chip{position:absolute;bottom:20px;background:#142455cb;border-radius:24px;padding:5px 16px;color:white;font-size:13px}
.va-fade-enter-active,.va-fade-leave-active{transition:opacity .25s}.va-fade-enter-from,.va-fade-leave-to{opacity:0}
@media(prefers-reduced-motion:reduce){.va-fade-enter-active,.va-fade-leave-active{transition:none}}
</style>