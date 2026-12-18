<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElDialog, ElMessage, ElMessageBox } from 'element-plus'
import 'element-plus/es/components/dialog/style/css'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'
import { Plus, X, ImagePlus, Send, Save } from 'lucide-vue-next'
import { decisionApi, decisionTags, type DecisionInput, type DecisionPost } from '@shared/api/decision'
import { imageApi } from '@shared/api/image'
import { isHandledError } from '@shared/api/request'
const emit = defineEmits<{ saved: [post: DecisionPost] }>()
const visible = ref(false), saving = ref(false), uploading = ref(false)
const draftId = ref<string>()
function empty(): DecisionInput { return { title: '', item: '', type: 'APPROVAL', reason: '', alternative: '', price: null, currency: 'CNY', tags: [], images: [], options: [{ label: '', price: null }, { label: '', price: null }], rule: 'SINGLE', hours: 24, quota: 5, draft: false } }
const form = ref<DecisionInput>(empty())
let baseline = ''
function open(post?: DecisionPost) {
  form.value = post ? JSON.parse(JSON.stringify(post)) : empty()
  draftId.value = post?.id
  baseline = JSON.stringify(form.value)
  visible.value = true
}
defineExpose({ open })
const isPoll = computed(() => form.value.type === 'POLL')
function switchType(type: 'APPROVAL' | 'POLL') {
  form.value.type = type
  if (type === 'POLL' && form.value.rule === 'SINGLE') form.value.rule = 'TIME'
}
function tag(t: string) {
  const at = form.value.tags.indexOf(t)
  if (at >= 0) form.value.tags.splice(at, 1)
  else if (form.value.tags.length < 3) form.value.tags.push(t)
  else ElMessage.info('最多选择 3 个标签')
}
async function upload(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  input.value = ''
  if (files.length + form.value.images.length > 4) return void ElMessage.warning('最多上传 4 张图片')
  if (files.some(f => !['image/jpeg','image/png','image/webp'].includes(f.type) || f.size > 5 * 1024 * 1024)) return void ElMessage.warning('请选择 5MB 以内的 JPG、PNG 或 WebP 图片')
  uploading.value = true
  try {
    for (const file of files) {
      const r = await imageApi.upload(file)
      form.value.images.push(r.data.data.fileName)
    }
  } catch (e) { if (!isHandledError(e)) ElMessage.error('图片上传失败，请重试') }
  finally { uploading.value = false }
}
async function save(draft: boolean) {
  const data: DecisionInput = JSON.parse(JSON.stringify(form.value))
  data.draft = draft
  data.title = (isPoll.value ? data.title : data.item).trim()
  data.reason = data.reason.trim()
  if (!draft && (!data.title || !data.reason || !data.tags.length)) return void ElMessage.warning('请填写必填内容，并选择至少一个标签')
  if (!draft && !isPoll.value && (data.price === null || data.price <= 0)) return void ElMessage.warning('请输入大于零的价格')
  if (!draft && isPoll.value && (data.options.some(o => !o.label.trim()) || new Set(data.options.map(o => o.label.trim())).size !== data.options.length)) return void ElMessage.warning('请填写至少两个不同的投票选项')
  saving.value = true
  try { const post = await decisionApi.save(data, draftId.value); emit('saved', post); visible.value = false; ElMessage.success(draft ? '草稿已保存' : '已发布到广场') }
  catch (e) { if (!isHandledError(e)) ElMessage.error('保存失败，内容仍保留在表单中') }
  finally { saving.value = false }
}
async function beforeClose(done: () => void) {
  if (saving.value || uploading.value) return
  if (JSON.stringify(form.value) !== baseline) {
    try { await ElMessageBox.confirm('表单有未保存的内容，关闭后将丢弃本次修改。可返回并选择“存草稿”。', '关闭编辑', { confirmButtonText: '丢弃修改', cancelButtonText: '继续编辑', type: 'warning', customClass: 'decision-confirm' }) }
    catch { return }
  }
  done()
}
</script>

