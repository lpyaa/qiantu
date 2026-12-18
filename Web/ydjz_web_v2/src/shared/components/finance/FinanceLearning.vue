<script setup lang="ts">
import { computed, onMounted, ref, watch, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, ArrowUpRight, BookOpen, Clock3, Newspaper, RefreshCw, Search } from 'lucide-vue-next'
import { financeLearningApi, type FinanceFeed, type FinanceArticleDetail } from '@shared/api/financeLearning'
import FinanceArticleImage from './FinanceArticleImage.vue'
import FinanceReadingTools from './FinanceReadingTools.vue'
import AnnotatedText from './AnnotatedText.vue'
import FinanceReadingCollection from './FinanceReadingCollection.vue'
import FinanceArticleChat from './FinanceArticleChat.vue'
import type { ReaderAIContext } from '@shared/api/financeReaderAI'
import { financeLessons } from '@shared/constants/financeLessons'

const route = useRoute()
const router = useRouter()
const tab = ref<'news' | 'lessons' | 'saved'>('news')
const keyword = ref('')
const source = ref('全部')
const category = ref('全部')
const loading = ref(false)
const error = ref('')
const feed = ref<FinanceFeed | null>(null)
const lesson = computed(() => financeLessons.find(item => item.id === route.params.articleId))
const isDetail = computed(() => typeof route.params.articleId === 'string')
const isExternal = computed(() => typeof route.params.externalId === 'string')
const articleDetail = ref<FinanceArticleDetail | null>(null)
const articleLoading = ref(false)
const articleError = ref('')
const aiSelection=ref<{text:string;id:number}>()
function askArticleAI(text:string){aiSelection.value={text,id:Date.now()}}
const aiContext=computed<ReaderAIContext|null>(()=>{
  let key='',title='',source='',text=''
  if(isExternal.value && articleDetail.value){
    const article=articleDetail.value.article
    key=`external:${article.id}`;title=article.title;source=article.source
    text=articleDetail.value.blocks.map((block,index)=>block.type==='image'?'':`【段落${index+1}】${block.text}`).filter(Boolean).join('\n\n')
  }else if(isDetail.value && lesson.value){
    key=`local:${lesson.value.id}`;title=lesson.value.title;source='钱途 站内知识'
    text=[`【段落0】${lesson.value.summary}`,...lesson.value.sections.map((section,index)=>`【段落${index+1}】${section.title}\n${section.text}`)].join('\n\n')
  }else return null
  return {key,title,source,text:text.slice(0,18000),truncated:text.length>18000}
})
let articleRequest = 0

async function loadArticle() {
  const request = ++articleRequest
  const id = route.params.externalId
  articleDetail.value = null
  articleError.value = ''
  articleLoading.value = typeof id === 'string'
  if (typeof id !== 'string') return
  try {
    const response = await financeLearningApi.article(id)
    if (request === articleRequest) articleDetail.value = response.data.data
  } catch (error: unknown) {
    if (request === articleRequest) articleError.value = error instanceof Error ? error.message : '暂时无法加载全文，请稍后重试。'
  } finally {
    if (request === articleRequest) articleLoading.value = false
  }
}
watch(() => route.params.externalId, async () => {
  loadArticle()
  if (isExternal.value) { await nextTick(); window.scrollTo({ top: 0 }) }
}, { immediate: true })
const categories = ['全部', ...new Set(financeLessons.map(item => item.category))]
const matches = (text: string) => text.toLowerCase().includes(keyword.value.trim().toLowerCase())
const news = computed(() => (feed.value?.articles ?? []).filter(item =>
  (source.value === '全部' || source.value === item.source) && matches(`${item.title} ${item.summary}`)))
const externalLessons = computed(() => (feed.value?.knowledgeArticles ?? []).filter(item => matches(item.title)))
const knowledgeStatus = computed(() => feed.value?.sources.find(item => item.name === '中国投资者网'))
const lessons = computed(() => financeLessons.filter(item =>
  (category.value === '全部' || category.value === item.category) && matches(`${item.title} ${item.summary} ${item.sections.map(s => s.text).join(' ')}`)))
const sourceLabel = { ok: '正常', stale: '暂不可用，显示缓存', unavailable: '暂不可用' }

function dateLabel(value: string | null) {
  if (!value) return '时间未提供'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '时间未提供' : date.toLocaleString('zh-CN', {
    month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false,
  })
}

