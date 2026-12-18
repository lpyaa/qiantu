<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref } from 'vue'
import { financeLearningApi } from '@shared/api/financeLearning'

const props = defineProps<{ articleId: string; index: number; alt: string }>()
const container = ref<HTMLElement>()
const url = ref('')
const loading = ref(false)
const failed = ref(false)
let observer: IntersectionObserver | undefined
let disposed = false

function imageError() {
  if (url.value) URL.revokeObjectURL(url.value)
  url.value = ''
  failed.value = true
}

async function load() {
  if (loading.value || url.value) return
  loading.value = true
  failed.value = false
  try {
    const response = await financeLearningApi.image(props.articleId, props.index)
    if (!disposed) url.value = URL.createObjectURL(response.data)
  } catch { if (!disposed) failed.value = true }
  finally { loading.value = false }
}

onMounted(() => {
  if (!('IntersectionObserver' in window)) { load(); return }
  observer = new IntersectionObserver(entries => {
    if (entries.some(entry => entry.isIntersecting)) { observer?.disconnect(); load() }
  }, { rootMargin: '300px' })
  if (container.value) observer.observe(container.value)
})
onBeforeUnmount(() => { disposed = true; observer?.disconnect(); if (url.value) URL.revokeObjectURL(url.value) })
</script>

<template>
  <figure ref="container" class="article-image">
    <img v-if="url" :src="url" :alt="alt || '文章配图'" @error="imageError" />
    <div v-else class="image-placeholder" role="status">
      <template v-if="failed">图片暂时无法加载 <button type="button" @click="load">重新加载</button></template>
      <template v-else>正在加载文章配图…</template>
    </div>
    <figcaption v-if="alt">{{ alt }}</figcaption>
  </figure>
</template>

<style scoped>
.article-image { margin: 24px 0; }
img { display: block; max-width: 100%; height: auto; margin: auto; border-radius: 8px; }
.image-placeholder { padding: 36px 16px; text-align: center; color: var(--color-text-tertiary); background: var(--color-bg-container); border-radius: 10px; font-size: 13px; }
button { border: 0; background: transparent; color: var(--theme-primary); cursor: pointer; padding: 8px; }
figcaption { text-align: center; color: var(--color-text-tertiary); font-size: 12px; margin-top: 8px; overflow-wrap: anywhere; }
</style>
