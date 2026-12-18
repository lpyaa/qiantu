<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Bookmark, NotebookPen } from 'lucide-vue-next'
import { financeReadingApi, type SavedReading } from '@shared/api/financeReading'
const props=defineProps<{keyword:string}>()
const items=ref<SavedReading[]>([])
const filter=ref('全部')
const loading=ref(false)
const error=ref('')
const visible=computed(()=>items.value.filter(item=>(filter.value!=='收藏' || item.favorite) && (filter.value!=='有笔记' || item.noteCount>0) && item.article.title.toLowerCase().includes(props.keyword.trim().toLowerCase())))
async function load() {loading.value=true;error.value='';try{items.value=(await financeReadingApi.collection()).data.data}catch{error.value='暂时无法加载收藏与笔记。'}finally{loading.value=false}}
function target(item:SavedReading) {return {path:item.article.key.startsWith('local:')?`/finance-learning/article/${item.article.key.slice(6)}`:`/finance-learning/read/${item.article.key.slice(9)}`,query:{from:'saved'}}}
onMounted(load)
</script>
<template>
  <section class="collection"><h2>我的收藏与笔记</h2><p class="muted">保存值得重读的文章，继续整理自己的思考。</p><div class="collection-filters"><button v-for="name in ['全部','收藏','有笔记']" :key="name" type="button" :aria-pressed="filter===name" :class="{active:filter===name}" @click="filter=name">{{ name }}</button><button type="button" :disabled="loading" @click="load">刷新</button></div><p v-if="error" role="alert">{{ error }}</p><p v-if="loading" role="status">正在加载…</p><p v-else-if="!visible.length" class="empty">{{ keyword || filter!=='全部'?'没有匹配的收藏或笔记。':'还没有收藏或笔记。打开一篇文章，点击收藏或选中文字高亮。' }}</p><div v-else class="saved-list"><router-link v-for="item in visible" :key="item.article.key" :to="target(item)"><div><span class="muted">{{ item.article.source }}</span><h3>{{ item.article.title }}</h3><div class="saved-meta"><span v-if="item.favorite"><Bookmark :size="14" />已收藏</span><span><NotebookPen :size="14" />{{ item.noteCount }} 条高亮笔记</span></div></div><span aria-hidden="true">→</span></router-link></div></section>
</template>
<style scoped>
.collection{color:var(--color-text-primary)}h2{font-size:21px;margin:0 0 8px}.muted{font-size:12px;color:var(--color-text-tertiary);line-height:1.8}.collection-filters{display:flex;gap:8px;margin:20px 0}button{padding:8px 16px;border:1px solid var(--color-border);border-radius:20px;background:var(--color-bg-card);color:var(--color-text-secondary);cursor:pointer}.active{color:var(--theme-primary);border-color:var(--theme-primary);background:var(--theme-primary-soft)}.empty{padding:48px 24px;text-align:center;border:1px dashed var(--color-border);border-radius:18px;font-size:14px;color:var(--color-text-tertiary);line-height:1.9}.saved-list{border:1px solid var(--color-border);border-radius:18px;background:var(--color-bg-card);overflow:hidden}.saved-list a{display:flex;justify-content:space-between;align-items:center;gap:16px;color:inherit;text-decoration:none;padding:24px;border-bottom:1px solid var(--color-border-light)}.saved-list a:last-child{border:0}.saved-list a:hover{background:var(--color-bg-container)}h3{font-size:17px;line-height:1.7;margin:6px 0 12px}.saved-meta{display:flex;flex-wrap:wrap;gap:16px;color:var(--theme-primary);font-size:12px}.saved-meta span{display:flex;align-items:center;gap:5px}
</style>
