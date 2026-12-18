<script setup lang="ts">
import { computed, ref, onMounted, onBeforeUnmount } from 'vue'
import type { ReadingNote, ReadingNoteInput } from '@shared/api/financeReading'
const props = defineProps<{ text: string; blockKey: string; notes: ReadingNote[] }>()
const emit = defineEmits<{ select: [value: ReadingNoteInput] }>()
const root = ref<HTMLElement>()
const parts = computed(() => {
  const notes = props.notes.filter(n => n.blockKey === props.blockKey && props.text.slice(n.startOffset, n.endOffset) === n.quote)
  const offsets = [...new Set([0, props.text.length, ...notes.flatMap(n => [n.startOffset, n.endOffset])])].sort((a,b) => a-b)
  return offsets.slice(0,-1).map((start, i) => {
    const end = offsets[i+1]
    const covering = notes.filter(n => n.startOffset <= start && n.endOffset >= end)
    const note = covering[covering.length-1]
    return { text: props.text.slice(start,end), color: note?.color, title: note?.note || '已高亮', start }
  })
})
function select() {
  const selection = window.getSelection()
  if (!root.value || !selection || selection.isCollapsed || !selection.rangeCount) return
  const range = selection.getRangeAt(0)
  if (!root.value.contains(range.startContainer) || !root.value.contains(range.endContainer)) return
  const prefix = range.cloneRange()
  prefix.selectNodeContents(root.value)
  prefix.setEnd(range.startContainer,range.startOffset)
  const startOffset = prefix.toString().length
  const quote = range.toString()
  if (!quote.trim() || quote.length > 2000) return
  emit('select', {blockKey:props.blockKey,startOffset,endOffset:startOffset+quote.length,quote,note:'',color:'yellow'})
}
// 移动浏览器拖动选区手柄时，文字选择会在 touchend 之后更新。
onMounted(() => document.addEventListener('selectionchange',select))
onBeforeUnmount(() => document.removeEventListener('selectionchange',select))
</script>
<template><span ref="root" :data-reading-block="blockKey" @mouseup="select" @touchend="select" @keyup="select"><template v-for="part in parts" :key="part.start"><mark v-if="part.color" :class="part.color" :title="part.title">{{ part.text }}</mark><template v-else>{{ part.text }}</template></template></span></template>
<style scoped>
mark { color: inherit; border-radius: 3px; padding: 1px 0; box-decoration-break: clone; }
mark.yellow { background: color-mix(in srgb, var(--theme-sun) 45%, transparent); }
mark.green { background: color-mix(in srgb, var(--theme-mint) 35%, transparent); }
mark.blue { background: color-mix(in srgb, var(--theme-primary) 30%, transparent); }
</style>
