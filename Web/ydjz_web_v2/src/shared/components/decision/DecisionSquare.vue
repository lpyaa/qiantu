<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { ElMessage, ElMessageBox, ElImage } from 'element-plus'
import 'element-plus/es/components/image/style/css'
import 'element-plus/es/components/image-viewer/style/css'
import { Plus, Search, RefreshCw, MessageCircle, Check, X, Eye, FileText, ClipboardCheck, NotebookPen, Send, ArrowUpRight, Pencil, Leaf } from 'lucide-vue-next'
import { decisionApi, decisionTags, type DecisionPost } from '@shared/api/decision'
import { imageApi } from '@shared/api/image'
import { isHandledError } from '@shared/api/request'
import DecisionComposer from './DecisionComposer.vue'
import ProfileAvatar from '../ProfileAvatar.vue'
import { profile, loadProfile, watchedKey } from '../../stores/profile'
const posts = ref<DecisionPost[]>([])
function author(item: { mine: boolean; author: string }) {
  return item.mine && profile.value ? profile.value.nickname : item.author
}
const ready = ref(false), loading = ref(false), error = ref(''), busy = ref('')
const scope = ref('广场'), type = ref('全部'), tag = ref('全部'), search = ref(''), status = ref('全部状态')
const expanded = ref<Record<string, boolean>>({}), comments = ref<Record<string, string>>({}), notes = ref<Record<string, string>>({})
const composer = ref<InstanceType<typeof DecisionComposer>>()
const now = ref(Date.now()), watched = ref<string[]>([])
let watchKey = '', timer: ReturnType<typeof setInterval> | undefined
let refreshing = false
const mine = computed(() => posts.value.filter(p => p.mine && !p.draft))
const drafts = computed(() => posts.value.filter(p => p.draft && p.mine))
const handled = computed(() => posts.value.filter(p => !!p.myChoice))
function closed(p: DecisionPost) { return p.closed || now.value >= p.deadline }
function result(p: DecisionPost) {
  if (p.draft) return '草稿'
  if (!closed(p)) return p.type === 'POLL' ? '投票中' : '待审批'
  if (!p.responses.length) return '无人参与'
  const counts: Record<string, number> = {}
  p.responses.forEach(r => counts[r.choice] = (counts[r.choice] || 0) + 1)
  const max = Math.max(...Object.values(counts))
  const winners = Object.keys(counts).filter(k => counts[k] === max)
  if (winners.length !== 1) return '平票'
  const winner = winners[0]!
  return p.type === 'APPROVAL' ? winner === 'YES' ? '已通过' : '已驳回' : '票选：' + (p.options[Number(winner)]?.label || '')
}
const filtered = computed(() => posts.value.filter(p => {
  const matchScope = scope.value === '草稿箱' ? p.draft && p.mine : !p.draft && (scope.value === '广场' || (scope.value === '我提交的' && p.mine) || (scope.value === '我处理的' && !!p.myChoice) || (scope.value === '我围观的' && watched.value.includes(p.id)))
  return matchScope && (type.value === '全部' || p.type === type.value) && (tag.value === '全部' || p.tags.includes(tag.value)) && (!search.value.trim() || [p.title,p.item,p.reason,author(p)].join(' ').toLowerCase().includes(search.value.trim().toLowerCase())) && (status.value === '全部状态' || (status.value === '进行中' ? !closed(p) : closed(p)))
}))
function upsert(post: DecisionPost) {
  // 发布/表态发生在定时刷新之间时，立即更新时间，避免新决策被向上取整成 25 小时。
  now.value = Date.now()
  const i = posts.value.findIndex(p => p.id === post.id)
  if (i < 0) posts.value.unshift(post)
  else posts.value.splice(i,1,post)
}
function saved(post: DecisionPost) { upsert(post); scope.value = post.draft ? '草稿箱' : '我提交的'; type.value = '全部'; tag.value = '全部'; search.value = ''; status.value = '全部状态' }
async function refresh(initial = false) {
  if (refreshing) return
  refreshing = true
  if (initial) loading.value = true
  try {
    if (!ready.value) {
      await loadProfile()
      watchKey = watchedKey()
      try { const stored: unknown = JSON.parse(localStorage.getItem(watchKey) || '[]'); watched.value = Array.isArray(stored) ? stored.filter((s): s is string => typeof s === 'string') : [] } catch { watched.value = [] }
      ready.value = true
    }
    posts.value = await decisionApi.list(); now.value = Date.now(); error.value = ''
  } catch (e) { error.value = '广场暂时无法加载，请确认后端已更新并运行后重试。'; if (initial && !isHandledError(e)) ElMessage.error(error.value) }
  finally { refreshing = false; loading.value = false }
}
onMounted(() => { refresh(true); timer = setInterval(() => { now.value = Date.now(); if (document.visibilityState === 'visible') refresh() }, 30000) })
onUnmounted(() => { if (timer) clearInterval(timer) })
function money(value: number | null, currency: string) { return value === null ? '' : new Intl.NumberFormat('zh-CN', { style: 'currency', currency }).format(value) }
function date(value: number) { return new Date(value).toLocaleString('zh-CN', { month: '2-digit', day:'2-digit', hour:'2-digit', minute:'2-digit', hour12:false }) }
function remaining(p: DecisionPost) {
  if (closed(p)) return '已结束'
  const mins = Math.ceil((p.deadline - now.value) / 60000)
  return mins > 60 ? '剩余 ' + Math.ceil(mins / 60) + ' 小时' : '剩余 ' + mins + ' 分钟'
}
function count(p: DecisionPost, choice: string) { return p.responses.filter(r => r.choice === choice).length }
function percent(p: DecisionPost, choice: string) { return p.responses.length ? Math.round(count(p,choice) / p.responses.length * 100) : 0 }
function watchPost(p: DecisionPost) {
  watched.value = watched.value.includes(p.id) ? watched.value.filter(id => id !== p.id) : [...watched.value,p.id]
  try { localStorage.setItem(watchKey,JSON.stringify(watched.value)) } catch { ElMessage.warning('浏览器空间不足，围观记录仅保留到关闭页面') }
}
function canRespond(p: DecisionPost) { return ready.value && !p.mine && !p.myChoice && !closed(p) && !p.draft && busy.value !== p.id }
async function respond(p: DecisionPost, choice: string) {
  if (!canRespond(p)) return
  busy.value = p.id
  try { upsert(await decisionApi.respond(p.id, choice, notes.value[p.id] || '')); ElMessage.success(p.type === 'POLL' ? '投票已记录' : '审批意见已提交') }
  catch (e) { if (!isHandledError(e)) ElMessage.error('提交失败，请重试'); await refresh() }
  finally { busy.value = '' }
}
async function comment(p: DecisionPost) {
  const text = comments.value[p.id]?.trim()
  if (!text) return
  busy.value = p.id
  try { upsert(await decisionApi.comment(p.id,text)); comments.value[p.id] = '' }
  catch (e) { if (!isHandledError(e)) ElMessage.error('评论提交失败') }
  finally { busy.value = '' }
}
async function deleteDraft(p: DecisionPost) {
  try { await ElMessageBox.confirm('删除后无法恢复该草稿。', '删除草稿', { confirmButtonText:'删除', cancelButtonText:'取消' }) } catch { return }
  busy.value = p.id
  try { await decisionApi.delete(p.id); posts.value = posts.value.filter(v => v.id !== p.id); ElMessage.success('草稿已删除') }
  catch (e) { if (!isHandledError(e)) ElMessage.error('删除失败') }
  finally { busy.value = '' }
}
</script>