async function loadNews() {
  if (loading.value) return
  loading.value = true
  error.value = ''
  try {
    feed.value = (await financeLearningApi.news()).data.data
  } catch {
    error.value = '暂时无法获取财经资讯，请稍后重试。你也可以先阅读基础知识。'
  } finally {
    loading.value = false
  }
}

function backToLessons() {
  tab.value = route.query.from === 'saved' ? 'saved' : 'lessons'
  router.push('/finance-learning')
}

function backToList() {
  tab.value = route.query.from === 'saved' ? 'saved' : route.query.from === 'lessons' ? 'lessons' : 'news'
  router.push('/finance-learning')
}

onMounted(loadNews)
</script>

<template>
  <div class="finance-learning" :class="{'with-ai-reader':aiContext}">
    <template v-if="isExternal">
      <button class="back-button" type="button" @click="backToList"><ArrowLeft :size="17" /> 返回{{ route.query.from === 'saved' ? '我的阅读' : route.query.from === 'lessons' ? '基础知识' : '财经热点' }}</button>
      <div v-if="articleLoading" class="empty-state" role="status"><RefreshCw class="spinning" :size="28" /><p>正在加载文章全文…</p></div>
      <div v-else-if="articleError" class="empty-state" role="alert"><BookOpen :size="32" /><h2>全文暂时无法加载</h2><p>{{ articleError }}</p><button type="button" @click="loadArticle">重新加载全文</button></div>
      <article v-else-if="articleDetail" class="lesson-reader external-reader">
        <div class="eyebrow"><Newspaper :size="16" /> {{ articleDetail.article.source }}</div>
        <h1>{{ articleDetail.article.title }}</h1>
        <p class="article-meta">{{ dateLabel(articleDetail.article.publishedAt) }} · 站内阅读</p>
        <FinanceReadingTools :article-key="`external:${articleDetail.article.id}`" v-slot="{notes,select}" @ask-ai="askArticleAI"><div class="article-body">
          <template v-for="(block, index) in articleDetail.blocks" :key="`${articleDetail.article.id}-${index}`">
            <FinanceArticleImage v-if="block.type === 'image'" :article-id="articleDetail.article.id" :index="index" :alt="block.text" />
            <h2 v-else-if="block.type === 'heading'"><AnnotatedText :text="block.text" :block-key="`external-${index}`" :notes="notes" @select="select" /></h2>
            <p v-else><AnnotatedText :text="block.text" :block-key="`external-${index}`" :notes="notes" @select="select" /></p>
          </template>
        </div></FinanceReadingTools>
        <p v-if="articleDetail.hasUnsupportedMedia" class="reader-note">本文包含视频或交互内容，暂无法在站内呈现这部分内容。</p>
        <p class="reader-note">来源：{{ articleDetail.article.source }}，版权归原作者及来源网站所有。<a :href="articleDetail.article.url" target="_blank" rel="noopener noreferrer">查看原始页面</a></p>
      </article>
    </template>
    <template v-else-if="isDetail">
      <button class="back-button" type="button" @click="backToLessons"><ArrowLeft :size="17" /> 返回理财学堂</button>
      <article v-if="lesson" class="lesson-reader">
        <div class="eyebrow"><BookOpen :size="16" /> {{ lesson.category }} · 入门学习</div>
        <h1>{{ lesson.title }}</h1>
        <p class="article-meta">钱途 站内知识 · 约 {{ lesson.minutes }} 分钟</p>
        <FinanceReadingTools :article-key="`local:${lesson.id}`" v-slot="{notes,select}" @ask-ai="askArticleAI">
        <p class="reader-intro"><AnnotatedText :text="lesson.summary" block-key="local-0" :notes="notes" @select="select" /></p>
        <section v-for="(section, index) in lesson.sections" :key="section.title">
          <h2><span>{{ String(index + 1).padStart(2, '0') }}</span>{{ section.title }}</h2>
          <p><AnnotatedText :text="section.text" :block-key="`local-${index+1}`" :notes="notes" @select="select" /></p>
        </section>
        </FinanceReadingTools>
        <p class="reader-note">本文为通识学习内容，仅用于理解基本概念，不构成具体投资建议。</p>
      </article>
      <div v-else class="empty-state"><BookOpen :size="32" /><h2>这篇文章不存在</h2><button type="button" @click="backToLessons">返回基础知识</button></div>
    </template>

    <template v-else>
      <header class="learning-hero">
        <div>
          <div class="eyebrow"><BookOpen :size="17" /> 每天学一点，让钱更有方向</div>
          <h1>理财学堂<span>从看懂，到从容。</span></h1>
          <p>读财经热点，补理财常识，从理解自己的每一笔钱开始。</p>
        </div>
        <div class="hero-symbol" aria-hidden="true"><BookOpen :size="64" :stroke-width="1.2" /><span>LEARN & GROW</span></div>
      </header>

      <div class="learning-toolbar">
        <div class="tabs" role="tablist" aria-label="内容类型">
          <button id="news-tab" type="button" role="tab" :aria-selected="tab === 'news'" aria-controls="learning-panel" :class="{ active: tab === 'news' }" @click="tab = 'news'; keyword = ''"><Newspaper :size="18" />财经热点</button>
          <button id="lessons-tab" type="button" role="tab" :aria-selected="tab === 'lessons'" aria-controls="learning-panel" :class="{ active: tab === 'lessons' }" @click="tab = 'lessons'; keyword = ''"><BookOpen :size="18" />基础知识</button>
          <button id="saved-tab" type="button" role="tab" :aria-selected="tab === 'saved'" aria-controls="learning-panel" :class="{ active: tab === 'saved' }" @click="tab = 'saved'; keyword = ''"><BookOpen :size="18" />我的阅读</button>
        </div>
        <label class="search-box"><Search :size="17" /><input v-model="keyword" type="search" :placeholder="tab === 'news' ? '搜索财经资讯' : tab === 'saved' ? '搜索收藏与笔记' : '搜索理财知识'" aria-label="搜索文章" /></label>
      </div>

      <div id="learning-panel" role="tabpanel" :aria-labelledby="`${tab === 'lessons' ? 'lessons' : tab === 'saved' ? 'saved' : 'news'}-tab`">
        <FinanceReadingCollection v-if="tab === 'saved'" :keyword="keyword" />
        <template v-else-if="tab === 'news'">
          <div class="section-heading">
            <div><h2>财经热点 <span>{{ news.length }} 篇</span></h2><p>按发布时间排序 · 点击文章在系统内阅读全文</p></div>
            <button class="refresh-button" type="button" :disabled="loading" @click="loadNews"><RefreshCw :size="15" :class="{ spinning: loading }" />{{ loading ? '加载中' : '刷新' }}</button>
          </div>
          <div class="filters" aria-label="资讯来源">
            <button v-for="name in ['全部', '中国新闻网', '新浪财经']" :key="name" type="button" :aria-pressed="source === name" :class="{ selected: source === name }" @click="source = name">{{ name }}</button>
          </div>
          <div v-if="feed" class="source-status" aria-live="polite">
            <span v-for="item in feed.sources.filter(item => item.name !== '中国投资者网')" :key="item.name" :class="{ degraded: item.status !== 'ok' }" :title="item.updatedAt ? `上次获取：${dateLabel(item.updatedAt)}` : ''"><i></i>{{ item.name }}：{{ sourceLabel[item.status] }}</span>
            <span>检查于 {{ dateLabel(feed.checkedAt) }} · 资讯缓存 10 分钟</span>
          </div>
          <p v-if="error" class="error-message" role="alert">{{ error }}</p>
          <div v-if="loading && !feed" class="empty-state" role="status"><RefreshCw class="spinning" :size="28" /><p>正在整理财经资讯…</p></div>
          <div v-else-if="news.length === 0" class="empty-state"><Newspaper :size="32" /><h3>{{ keyword || source !== '全部' ? '没有找到匹配的资讯' : '暂时没有可用资讯' }}</h3><p>{{ keyword || source !== '全部' ? '试试其他关键词或切换来源。' : '可以稍后刷新，或先到基础知识学习。' }}</p></div>
          <div v-else class="news-list">
            <router-link v-for="(item, index) in news" :key="item.id" :to="`/finance-learning/read/${item.id}`" class="news-card">
              <span class="news-number">{{ String(index + 1).padStart(2, '0') }}</span>
              <div class="news-content"><div class="article-meta"><span class="source-tag">{{ item.source }}</span><time>{{ dateLabel(item.publishedAt) }}</time></div><h3>{{ item.title }}</h3><p v-if="item.summary">{{ item.summary }}</p><span class="read-link">阅读全文 <BookOpen :size="14" /></span></div>
              <ArrowUpRight class="card-arrow" :size="22" />
            </router-link>
          </div>
          <p class="content-note">资讯来自公开信息源，版权归原作者及来源网站所有。点击文章进入站内阅读页。</p>
        </template>

        <template v-else>
          <div class="section-heading"><div><h2>把基础打牢 <span>{{ financeLessons.length }} 节入门课</span></h2><p>从收支管理到风险认识，按自己的节奏学习。</p></div></div>
          <div class="filters" aria-label="知识分类"><button v-for="name in categories" :key="name" type="button" :aria-pressed="category === name" :class="{ selected: category === name }" @click="category = name">{{ name }}</button></div>
          <div v-if="!lessons.length" class="empty-state"><Search :size="32" /><h3>没有找到匹配的知识</h3><p>试试其他关键词或分类。</p></div>
          <div v-else class="lesson-grid">
            <router-link v-for="item in lessons" :key="item.id" :to="`/finance-learning/article/${item.id}`" class="lesson-card">
              <div class="lesson-card-top"><span class="lesson-icon"><BookOpen :size="23" /></span><span class="category-tag">{{ item.category }}</span></div>
              <h3>{{ item.title }}</h3><p>{{ item.summary }}</p><div class="lesson-card-bottom"><span><Clock3 :size="14" />{{ item.minutes }} 分钟 · 站内知识</span><ArrowUpRight :size="18" /></div>
            </router-link>
          </div>
          <p class="content-note">基础知识为 钱途 站内通识内容，可直接阅读。内容用于学习，不构成具体投资建议。</p>
          <div class="section-heading external-heading"><div><h2>投教知识精选 <span>中国投资者网</span></h2><p>聚合公开基础知识栏目，点击在系统内阅读全文。</p></div><button class="refresh-button" type="button" :disabled="loading" @click="loadNews"><RefreshCw :size="15" />刷新</button></div>
          <p v-if="knowledgeStatus" class="content-note">来源状态：{{ sourceLabel[knowledgeStatus.status] }}<template v-if="knowledgeStatus.updatedAt"> · 上次获取 {{ dateLabel(knowledgeStatus.updatedAt) }}</template></p>
          <p v-if="error" class="error-message" role="alert">{{ error }}</p>
          <div v-if="loading && !feed" class="empty-state" role="status">正在获取投教知识…</div>
          <div v-else-if="!externalLessons.length" class="empty-state"><BookOpen :size="28" /><p>{{ keyword ? '没有匹配的外部知识文章。' : '外部知识暂不可用，可先阅读上方站内入门课。' }}</p></div>
          <div v-else class="news-list"><router-link v-for="item in externalLessons" :key="item.id" :to="{ path: `/finance-learning/read/${item.id}`, query: { from: 'lessons' } }" class="news-card"><BookOpen :size="20" class="card-arrow" /><div class="news-content"><div class="article-meta"><span class="source-tag">{{ item.source }}</span><time>{{ dateLabel(item.publishedAt) }}</time></div><h3>{{ item.title }}</h3><span class="read-link">阅读全文 <BookOpen :size="14" /></span></div></router-link></div>
          <p class="content-note">外部投教文章版权归原作者及来源网站所有。正文和图片支持站内阅读，视频或交互内容会单独提示。</p>
        </template>
      </div>
    </template>
    <FinanceArticleChat v-if="aiContext" :article="aiContext" :selection="aiSelection" />
  </div>
