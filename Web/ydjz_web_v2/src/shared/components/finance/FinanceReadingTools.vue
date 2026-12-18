<script setup lang="ts">
import { nextTick, ref, watch } from 'vue'
import { Bookmark, Highlighter, MessageSquare, NotebookPen, MessageCircle } from 'lucide-vue-next'
import { financeReadingApi, type ReadingState, type ReadingNote, type ReadingNoteInput } from '@shared/api/financeReading'
const props = defineProps<{ articleKey: string }>()
const emit=defineEmits<{askAi:[text:string]}>()
const state = ref<ReadingState>({favorite:false,notes:[],comments:[]})
const busy = ref(false)
const ready = ref(false)
const error = ref('')
const comment = ref('')
const pending = ref<ReadingNoteInput | null>(null)
const editor = ref<ReadingNoteInput | null>(null)
const editingId = ref<string>()
const noteInput = ref<HTMLTextAreaElement>()
const panel = ref<HTMLElement>()
let revision = 0
async function load() {
  const current = ++revision
  const key = props.articleKey
  ready.value = false
  error.value = ''
  try {
    const result = await financeReadingApi.state(key)
    if (current === revision) {state.value=result.data.data;ready.value=true}
  } catch { if (current === revision) error.value='收藏与笔记加载失败，请重试。' }
}
watch(() => props.articleKey, () => {
  state.value={favorite:false,notes:[],comments:[]};pending.value=null;editor.value=null;comment.value='';load()
}, {immediate:true})
async function run(action: (key:string) => Promise<unknown>, done?: () => void) {
  if (busy.value || !ready.value) return
  const key = props.articleKey
  busy.value=true;error.value=''
  try {
    await action(key)
    if (key === props.articleKey) {done?.();await load()}
  } catch (e) { if (key === props.articleKey) error.value=e instanceof Error?e.message:'保存失败，请重试。' }
  finally {busy.value=false}
}
function select(value:ReadingNoteInput) { if (ready.value) pending.value=value }
function cancelSelection() { pending.value=null;window.getSelection()?.removeAllRanges() }
function askAi(text='') {emit('askAi',text);cancelSelection()}
async function edit(note?:ReadingNote) {
  const input=note || pending.value
  if (!input) return
  editingId.value=note?.id
  editor.value={blockKey:input.blockKey,startOffset:input.startOffset,endOffset:input.endOffset,quote:input.quote,note:input.note,color:input.color}
  pending.value=null
  await nextTick();noteInput.value?.focus()
}
function save(input:ReadingNoteInput,id?:string) {
  run(key=>financeReadingApi.saveNote(key,input,id),()=>{pending.value=null;editor.value=null;window.getSelection()?.removeAllRanges()})
}
function locate(note:ReadingNote) {
  const reader=panel.value?.closest('article')
  const block=reader?.querySelector<HTMLElement>(`[data-reading-block="${note.blockKey}"]`)
  if (!block || block.textContent?.slice(note.startOffset,note.endOffset)!==note.quote) {error.value='原文段落已变化，高亮暂无法定位；你的摘录与笔记仍已保留。';return}
  block.scrollIntoView({behavior:'smooth',block:'center'})
}
defineExpose({load})
</script>