<template>
  <div class="decision-square">
    <header class="square-header"><div><div class="overline"><Leaf :size="15" /> 给每一次心动，多一点思考</div><h1>消费决策广场<span>一起，把钱花得更值得</span></h1><p>想买就说出理由，拿不定主意就听听大家的选择。</p></div><button class="primary" :disabled="!ready" @click="composer?.open()"><Plus :size="18" /> 发起决策</button></header>
    <div v-if="error" class="error-banner" role="alert">{{ error }}<button @click="refresh(true)">重新加载</button></div>
    <div class="square-grid">
      <aside class="personal-panel">
        <section class="panel profile"><ProfileAvatar class="profile-avatar" /><strong>{{ profile?.nickname }}</strong><span class="profile-caption">每一次认真思考，都是理性消费</span><div class="profile-stats"><div><b>{{ mine.length }}</b><span>我提交的</span></div><div><b>{{ handled.length }}</b><span>帮人处理</span></div><div><b>{{ mine.reduce((s,p) => s+p.responses.length+p.comments.length,0) }}</b><span>收到回应</span></div></div></section>
        <nav class="panel record-nav" aria-label="决策记录"><button v-for="(entry,i) in ['广场','我提交的','我处理的','我围观的','草稿箱']" :key="entry" :class="{ active: scope === entry }" @click="scope = entry"><component :is="[Leaf,FileText,ClipboardCheck,Eye,NotebookPen][i]" :size="18" />{{ entry }}<span v-if="entry === '草稿箱'">{{ drafts.length }}</span><ArrowUpRight v-else :size="14" class="nav-arrow" /></button></nav>
        <section class="panel my-summary"><h3>我的审批</h3><div><span>已通过</span><b>{{ mine.filter(p => result(p) === '已通过').length }}</b></div><div><span>已驳回</span><b class="red-text">{{ mine.filter(p => result(p) === '已驳回').length }}</b></div><p>审批结果供你参考，最终消费决定由你做出。</p></section>
      </aside>
      <main class="feed-panel">
        <div class="feed-top"><h2>{{ scope }}</h2><button class="icon-button" :disabled="loading" aria-label="刷新广场" @click="refresh(true)"><RefreshCw :size="17" :class="{ spinning: loading }" /></button><label class="search"><Search :size="16" /><input v-model="search" aria-label="搜索决策" placeholder="搜索物品、理由、用户" /></label></div>
        <div class="feed-filters"><div class="type-tabs"><button v-for="entry in [{ label:'全部',value:'全部' },{ label:'购买审批',value:'APPROVAL' },{ label:'选项投票',value:'POLL' }]" :key="entry.value" :class="{ active:type === entry.value }" @click="type = entry.value">{{ entry.label }}</button></div><select v-model="status" aria-label="决策状态"><option>全部状态</option><option>进行中</option><option>已结束</option></select></div>
        <div class="category-strip"><button v-for="t in ['全部',...decisionTags]" :key="t" :class="{ active:tag === t }" @click="tag = t">{{ t }}</button></div>
        <div v-if="loading && !posts.length" class="empty-state">正在加载决策…</div>
        <div v-else-if="!filtered.length" class="empty-state"><NotebookPen :size="32" /><h3>{{ scope === '草稿箱' ? '还没有草稿' : '这里还没有决策' }}</h3><p>发布一项决策，或调整筛选条件看看。</p><button class="primary" :disabled="!ready" @click="composer?.open()"><Plus :size="16" /> 发起第一项决策</button></div>
        <article v-for="post in filtered" :key="post.id" class="post-card">
          <div class="post-top"><ProfileAvatar v-if="post.mine" class="avatar" /><span v-else class="avatar">{{ post.author.slice(0,1) }}</span><div><strong>{{ author(post) }}<small v-if="post.mine">我</small></strong><time>{{ date(post.createdAt) }} · {{ post.type === 'POLL' ? '选项投票' : post.rule === 'SINGLE' ? '单人审批' : '多人审批' }}</time></div><span class="status-pill" :class="{ ended: closed(post), rejected:result(post) === '已驳回' }">{{ result(post) }}</span></div>
          <h3>{{ post.title || '未命名草稿' }}</h3><div class="post-tags"><span v-for="t in post.tags" :key="t"># {{ t }}</span><span v-if="post.type === 'APPROVAL' && post.price !== null" class="amount">{{ money(post.price,post.currency) }}</span></div><p class="reason">{{ post.reason || '还没有填写理由' }}</p>
          <div v-if="post.alternative" class="alternative"><strong>替代方案</strong><span>{{ post.alternative }}</span></div>
          <div v-if="post.images.length" class="post-images"><ElImage v-for="(img,i) in post.images" :key="img" :src="imageApi.getUrl(img)" :preview-src-list="post.images.map(imageApi.getUrl)" :initial-index="i" fit="cover" preview-teleported :alt="post.title + ' 图片'" /></div>
          <template v-if="!post.draft">
            <div v-if="post.type === 'POLL'" class="poll-options"><button v-for="(option,i) in post.options" :key="i" :disabled="!canRespond(post)" :class="{ chosen:post.myChoice === String(i) }" @click="respond(post,String(i))"><span class="vote-fill" :style="{ width:percent(post,String(i))+'%' }"></span><span class="option-letter">{{ String.fromCharCode(65+i) }}</span><span class="option-name">{{ option.label }}<small v-if="option.price !== null">{{ money(option.price,post.currency) }}</small></span><span v-if="post.myChoice === String(i)" class="your-vote"><Check :size="14" /> 已选</span><b>{{ percent(post,String(i)) }}%<small>{{ count(post,String(i)) }} 票</small></b></button></div>
            <div v-else class="approval-box"><div class="approval-totals"><span><Check :size="16" /> {{ count(post,'YES') }} 通过</span><span><X :size="16" /> {{ count(post,'NO') }} 驳回</span></div><template v-if="canRespond(post)"><textarea v-model="notes[post.id]" maxlength="300" rows="2" placeholder="写下你的审批理由（选填，最多 300 字）" :aria-label="'对' + post.title + '的审批意见'"></textarea><div class="approval-actions"><button class="reject" @click="respond(post,'NO')"><X :size="16" /> 驳回，建议再想想</button><button class="approve" @click="respond(post,'YES')"><Check :size="16" /> 通过，值得购买</button></div></template></div>
            <div class="decision-state"><span>{{ post.responses.length }} 人参与 · {{ remaining(post) }}<template v-if="post.rule === 'QUOTA'"> · 满 {{ post.quota }} 人结束</template></span><span v-if="post.myChoice">已提交{{ post.type === 'POLL' ? '投票' : post.myChoice === 'YES' ? '通过意见' : '驳回意见' }}</span><span v-else-if="post.mine">等待大家的建议</span></div>
            <footer class="post-footer"><button @click="expanded[post.id] = !expanded[post.id]"><MessageCircle :size="16" /> {{ post.comments.length }} 评论 · {{ post.responses.length }} 意见</button><button :class="{ watching:watched.includes(post.id) }" @click="watchPost(post)"><Eye :size="16" /> {{ watched.includes(post.id) ? '已围观' : '围观' }}</button></footer>
            <section v-if="expanded[post.id]" class="discussion"><h4>大家的意见</h4><p v-if="!post.comments.length && !post.responses.length" class="muted">还没有回应，留下第一条建议吧。</p><div v-for="(r,i) in post.responses" :key="'r'+i" class="comment"><ProfileAvatar v-if="r.mine" class="mini-avatar" /><span v-else class="mini-avatar">{{ r.author.slice(0,1) }}</span><div><strong>{{ author(r) }}</strong><span class="response-choice">{{ post.type === 'POLL' ? '选择 ' + post.options[Number(r.choice)]?.label : r.choice === 'YES' ? '通过' : '驳回' }}</span><p v-if="r.note">{{ r.note }}</p><time>{{ date(r.time) }}</time></div></div><div v-for="(c,i) in post.comments" :key="'c'+i" class="comment"><ProfileAvatar v-if="c.mine" class="mini-avatar" /><span v-else class="mini-avatar">{{ c.author.slice(0,1) }}</span><div><strong>{{ author(c) }}</strong><p>{{ c.text }}</p><time>{{ date(c.time) }}</time></div></div><form class="comment-form" @submit.prevent="comment(post)"><input v-model="comments[post.id]" maxlength="500" placeholder="说说你的建议（最多 500 字）" aria-label="评论内容" /><button class="primary" :disabled="busy === post.id || !comments[post.id]?.trim()"><Send :size="16" /> 发送</button></form></section>
          </template>
          <footer v-else class="draft-actions"><button class="secondary" :disabled="busy === post.id" @click="deleteDraft(post)">删除草稿</button><button class="primary" @click="composer?.open(post)"><Pencil :size="15" /> 继续编辑</button></footer>
        </article>
        <p class="feed-caption">展示最近 200 项可见决策 · 每 30 秒更新 · 围观记录保存在当前浏览器</p>
      </main>
      <aside class="guide-panel"><section class="guide-hero"><span>理性消费 · 从这里开始</span><h2>买之前，<br />听听另一种声音。</h2><p>让大家的经验，帮你看清真正的需要。</p><button :disabled="!ready" @click="composer?.open()">发起一次思考 <ArrowUpRight :size="17" /></button><Leaf :size="80" class="hero-leaf" /></section><section class="panel guide"><h3>一份好决策，写清三件事</h3><div><b>01</b><p><strong>我为什么想买？</strong><span>说明用途、频率和当前的真实需要。</span></p></div><div><b>02</b><p><strong>有没有其他选择？</strong><span>比较预算、替代品和不购买的影响。</span></p></div><div><b>03</b><p><strong>我在纠结什么？</strong><span>具体的问题，才能收到具体的建议。</span></p></div></section><p class="identity-note">头像和昵称与个人资料同步，可在设置中修改。</p></aside>
    </div>
    <DecisionComposer ref="composer" @saved="saved" />
  </div>