<template>
  <ElDialog v-model="visible" append-to-body title="发起消费决策" width="min(760px, calc(100vw - 24px))" top="5vh" class="decision-composer" :before-close="beforeClose" :close-on-click-modal="false" :close-on-press-escape="!saving && !uploading" destroy-on-close>
    <div class="composer-content">
      <div class="participation"><strong>参与方式</strong><div class="segmented"><button :class="{ selected: !isPoll }" @click="switchType('APPROVAL')">通过 / 驳回</button><button :class="{ selected: isPoll }" @click="switchType('POLL')">选项投票</button></div></div>
      <label v-if="isPoll" class="field">纠结什么？<em>*</em><input v-model="form.title" maxlength="80" placeholder="例如：这三款耳机选哪个？" /></label>
      <template v-else>
        <label class="field">想买什么<em>*</em><input v-model="form.item" maxlength="80" placeholder="例如：无线降噪耳机、机械键盘…" /></label>
        <label class="field">价格<em>*</em><div class="price-fields"><select v-model="form.currency" aria-label="货币"><option value="CNY">¥ 人民币</option><option value="USD">$ 美元</option><option value="EUR">€ 欧元</option></select><input v-model.number="form.price" type="number" min="0.01" max="100000000" step="0.01" placeholder="0.00" /></div></label>
      </template>
      <div v-if="isPoll" class="field">选项<em>*</em><div v-for="(option, i) in form.options" :key="i" class="edit-option"><span>{{ String.fromCharCode(65 + i) }}</span><input v-model="option.label" maxlength="80" :aria-label="'选项' + (i + 1)" placeholder="填写选项名称" /><input v-model.number="option.price" type="number" min="0" step="0.01" :aria-label="'选项' + (i + 1) + '价格'" placeholder="价格（选填）" /><button v-if="form.options.length > 2" class="icon-btn" aria-label="删除选项" @click="form.options.splice(i,1)"><X :size="16" /></button></div><div class="option-add"><button v-if="form.options.length < 6" @click="form.options.push({ label: '', price: null })"><Plus :size="16" /> 添加选项（最多 6 个）</button><select v-model="form.currency" aria-label="选项货币"><option value="CNY">¥ 人民币</option><option value="USD">$ 美元</option><option value="EUR">€ 欧元</option></select></div></div>
      <label class="field">{{ isPoll ? '纠结点' : '为什么想买？' }}<em>*</em><textarea v-model="form.reason" :maxlength="isPoll ? 500 : 300" rows="4" :placeholder="isPoll ? '说说你拿不定主意的地方…' : '理由越充分越容易得到有价值的建议，例如旧的坏了、工作需要…'"></textarea><small>{{ form.reason.length }}/{{ isPoll ? 500 : 300 }}</small></label>
      <label v-if="!isPoll" class="field">有没有更便宜的替代品？<textarea v-model="form.alternative" maxlength="300" rows="3" placeholder="有 / 没有，简单说明（选填）"></textarea><small>{{ form.alternative.length }}/300</small></label>
      <div class="field">上传图片 <span class="muted">选填，最多 4 张</span><div class="upload-list"><div v-for="(name,i) in form.images" :key="name" class="upload-preview"><img :src="imageApi.getUrl(name)" alt="待发布图片" /><button :disabled="uploading" aria-label="移除图片" @click="form.images.splice(i,1)"><X :size="14" /></button></div><label v-if="form.images.length < 4" class="upload-button"><ImagePlus :size="24" /><span>{{ uploading ? '上传中…' : '添加图片' }}</span><input type="file" accept="image/png,image/jpeg,image/webp" multiple :disabled="uploading || saving" @change="upload" /></label></div><small>支持 JPG、PNG、WebP，每张不超过 5MB</small></div>
      <section class="field"><strong>{{ isPoll ? '投票设置' : '审批方式' }}</strong><div v-if="!isPoll" class="mode-grid"><button :class="{ selected: form.rule === 'SINGLE' }" @click="form.rule = 'SINGLE'"><b>单人审批</b><span>第一人处理后结束</span></button><button :class="{ selected: form.rule !== 'SINGLE' }" @click="form.rule = 'TIME'"><b>多人审批</b><span>汇总大家的意见</span></button></div><div v-if="form.rule !== 'SINGLE' || isPoll" class="rule-box"><label><input v-model="form.rule" type="radio" value="TIME" /><span><b>{{ isPoll ? '限时投票' : '限时全员审批' }}</b><small>到时自动结束，汇总参与结果</small></span><select v-model.number="form.hours" aria-label="持续时间"><option :value="2">2 小时</option><option :value="6">6 小时</option><option :value="24">24 小时</option><option :value="72">3 天</option><option :value="168">7 天</option></select></label><label><input v-model="form.rule" type="radio" value="QUOTA" /><span><b>定额人数{{ isPoll ? '投票' : '审批' }}</b><small>达到人数即结束，最长等待 {{ form.hours }} 小时</small></span><select v-model.number="form.quota" aria-label="参与人数"><option v-for="n in [3,5,10,20,50]" :key="n" :value="n">{{ n }} 人</option></select></label></div><p v-else class="hint">广场第一位用户通过或驳回后结束；24 小时无人参与则到期结束。</p></section>
      <div class="destination"><strong>发布到广场</strong><span>让其他用户帮你把关，汇总真实意见</span></div>
      <div class="field"><div class="field-title">内容标签<em>*</em><span class="muted">最多 3 个（{{ form.tags.length }}/3）</span></div><div class="tag-grid"><button v-for="t in decisionTags" :key="t" :class="{ selected: form.tags.includes(t) }" @click="tag(t)">{{ t }}</button></div></div>
    </div>
    <template #footer><div class="composer-footer"><button :disabled="saving || uploading" class="secondary" @click="save(true)"><Save :size="16" /> 存草稿</button><button :disabled="saving || uploading" class="primary" @click="save(false)"><Send :size="16" /> {{ saving ? '保存中…' : isPoll ? '发布投票' : '提交审批' }}</button></div></template>
  </ElDialog>