<template>
  <div class="reading-tools">
    <div class="reading-actions">
      <button type="button" :class="{saved:state.favorite}" :aria-pressed="state.favorite" :disabled="busy || !ready" @click="run(key=>financeReadingApi.favorite(key,!state.favorite))"><Bookmark :size="17" :fill="state.favorite?'currentColor':'none'" />{{ state.favorite?'已收藏':'收藏文章' }}</button>
      <button type="button" @click="panel?.scrollIntoView({behavior:'smooth',block:'start'})"><NotebookPen :size="17" />笔记 {{ state.notes.length }}</button>
      <button type="button" @click="panel?.scrollIntoView({behavior:'smooth',block:'start'})"><MessageSquare :size="17" />评论 {{ state.comments.length }}</button>
      <button type="button" @click="askAi()"><MessageCircle :size="17" />AI 伴读</button>
    </div>
    <p class="selection-hint"><Highlighter :size="14" />选中同一段正文中的文字，可高亮或写笔记；笔记仅当前账户可见。</p>
    <p v-if="error" class="reading-error" role="alert">{{ error }} <button v-if="!ready" type="button" @click="load">重试</button></p>
    <slot :notes="state.notes" :select="select" />
    <div ref="panel" class="reading-panel">
      <section aria-label="我的高亮与笔记">
        <h2><NotebookPen :size="19" />我的高亮与笔记 <small>{{ state.notes.length }}</small></h2>
        <p v-if="!state.notes.length" class="muted">选中正文中的一段文字，留下你的思考。</p>
        <div v-for="note in state.notes" :key="note.id" class="note-item">
          <blockquote :class="note.color">{{ note.quote }}</blockquote>
          <p v-if="note.note" class="user-text">{{ note.note }}</p>
          <div class="item-actions"><button type="button" @click="locate(note)">定位原文</button><button type="button" :disabled="busy" @click="edit(note)">编辑笔记</button><button type="button" :disabled="busy" @click="run(key=>financeReadingApi.deleteNote(key,note.id))">删除高亮与笔记</button></div>
        </div>
      </section>
      <section aria-label="文章评论">
        <h2><MessageSquare :size="19" />文章评论 <small>{{ state.comments.length }}</small></h2>
        <p class="muted">评论对阅读此文章的用户可见。请围绕文章交流。</p>
        <form @submit.prevent="run(key=>financeReadingApi.comment(key,comment.trim()),()=>comment='')">
          <textarea v-model="comment" aria-label="评论内容" placeholder="分享你的看法…" maxlength="1000" rows="3" :disabled="!ready" />
          <div class="comment-submit"><span>{{ comment.length }}/1000</span><button type="submit" :disabled="busy || !ready || !comment.trim()">{{ busy?'保存中…':'发表评论' }}</button></div>
        </form>
        <p v-if="!state.comments.length" class="muted">还没有评论。</p>
        <div v-for="item in state.comments" :key="item.id" class="comment-item"><div class="comment-author"><strong>{{ item.author }}<small v-if="item.mine">（我）</small></strong><time>{{ new Date(item.createdAt).toLocaleString('zh-CN') }}</time></div><p class="user-text">{{ item.content }}</p><div v-if="item.mine" class="item-actions"><button type="button" :disabled="busy" @click="run(key=>financeReadingApi.deleteComment(key,item.id))">删除我的评论</button></div></div>
      </section>
    </div>
    <div v-if="pending && !editor" class="selection-bar" role="region" aria-label="选中文字操作"><span>已选 {{ pending.quote.length }} 字</span><button type="button" :disabled="busy" @click="save(pending)"><Highlighter :size="16" />高亮</button><button type="button" :disabled="busy" @click="edit()"><NotebookPen :size="16" />笔记</button><button type="button" @click="askAi(pending.quote)"><MessageCircle :size="16" />问 AI</button><button type="button" aria-label="取消文字选择" @click="cancelSelection">×</button></div>
    <Teleport to="body"><div v-if="editor" class="note-overlay" @click.self="!busy && (editor=null)" @keydown.esc="!busy && (editor=null)"><section class="note-dialog" role="dialog" aria-modal="true" aria-labelledby="note-editor-title"><h2 id="note-editor-title">{{ editingId?'编辑笔记':'高亮与笔记' }}</h2><blockquote>{{ editor.quote }}</blockquote><textarea ref="noteInput" v-model="editor.note" aria-label="笔记内容" rows="5" maxlength="2000" placeholder="写下你的理解或疑问，也可以只保留高亮。" /><div class="color-options" aria-label="高亮颜色"><button v-for="(label,color) in {yellow:'黄色',green:'绿色',blue:'蓝色'}" :key="color" type="button" :class="[color,{chosen:editor.color===color}]" :aria-pressed="editor.color===color" @click="editor.color=color">{{ label }}</button></div><p v-if="error" role="alert" class="reading-error">{{ error }}</p><div class="dialog-actions"><button type="button" :disabled="busy" @click="editor=null">取消</button><button type="button" :disabled="busy" @click="save(editor,editingId)">{{ busy?'保存中…':'保存笔记' }}</button></div></section></div></Teleport>
  </div>
</template>