</template>

<style scoped>

.decision-square{color:var(--color-text-primary);padding:26px 0 40px}.square-header{display:flex;justify-content:space-between;align-items:center;margin-bottom:27px}.overline{font-size:12px;letter-spacing:1px;color:var(--theme-primary-text);display:flex;align-items:center;gap:6px;margin-bottom:9px}.square-header h1{font-size:30px;margin:0;font-weight:750;letter-spacing:-1px}.square-header h1 span{font-size:12px;font-weight:400;letter-spacing:0;color:var(--color-text-tertiary);margin-left:16px}.square-header p{font-size:13px;color:var(--color-text-tertiary);margin:10px 0 0}button,input,select,textarea{font:inherit}button{cursor:pointer;color:inherit}button:disabled{opacity:.55;cursor:default}button:focus-visible,input:focus-visible,textarea:focus-visible,select:focus-visible{outline:2px solid var(--theme-primary);outline-offset:2px}.primary,.secondary{border:0;border-radius:10px;display:inline-flex;align-items:center;justify-content:center;gap:7px;padding:11px 16px;font-weight:600;font-size:13px;white-space:nowrap}.primary{background:var(--theme-primary);color:white}.primary:hover:not(:disabled){background:color-mix(in srgb, var(--theme-primary) 88%, black)}.secondary{background:var(--color-bg-page);border:1px solid var(--color-border-light)}.square-grid{display:grid;grid-template-columns:230px minmax(0,1fr) 250px;gap:22px;align-items:start}.panel{background:var(--color-bg-card);border:1px solid var(--color-border-light);border-radius:18px}.personal-panel{display:flex;flex-direction:column;gap:15px}.profile{text-align:center;padding:24px 14px 18px;display:flex;align-items:center;flex-direction:column}.profile-avatar{display:grid;place-items:center;background:var(--theme-primary);color:#fff;border-radius:50%;width:60px;height:60px;font-size:26px;font-weight:700;margin-bottom:14px}.profile>strong{font-size:14px;display:flex;gap:5px;align-items:center;overflow-wrap:anywhere}.icon-button{border:0;background:none;display:inline-flex;align-items:center;justify-content:center;padding:3px;color:var(--color-text-tertiary)}.profile-caption{font-size:10px;color:var(--color-text-tertiary);margin-top:8px}.profile-stats{display:grid;grid-template-columns:repeat(3,1fr);gap:12px;width:100%;padding-top:20px;margin-top:18px;border-top:1px solid var(--color-border-light)}.profile-stats div{display:flex;flex-direction:column;gap:6px}.profile-stats b{font-size:21px;color:var(--theme-primary-text)}.profile-stats span{font-size:10px;color:var(--color-text-tertiary)}.record-nav{padding:9px}.record-nav button{display:flex;align-items:center;gap:11px;width:100%;border:0;background:transparent;padding:13px;border-radius:10px;font-size:13px;color:var(--color-text-secondary)}.record-nav .active{background:var(--theme-primary-soft);color:var(--theme-primary-text);font-weight:700}.record-nav button>span,.nav-arrow{margin-left:auto}.my-summary{padding:17px}.my-summary h3{font-size:13px;margin:0 0 16px}.my-summary>div{display:flex;justify-content:space-between;font-size:12px;color:var(--color-text-tertiary);margin-top:10px}.my-summary b{color:var(--theme-primary-text)}.my-summary .red-text{color:var(--color-expense)}.my-summary p{font-size:11px;color:var(--color-text-tertiary);line-height:1.7;margin:15px 0 0}.feed-top{display:flex;gap:10px;align-items:center}.feed-top h2{font-size:20px;margin:0}.search{margin-left:auto;display:flex;align-items:center;gap:7px;padding:9px 11px;background:var(--color-bg-card);border:1px solid var(--color-border-light);border-radius:10px;color:var(--color-text-tertiary);max-width:210px}.search input{width:100%;min-width:0;background:none;border:0;outline:0;color:var(--color-text-primary);font-size:12px}.feed-filters{display:flex;align-items:center;justify-content:space-between;margin-top:20px;border-bottom:1px solid var(--color-border-light);padding-bottom:12px}.type-tabs{display:flex;gap:6px}.type-tabs button{font-size:12px;padding:8px 13px;border:0;background:transparent;border-radius:8px;color:var(--color-text-tertiary)}.type-tabs .active{color:var(--theme-primary-text);background:var(--theme-primary-soft);font-weight:700}.feed-filters select{border:0;background:transparent;color:var(--color-text-tertiary);font-size:11px;max-width:90px}.category-strip{display:flex;gap:8px;overflow-x:auto;max-width:100%;padding:14px 0;margin-bottom:1px;scrollbar-width:thin}.category-strip button{border:1px solid transparent;background:transparent;flex-shrink:0;border-radius:20px;padding:5px 9px;color:var(--color-text-tertiary);font-size:11px}.category-strip .active{color:var(--theme-primary-text);border-color:var(--theme-primary);background:var(--theme-primary-soft)}.post-card{padding:22px;background:var(--color-bg-card);border:1px solid var(--color-border-light);border-radius:18px;margin-bottom:16px}.post-top{display:flex;gap:10px;align-items:center}.avatar{width:35px;height:35px;display:grid;place-items:center;border-radius:50%;background:var(--theme-primary-soft);color:var(--theme-primary-text);font-size:14px;font-weight:700;flex-shrink:0}.post-top>div{min-width:0;display:flex;flex-direction:column;gap:5px}.post-top strong{font-size:12px;overflow-wrap:anywhere}.post-top strong small{background:var(--theme-primary-soft);color:var(--theme-primary-text);margin-left:7px;padding:2px 5px;border-radius:4px;font-weight:400}.post-top time,.comment time{font-size:10px;color:var(--color-text-tertiary)}.status-pill{margin-left:auto;font-size:11px;color:var(--theme-primary-text);background:var(--theme-primary-soft);padding:5px 8px;border-radius:6px;max-width:45%;overflow-wrap:anywhere}.status-pill.ended{background:var(--color-bg-page);color:var(--color-text-tertiary)}.status-pill.rejected{background:var(--color-expense-bg);color:var(--color-expense)}.post-card>h3{font-size:18px;line-height:1.5;margin:18px 0 9px;overflow-wrap:anywhere}.post-tags{display:flex;flex-wrap:wrap;gap:10px;align-items:center;font-size:11px;color:var(--theme-primary-text)}.post-tags .amount{margin-left:auto;font-size:19px;font-weight:700;color:var(--theme-primary-text)}.reason{font-size:13px;line-height:1.9;color:var(--color-text-secondary);white-space:pre-wrap;overflow-wrap:anywhere;margin:14px 0}.alternative{display:flex;gap:10px;font-size:11px;line-height:1.7;background:var(--color-bg-page);padding:10px 12px;border-radius:9px;margin-bottom:12px}.alternative strong{white-space:nowrap;font-weight:500;color:var(--theme-primary-text)}.alternative span{white-space:pre-wrap;overflow-wrap:anywhere;color:var(--color-text-tertiary)}.post-images{display:flex;gap:8px;flex-wrap:wrap;margin:12px 0}.post-images :deep(.el-image){width:94px;height:94px;border-radius:10px}.poll-options{display:flex;flex-direction:column;gap:8px;margin:18px 0 12px}.poll-options button{position:relative;isolation:isolate;display:flex;gap:9px;align-items:center;text-align:left;border:1px solid var(--color-border-light);border-radius:11px;overflow:hidden;padding:12px;background:transparent;opacity:1;font-size:12px}.poll-options button:disabled{cursor:default}.poll-options .chosen{border-color:var(--theme-primary)}.vote-fill{position:absolute;inset:0;right:auto;background:var(--theme-primary-soft);z-index:-1;transition:width .3s}.option-letter{background:var(--color-transfer-bg);border-radius:5px;display:grid;place-items:center;width:23px;height:23px;color:var(--theme-primary-text);flex-shrink:0}.option-name{flex:1;overflow-wrap:anywhere;display:flex;flex-direction:column;gap:4px}.option-name small,.poll-options b small{font-size:10px;font-weight:400;color:var(--color-text-tertiary)}.poll-options b{display:flex;flex-direction:column;gap:4px;text-align:right;color:var(--theme-primary-text)}.your-vote{display:flex;gap:3px;align-items:center;color:var(--theme-primary-text);font-size:10px;white-space:nowrap}.approval-box{margin:18px 0 12px;background:var(--color-bg-page);border-radius:12px;padding:13px}.approval-totals{display:flex;gap:22px;font-size:12px}.approval-totals span{display:flex;align-items:center;gap:4px;color:var(--theme-primary-text)}.approval-totals span+span{color:var(--color-expense)}.approval-box textarea{box-sizing:border-box;margin-top:12px;width:100%;resize:vertical;border:1px solid var(--color-border-light);border-radius:9px;padding:10px;background:var(--color-bg-card);color:var(--color-text-primary);font-size:12px}.approval-actions{display:grid;grid-template-columns:1fr 1fr;gap:9px;margin-top:8px}.approval-actions button{display:flex;gap:4px;align-items:center;justify-content:center;border:1px solid var(--color-border);border-radius:8px;padding:10px 4px;font-size:12px;background:var(--color-bg-card);color:var(--theme-primary-text)}.approval-actions .approve{background:var(--theme-primary);color:#fff;border-color:var(--theme-primary)}.decision-state{display:flex;flex-wrap:wrap;justify-content:space-between;gap:7px;font-size:10px;color:var(--color-text-tertiary);margin:12px 0 15px}.post-footer{display:flex;gap:20px;border-top:1px solid var(--color-border-light);padding-top:13px}.post-footer button{border:0;background:none;display:flex;align-items:center;gap:6px;font-size:11px;color:var(--color-text-tertiary)}.post-footer button:last-child{margin-left:auto}.post-footer .watching{color:var(--theme-primary-text)}.discussion{padding-top:16px}.discussion h4{font-size:12px;margin:0 0 15px}.muted{color:var(--color-text-tertiary);font-size:12px}.comment{display:flex;gap:9px;margin-bottom:15px}.mini-avatar{display:grid;place-items:center;width:26px;height:26px;border-radius:50%;background:var(--theme-primary-soft);color:var(--theme-primary-text);font-size:11px;flex-shrink:0}.comment strong{font-size:11px}.comment p{font-size:12px;color:var(--color-text-secondary);margin:5px 0;white-space:pre-wrap;overflow-wrap:anywhere}.response-choice{font-size:10px;color:var(--theme-primary-text);margin-left:8px}.comment-form{display:flex;gap:8px}.comment-form input{width:100%;min-width:0;box-sizing:border-box;border:1px solid var(--color-border-light);border-radius:9px;background:var(--color-bg-page);padding:10px;color:var(--color-text-primary);font-size:12px}.comment-form button{padding:9px 12px;font-size:12px}.draft-actions{display:flex;justify-content:flex-end;gap:10px;margin-top:20px}.guide-hero{position:relative;isolation:isolate;overflow:hidden;background:var(--theme-primary-soft);padding:26px 20px;border-radius:18px;color:var(--theme-primary-text)}.guide-hero>span{font-size:10px;letter-spacing:1px}.guide-hero h2{font-size:25px;line-height:1.55;margin:17px 0 12px;font-weight:650}.guide-hero p{font-size:11px;line-height:1.8;color:var(--color-text-secondary);max-width:170px}.guide-hero button{display:flex;gap:10px;align-items:center;background:var(--color-bg-card);border:0;border-radius:8px;padding:10px 12px;margin-top:20px;font-size:11px;color:var(--theme-primary-text)}.hero-leaf{position:absolute;right:-15px;bottom:10px;opacity:.12;transform:rotate(-25deg);z-index:-1}.guide{padding:20px 16px;margin-top:17px}.guide h3{font-size:12px;margin:0 0 19px}.guide>div{display:flex;gap:10px;margin:15px 0}.guide b{color:var(--theme-primary-text);font-size:16px}.guide p{display:flex;flex-direction:column;gap:7px;margin:0}.guide strong{font-size:11px;font-weight:500}.guide p span{font-size:10px;color:var(--color-text-tertiary);line-height:1.8}.identity-note,.feed-caption{font-size:10px;color:var(--color-text-tertiary);line-height:1.8;padding:0 8px}.feed-caption{text-align:center;margin-top:25px}.error-banner{display:flex;justify-content:space-between;gap:12px;padding:12px 16px;border:1px solid var(--color-expense);background:var(--color-expense-bg);color:var(--color-expense);border-radius:10px;margin-bottom:20px;font-size:12px}.error-banner button{border:0;background:transparent;color:inherit;text-decoration:underline;white-space:nowrap}.empty-state{padding:60px 12px;text-align:center;background:var(--color-bg-card);border-radius:18px;color:var(--color-text-tertiary)}.empty-state h3{font-size:16px;color:var(--color-text-primary)}.empty-state p{font-size:12px;margin-bottom:22px}.spinning{animation:spin 1s linear infinite}@keyframes spin{to{transform:rotate(360deg)}}@media(max-width:1250px){.square-grid{grid-template-columns:210px minmax(0,1fr)}.guide-panel{display:none}}@media(max-width:700px){.decision-square{padding:20px 14px 110px}.square-header{align-items:flex-start;gap:10px;margin-bottom:20px}.square-header h1{font-size:25px}.square-header h1 span{display:none}.square-header p{font-size:11px;line-height:1.7}.square-header>.primary{padding:10px;font-size:11px;margin-top:20px}.overline{font-size:10px;letter-spacing:0}.square-grid{display:flex;flex-direction:column;gap:17px}.personal-panel,.feed-panel{width:100%;min-width:0}.personal-panel{gap:10px}.profile{padding:14px;display:grid;grid-template-columns:40px 1fr;gap:4px 10px;text-align:left}.profile-avatar{grid-row:span 2;width:40px;height:40px;font-size:20px;margin:0}.profile>strong{font-size:12px}.profile-caption{margin:0;font-size:10px}.profile-stats{grid-column:1/-1;margin:9px 0 0;padding-top:12px;text-align:center;gap:8px}.profile-stats b{font-size:18px}.profile-stats div{gap:3px}.record-nav{display:flex;overflow:auto;padding:5px;border-radius:12px}.record-nav button{justify-content:center;gap:4px;padding:10px 5px;font-size:10px;white-space:nowrap}.record-nav svg{width:13px;height:13px}.record-nav .nav-arrow{display:none}.record-nav button>span{margin:0}.my-summary{display:none}.feed-top h2{font-size:17px}.search{max-width:175px;padding:8px}.search input{font-size:11px}.feed-filters{margin-top:13px}.type-tabs button{font-size:11px;padding:7px 10px}.post-card{padding:17px;margin-bottom:12px}.post-card>h3{font-size:16px}.post-tags .amount{font-size:17px}.reason{font-size:12px}.approval-actions button{font-size:11px}.comment-form button{padding:8px}.post-images :deep(.el-image){width:70px;height:70px}.status-pill{font-size:10px}.error-banner{font-size:11px}}
</style>