</template>

<style scoped>

.composer-content{display:flex;flex-direction:column;gap:24px;color:var(--color-text-primary);max-height:66vh;overflow-y:auto;padding:3px 8px 8px}.participation{display:flex;align-items:center;justify-content:space-between;padding:14px;background:var(--color-bg-page);border-radius:14px}.segmented{display:flex;background:var(--color-border-light);border-radius:10px;padding:3px}.segmented button{border:0;background:transparent;padding:9px 13px;border-radius:8px}.segmented .selected{background:var(--color-bg-card);color:var(--theme-primary-text);box-shadow:0 2px 6px #00000008}.field{display:flex;flex-wrap:wrap;gap:10px;align-items:center;font-size:14px}.field>input,.field>textarea,.field>div:not(.field-title){width:100%;box-sizing:border-box}.field input,.field textarea,.field select{min-width:0;border:1px solid var(--color-border-light);border-radius:12px;background:var(--color-bg-card);padding:13px;color:var(--color-text-primary);font:inherit;box-sizing:border-box}.field textarea{resize:vertical}.field small,.muted{font-size:12px;color:var(--color-text-tertiary)}.field>small{width:100%;text-align:right;margin-top:-4px}.field em{color:var(--color-expense);font-style:normal}button{font:inherit;color:inherit;cursor:pointer}button:disabled{opacity:.5;cursor:wait}.price-fields{display:grid;grid-template-columns:150px 1fr;gap:12px}.edit-option{display:flex;gap:8px;align-items:center}.edit-option>span{background:var(--theme-primary-soft);color:var(--theme-primary-text);padding:7px;border-radius:6px}.edit-option input:first-of-type{flex:1}.edit-option input[type=number]{width:140px}.icon-btn{background:none;border:0}.option-add{display:flex;gap:10px}.option-add>button{flex:1;background:var(--theme-primary-soft);color:var(--theme-primary-text);border:1px solid var(--color-border);border-radius:10px;display:flex;align-items:center;justify-content:center;gap:5px}.upload-list{display:flex;gap:10px;flex-wrap:wrap}.upload-preview,.upload-button{width:94px;height:94px;border-radius:12px;position:relative}.upload-preview img{width:100%;height:100%;object-fit:cover;border-radius:12px}.upload-preview button{position:absolute;right:2px;top:2px;border:0;border-radius:50%;background:var(--color-bg-card);color:var(--color-text-primary);display:grid;place-items:center;padding:4px}.upload-button{border:1px dashed var(--color-border);display:flex;flex-direction:column;gap:6px;align-items:center;justify-content:center;color:var(--color-text-secondary);font-size:12px;cursor:pointer}.upload-button input{display:none}.mode-grid{display:grid;grid-template-columns:1fr 1fr;gap:12px}.mode-grid button{display:flex;flex-direction:column;gap:8px;padding:17px;border:1px solid var(--color-border-light);border-radius:13px;background:var(--color-bg-card);text-align:left}.mode-grid span,.hint{font-size:12px;color:var(--color-text-tertiary)}.mode-grid .selected,.tag-grid .selected{border-color:var(--theme-primary);background:var(--theme-primary-soft);color:var(--theme-primary-text)}.rule-box{border:1px solid var(--color-border-light);padding:4px 14px;border-radius:14px}.rule-box label{display:flex;align-items:center;gap:10px;padding:12px 0}.rule-box label+label{border-top:1px solid var(--color-border-light)}.rule-box input{accent-color:var(--theme-primary)}.rule-box span{flex:1;display:flex;flex-direction:column;gap:6px}.rule-box select{padding:8px}.destination{padding:16px;border:1px solid var(--theme-primary);background:var(--theme-primary-soft);border-radius:13px;display:flex;flex-direction:column;gap:6px;color:var(--theme-primary-text)}.destination span{font-size:12px}.field-title{display:flex;gap:5px;width:100%}.field-title .muted{margin-left:auto}.tag-grid{display:grid;grid-template-columns:repeat(6,1fr);gap:8px}.tag-grid button{border:1px solid var(--color-border-light);border-radius:9px;background:var(--color-bg-page);padding:9px 2px}.composer-footer{display:flex;gap:12px;justify-content:flex-end}.composer-footer button{border-radius:12px;padding:12px 22px;display:flex;align-items:center;gap:7px}.primary{border:0;background:var(--theme-primary);color:white}.secondary{border:1px solid var(--color-border-light);background:var(--color-bg-card)}@media(max-width:600px){.composer-content{gap:20px;padding:0 0 8px;max-height:65vh}.tag-grid{grid-template-columns:repeat(4,1fr)}.edit-option input[type=number]{width:95px}.edit-option{gap:5px}.edit-option input{padding:10px 7px}.price-fields{grid-template-columns:120px 1fr}.participation{padding:10px}.segmented button{padding:8px}.composer-footer button{flex:1;justify-content:center}.rule-box{padding:2px 9px}.rule-box small{font-size:11px}}
</style>
<style>
.el-dialog.decision-composer{--el-dialog-bg-color:var(--color-bg-card);--el-dialog-border-radius:18px;--el-text-color-primary:var(--color-text-primary);--el-text-color-regular:var(--color-text-secondary)}
.el-message-box.decision-confirm{--el-bg-color:var(--color-bg-card);--el-text-color-primary:var(--color-text-primary);--el-text-color-regular:var(--color-text-secondary);--el-border-color-lighter:var(--color-border-light);max-width:calc(100vw - 30px)}
</style>