<style scoped>
.reading-tools { margin-top: 24px; }
button,textarea { font: inherit; }
button { cursor:pointer; border:1px solid var(--color-border); border-radius:9px; background:var(--color-bg-card); color:var(--color-text-secondary); padding:9px 12px; }
button:disabled { opacity:.5;cursor:wait; }
button:focus-visible,textarea:focus-visible { outline:2px solid var(--theme-primary);outline-offset:3px; }
.reading-actions { display:flex;flex-wrap:wrap;gap:9px; }
.reading-actions button,.selection-bar button { display:inline-flex;align-items:center;gap:6px; }
.reading-actions .saved { color:var(--theme-primary);background:var(--theme-primary-soft);border-color:var(--theme-primary); }
.selection-hint { display:flex;gap:6px;align-items:center;font-size:12px;line-height:1.8;color:var(--color-text-tertiary); }
.reading-error { padding:12px;background:var(--color-expense-bg);color:var(--color-expense);border-radius:10px;font-size:13px; }
.reading-panel { border-top:1px solid var(--color-border);margin-top:36px;scroll-margin-top:100px; }
.reading-panel section { padding:20px 0; }
.reading-panel h2 { display:flex;align-items:center;gap:9px;font-size:19px; }
small,.muted { color:var(--color-text-tertiary);font-size:12px;font-weight:400;line-height:1.8; }
.note-item,.comment-item { padding:18px 0;border-bottom:1px solid var(--color-border-light); }
blockquote { margin:10px 0;padding:12px 16px;line-height:1.9;border-left:3px solid var(--theme-sun);background:color-mix(in srgb,var(--theme-sun) 12%,transparent);font-size:14px;white-space:pre-wrap;overflow-wrap:anywhere; }
blockquote.green { border-color:var(--theme-mint);background:color-mix(in srgb,var(--theme-mint) 12%,transparent); }
blockquote.blue { border-color:var(--theme-primary);background:var(--theme-primary-soft); }
.user-text { white-space:pre-wrap;overflow-wrap:anywhere;line-height:1.9;font-size:14px; }
.item-actions { display:flex;flex-wrap:wrap;gap:8px; }
.item-actions button { padding:4px 0;margin-right:10px;border:0;color:var(--theme-primary);background:transparent;font-size:12px; }
textarea { width:100%;box-sizing:border-box;border:1px solid var(--color-border);border-radius:12px;background:var(--color-bg-container);color:var(--color-text-primary);padding:12px;resize:vertical;line-height:1.8; }
.comment-submit,.comment-author { display:flex;align-items:center;justify-content:space-between;gap:12px;margin-top:8px;font-size:12px;color:var(--color-text-tertiary); }
.comment-author strong { color:var(--color-text-secondary); }
.comment-submit button,.dialog-actions button:last-child { background:var(--theme-primary-soft);color:var(--theme-primary);border-color:var(--theme-primary); }
.selection-bar { position:fixed;z-index:110;bottom:28px;left:50%;transform:translateX(-50%);display:flex;align-items:center;gap:8px;white-space:nowrap;padding:10px 14px;border:1px solid var(--color-border);border-radius:15px;background:var(--color-bg-elevated);box-shadow:var(--theme-shadow);font-size:13px; }
.note-overlay { position:fixed;inset:0;z-index:3000;display:flex;align-items:center;justify-content:center;background:rgb(0 0 0 / 35%);padding:20px; }
.note-dialog { width:540px;max-width:100%;max-height:85vh;overflow:auto;box-sizing:border-box;padding:28px;border-radius:20px;background:var(--color-bg-card);color:var(--color-text-primary); }
.note-dialog h2 { font-size:22px;margin:0 0 18px; }
.note-dialog blockquote { max-height:150px;overflow:auto; }
.color-options,.dialog-actions { display:flex;gap:10px;margin-top:16px; }
.color-options .yellow { border-bottom:4px solid var(--theme-sun); }.color-options .green { border-bottom:4px solid var(--theme-mint); }.color-options .blue { border-bottom:4px solid var(--theme-primary); }.color-options .chosen { outline:2px solid var(--theme-primary);outline-offset:2px; }
.dialog-actions { justify-content:flex-end; }
@media(max-width:600px) { .selection-bar{bottom:calc(100px + env(safe-area-inset-bottom));gap:6px;padding:10px;font-size:11px;}.selection-bar button{padding:8px;} .reading-actions{gap:6px;}.reading-actions button{font-size:12px;padding:8px;}.selection-hint{align-items:flex-start;}.note-dialog{padding:22px;}.comment-author{align-items:flex-start;flex-direction:column;gap:4px;} }
</style>