</template>

<style scoped>
.finance-learning { max-width: 1120px; margin: 16px auto 0; color: var(--color-text-primary); }
.finance-learning.with-ai-reader { max-width:1340px;display:grid;grid-template-columns:minmax(0,1fr) 360px;gap:0 24px;align-items:start; }
.with-ai-reader > .back-button { grid-column:1;justify-self:start; }
.with-ai-reader > .lesson-reader { grid-column:1;max-width:none;width:100%;box-sizing:border-box;padding:36px; }
.with-ai-reader > .finance-ai-sidebar { grid-column:2;grid-row:1 / span 3; }
button, input { font: inherit; }
button { cursor: pointer; }
button:disabled { opacity: .6; cursor: wait; }
button:focus-visible, a:focus-visible, input:focus-visible { outline: 2px solid var(--theme-primary); outline-offset: 4px; }
.learning-hero { display: flex; justify-content: space-between; align-items: center; gap: 24px; padding: 36px 40px; border: 1px solid var(--color-border); border-radius: 24px; background: linear-gradient(115deg, var(--theme-primary-soft), var(--color-bg-card)); }
.eyebrow { display: flex; align-items: center; gap: 8px; color: var(--theme-primary); font-size: 13px; font-weight: 600; letter-spacing: .6px; }
h1 { font-size: 34px; line-height: 1.4; margin: 14px 0 12px; letter-spacing: -.8px; }
.learning-hero h1 span { display: inline-block; margin-left: 20px; font-size: 21px; font-weight: 400; color: var(--color-text-secondary); letter-spacing: 0; }
.learning-hero p { color: var(--color-text-secondary); line-height: 1.8; margin: 0; font-size: 14px; }
.hero-symbol { display: flex; flex-direction: column; align-items: center; gap: 12px; color: var(--theme-primary); padding: 4px 16px; }
.hero-symbol span { font-size: 10px; letter-spacing: 3px; white-space: nowrap; }
.learning-toolbar { margin: 28px 0; display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.tabs { display: flex; padding: 5px; background: var(--color-bg-card); border: 1px solid var(--color-border); border-radius: 14px; }
.tabs button { display: flex; align-items: center; gap: 8px; padding: 11px 20px; color: var(--color-text-secondary); border: 0; background: transparent; border-radius: 10px; white-space: nowrap; }
.tabs button.active { background: var(--theme-primary-soft); color: var(--theme-primary); font-weight: 600; }
.search-box { display: flex; align-items: center; gap: 10px; border: 1px solid var(--color-border); border-radius: 12px; padding: 11px 14px; background: var(--color-bg-card); color: var(--color-text-tertiary); }
.search-box input { width: 220px; min-width: 0; border: 0; outline: 0; background: transparent; color: var(--color-text-primary); }
.section-heading { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin-bottom: 18px; }
.section-heading h2 { font-size: 21px; margin: 0 0 7px; }
.section-heading h2 span { font-size: 12px; font-weight: 400; color: var(--color-text-tertiary); margin-left: 12px; }
.section-heading p { margin: 0; color: var(--color-text-secondary); font-size: 13px; line-height: 1.6; }
.refresh-button, .back-button { display: inline-flex; align-items: center; justify-content: center; gap: 7px; background: var(--color-bg-card); border: 1px solid var(--color-border); border-radius: 10px; padding: 10px 14px; color: var(--color-text-secondary); white-space: nowrap; }
.filters { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 18px; }
.filters button { border: 1px solid var(--color-border); border-radius: 20px; background: var(--color-bg-card); color: var(--color-text-secondary); padding: 7px 16px; font-size: 13px; }
.filters button.selected { color: var(--theme-primary); border-color: var(--theme-primary); background: var(--theme-primary-soft); }
.source-status { display: flex; flex-wrap: wrap; gap: 8px 16px; color: var(--color-text-tertiary); font-size: 11px; margin-bottom: 14px; line-height: 1.8; }
.source-status span { display: inline-flex; align-items: center; gap: 5px; }
.source-status i { width: 5px; height: 5px; border-radius: 50%; background: var(--color-income); }
.source-status .degraded { color: var(--color-note); }
.source-status .degraded i { background: var(--color-note); }
.news-list { border: 1px solid var(--color-border); border-radius: 18px; overflow: hidden; background: var(--color-bg-card); }
.news-card { display: flex; gap: 20px; padding: 24px 28px; color: inherit; text-decoration: none; border-bottom: 1px solid var(--color-border-light); transition: background .2s; }
.news-card:last-child { border-bottom: 0; }
.news-card:hover { background: var(--color-bg-container); }
.news-number { font-size: 22px; color: var(--theme-primary); opacity: .6; font-variant-numeric: tabular-nums; padding-top: 2px; }
.news-content { min-width: 0; flex: 1; }
.article-meta { display: flex; align-items: center; gap: 12px; color: var(--color-text-tertiary); font-size: 12px; }
.source-tag { color: var(--theme-primary); }
.news-card h3 { margin: 10px 0; font-size: 17px; line-height: 1.65; }
.news-card p { margin: 0; color: var(--color-text-secondary); font-size: 13px; line-height: 1.8; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.read-link { display: flex; align-items: center; gap: 4px; color: var(--theme-primary); font-size: 12px; margin-top: 12px; }
.card-arrow { color: var(--color-text-tertiary); flex-shrink: 0; margin-top: 30px; }
.lesson-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 18px; }
.lesson-card { display: flex; flex-direction: column; padding: 24px; border: 1px solid var(--color-border); background: var(--color-bg-card); border-radius: 18px; color: inherit; text-decoration: none; transition: transform .2s, border-color .2s; }
.lesson-card:hover { transform: translateY(-3px); border-color: var(--theme-primary); }
.lesson-card-top, .lesson-card-bottom { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.lesson-icon { display: inline-flex; padding: 12px; border-radius: 14px; background: var(--theme-primary-soft); color: var(--theme-primary); }
.category-tag { font-size: 12px; color: var(--color-text-secondary); }
.lesson-card h3 { font-size: 18px; line-height: 1.6; margin: 20px 0 10px; }
.lesson-card p { color: var(--color-text-secondary); font-size: 13px; line-height: 1.9; margin: 0 0 24px; flex: 1; }
.lesson-card-bottom { color: var(--theme-primary); padding-top: 16px; border-top: 1px solid var(--color-border-light); }
.lesson-card-bottom span { display: flex; align-items: center; gap: 5px; font-size: 11px; color: var(--color-text-tertiary); }
.content-note, .reader-note { font-size: 12px; color: var(--color-text-tertiary); line-height: 1.9; margin: 20px 0; }
.external-heading { margin-top: 40px; }
.empty-state { text-align: center; padding: 56px 20px; color: var(--color-text-tertiary); border: 1px dashed var(--color-border); border-radius: 18px; }
.empty-state h3, .empty-state h2 { color: var(--color-text-secondary); font-size: 17px; }
.empty-state p { font-size: 13px; line-height: 1.8; }
.empty-state button { color: var(--theme-primary); background: transparent; border: 0; }
.error-message { padding: 14px; border-radius: 10px; background: var(--color-expense-bg); color: var(--color-expense); font-size: 13px; }
.lesson-reader { max-width: 780px; margin: 24px auto; padding: 44px 48px; border: 1px solid var(--color-border); border-radius: 22px; background: var(--color-bg-card); }
.lesson-reader h1 { font-size: 30px; }
.reader-intro { padding: 20px; border-radius: 12px; background: var(--theme-primary-soft); color: var(--color-text-secondary); font-size: 15px; line-height: 1.9; margin: 28px 0; }
.lesson-reader section { margin: 30px 0; }
.lesson-reader h2 { display: flex; align-items: center; gap: 12px; font-size: 20px; line-height: 1.6; }
.lesson-reader h2 span { color: var(--theme-primary); font-size: 14px; }
.lesson-reader section p { line-height: 2.1; color: var(--color-text-secondary); font-size: 15px; }
.reader-note { border-top: 1px solid var(--color-border); padding-top: 20px; }
.article-body { margin-top: 32px; overflow-wrap: anywhere; }
.article-body p { font-size: 16px; line-height: 2.1; color: var(--color-text-secondary); margin: 18px 0; white-space: pre-wrap; }
.external-reader h1 { overflow-wrap: anywhere; }
.reader-note a { color: var(--theme-primary); }
.spinning { animation: spin 1s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
@media (max-width: 900px) { .lesson-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } .learning-hero h1 span { display: block; margin: 8px 0 0; } }
@media(max-width:1000px){.finance-learning.with-ai-reader{display:block}.with-ai-reader > .lesson-reader{max-width:800px}.with-ai-reader > .finance-ai-sidebar{width:100%}}
@media (max-width: 600px) {
  .finance-learning { margin: 0 auto; padding: 20px 16px calc(120px + env(safe-area-inset-bottom)); }
  .learning-hero { padding: 26px 22px; border-radius: 20px; }
  h1 { font-size: 28px; }
  .learning-hero h1 span { font-size: 19px; }
  .hero-symbol { display: none; }
  .eyebrow { font-size: 11px; }
  .learning-toolbar { flex-direction: column; align-items: stretch; margin: 20px 0 26px; }
  .tabs button { flex: 1; justify-content: center; padding: 10px 6px; font-size: 12px; gap: 4px; }
  .search-box input { width: 100%; }
  .section-heading h2 { font-size: 19px; }
  .section-heading p { font-size: 12px; }
  .news-card { padding: 20px 16px; gap: 12px; }
  .news-number { font-size: 17px; }
  .news-card h3 { font-size: 16px; }
  .card-arrow { display: none; }
  .lesson-grid { grid-template-columns: 1fr; gap: 14px; }
  .lesson-reader { padding: 28px 22px; margin-top: 18px; }
  .with-ai-reader > .lesson-reader { padding:28px 22px; }
  .lesson-reader h1 { font-size: 26px; }
}
@media (prefers-reduced-motion: reduce) { *, *::before, *::after { animation: none !important; transition: none !important; } }
</style>
