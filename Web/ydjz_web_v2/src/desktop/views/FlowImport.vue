<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Upload, RefreshCw, RotateCcw, ShieldCheck } from 'lucide-vue-next'
import { flowImportApi, type FlowImportBatch, type FlowImportPreview } from '@shared/api/flowImport'
import { actionApi, ActionHandle, type Action } from '@shared/api/action'
import { typeApi, type TypeWithChildren, type Type } from '@shared/api/type'
import { accountApi, type Account } from '@shared/api/account'

const fileInput = ref<HTMLInputElement | null>(null)
const loading = ref(false)
const confirming = ref(false)
const preview = ref<FlowImportPreview | null>(null)
const batches = ref<FlowImportBatch[]>([])
const actions = ref<Action[]>([])
const types = ref<Type[]>([])
const accounts = ref<Account[]>([])
const expenseActionId = ref<number>()
const incomeActionId = ref<number>()
const expenseTypeId = ref<number>()
const incomeTypeId = ref<number>()
const accountId = ref<number>()
const sourceLabels: Record<string, string> = { ALIPAY: '支付宝', WECHAT: '微信支付', BANK: '银行卡', GENERIC: '通用账单' }
const expenseActions = computed(() => actions.value.filter(item => item.handle === ActionHandle.OUT))
const incomeActions = computed(() => actions.value.filter(item => item.handle === ActionHandle.IN))

function flattenTypes(items: TypeWithChildren[], output: Type[] = []) {
  for (const item of items) {
    if (item.childrenTypes?.length) flattenTypes(item.childrenTypes, output)
    else if (!item.disable && !item.archive) output.push(item)
  }
  return output
}

async function loadOptions() {
  const [actionsRes, typesRes, accountsRes] = await Promise.all([actionApi.getAll(), typeApi.getAll(), accountApi.getAll()])
  actions.value = actionsRes.data.data || []
  types.value = flattenTypes(typesRes.data.data || [])
  accounts.value = accountsRes.data.data || []
  expenseActionId.value ||= expenseActions.value[0]?.id
  incomeActionId.value ||= incomeActions.value[0]?.id
  expenseTypeId.value ||= types.value.find(item => item.actionId === expenseActionId.value)?.id || types.value[0]?.id
  incomeTypeId.value ||= types.value.find(item => item.actionId === incomeActionId.value)?.id || types.value[0]?.id
}

async function loadBatches() {
  const res = await flowImportApi.batches()
  batches.value = res.data.data || []
}

async function selectFile(event: Event) {
  const target = event.target as HTMLInputElement
  const file = target.files?.[0]
  if (!file) return
  loading.value = true
  try {
    const res = await flowImportApi.preview(file)
    preview.value = res.data.data || null
    if (preview.value) ElMessage.success(`识别到 ${preview.value.totalCount} 条${sourceLabels[preview.value.sourceType] || ''}账单`)
  } finally {
    loading.value = false
    target.value = ''
  }
}

async function confirmImport() {
  if (!preview.value) return
  if (!expenseActionId.value || !incomeActionId.value || !expenseTypeId.value || !incomeTypeId.value) {
    ElMessage.warning('请先选择收入和支出的默认收支类型与分类')
    return
  }
  const selected = preview.value.rows.filter(row => row.selected && row.valid && !row.duplicate)
  if (!selected.length) { ElMessage.warning('没有可导入的新账单'); return }
  confirming.value = true
  try {
    const res = await flowImportApi.confirm({
      sourceType: preview.value.sourceType,
      fileName: preview.value.fileName,
      fileHash: preview.value.fileHash,
      expenseActionId: expenseActionId.value,
      incomeActionId: incomeActionId.value,
      expenseTypeId: expenseTypeId.value,
      incomeTypeId: incomeTypeId.value,
      accountId: accountId.value,
      rows: preview.value.rows,
    })
    const result = res.data.data
    ElMessage.success(`导入完成：新增 ${result?.importedCount || 0} 条，重复 ${result?.duplicateCount || 0} 条`)
    preview.value = null
    await loadBatches()
  } finally { confirming.value = false }
}

async function rollback(batch: FlowImportBatch) {
  try {
    await ElMessageBox.confirm(`将删除该批次导入的 ${batch.importedCount} 条流水并恢复账户余额，是否继续？`, '回滚导入', { type: 'warning' })
    const res = await flowImportApi.rollback(batch.id)
    ElMessage.success(`已回滚 ${res.data.data || 0} 条流水`)
    await loadBatches()
  } catch (error: any) { if (error !== 'cancel' && error !== 'close') throw error }
}

onMounted(async () => { await Promise.all([loadOptions(), loadBatches()]) })
</script>

<template>
  <div class="import-page">
    <div class="page-title-row"><div><h1>账单导入与对账</h1><p>先预览、再确认写入；同一交易重复导入会自动跳过。</p></div><button class="upload-button" :disabled="loading" @click="fileInput?.click()"><Upload :size="18" /> 上传 CSV</button><input ref="fileInput" type="file" accept=".csv,text/csv" hidden @change="selectFile" /></div>
    <section class="tips-card"><div class="tips-icon"><ShieldCheck :size="22" /></div><div><strong>安全导入</strong><span>预览阶段不会修改账本，确认后才会写入；每个批次都可以回滚。</span></div></section>
    <section v-if="preview" class="panel-card">
      <div class="section-heading"><h2>预览：{{ sourceLabels[preview.sourceType] || preview.sourceType }}</h2><span>{{ preview.totalCount }} 条记录，{{ preview.duplicateCount }} 条重复</span></div>
      <div class="mapping-grid">
        <label>支出收支类型<select v-model="expenseActionId"><option v-for="item in expenseActions" :key="item.id" :value="item.id">{{ item.hname }}</option></select></label>
        <label>支出分类<select v-model="expenseTypeId"><option v-for="item in types" :key="item.id" :value="item.id">{{ item.tname }}</option></select></label>
        <label>收入收支类型<select v-model="incomeActionId"><option v-for="item in incomeActions" :key="item.id" :value="item.id">{{ item.hname }}</option></select></label>
        <label>收入分类<select v-model="incomeTypeId"><option v-for="item in types" :key="item.id" :value="item.id">{{ item.tname }}</option></select></label>
        <label>默认账户（可选）<select v-model="accountId"><option :value="undefined">不指定账户</option><option v-for="item in accounts" :key="item.id" :value="item.id">{{ item.name }}</option></select></label>
      </div>
      <div class="table-wrap"><table><thead><tr><th>导入</th><th>发生时间</th><th>方向</th><th>金额</th><th>交易对方</th><th>摘要</th><th>状态</th></tr></thead><tbody><tr v-for="row in preview.rows" :key="row.fingerprint" :class="{ duplicate: row.duplicate, invalid: !row.valid }"><td><input v-model="row.selected" type="checkbox" :disabled="row.duplicate || !row.valid" /></td><td>{{ row.occurredAt }}</td><td>{{ row.direction === 'INCOME' ? '收入' : '支出' }}</td><td>{{ row.money }}</td><td>{{ row.merchant || '-' }}</td><td>{{ row.note || row.category || '-' }}</td><td>{{ row.duplicate ? '重复' : row.valid ? '待导入' : row.error }}</td></tr></tbody></table></div>
      <div class="actions-row"><button class="ghost-button" @click="preview = null">取消</button><button class="primary-button" :disabled="confirming" @click="confirmImport">确认导入</button></div>
    </section>
    <section class="panel-card"><div class="section-heading"><h2>导入批次</h2><button class="icon-button" title="刷新" @click="loadBatches"><RefreshCw :size="17" /></button></div><div v-if="!batches.length" class="empty">还没有导入批次</div><div v-for="batch in batches" :key="batch.id" class="batch-row"><div><strong>#{{ batch.id }} · {{ sourceLabels[batch.sourceType] || batch.sourceType }}</strong><small>{{ batch.fileName }} · {{ batch.createdAt }}</small></div><div class="batch-stat">新增 {{ batch.importedCount }} / 重复 {{ batch.duplicateCount }}</div><button v-if="batch.status === 'COMMITTED'" class="rollback-button" @click="rollback(batch)"><RotateCcw :size="15" /> 回滚</button><span v-else class="rolled-back">已回滚</span></div></section>
  </div>
</template>

<style scoped>
.import-page{padding:28px 32px 40px;max-width:1500px;margin:0 auto;color:var(--color-text-primary)}.page-title-row{display:flex;align-items:center;gap:18px;margin-bottom:20px}.page-title-row>div:first-child{flex:1}.page-title-row h1{margin:0;font-size:28px}.page-title-row p{margin:8px 0 0;color:var(--color-text-tertiary)}button{font:inherit;cursor:pointer}.upload-button,.primary-button{display:inline-flex;align-items:center;gap:7px;border:0;border-radius:12px;padding:11px 18px;background:var(--theme-primary);color:#fff;font-weight:700}.upload-button:disabled,.primary-button:disabled{opacity:.6;cursor:not-allowed}.tips-card,.panel-card{background:var(--color-bg-card);border:1px solid var(--color-border-light);border-radius:20px;box-shadow:var(--theme-shadow)}.tips-card{display:flex;align-items:center;gap:12px;padding:15px 18px;margin-bottom:18px}.tips-icon{display:grid;place-items:center;width:38px;height:38px;border-radius:12px;background:var(--color-income-bg);color:var(--color-income)}.tips-card strong{display:block;margin-bottom:3px}.tips-card span{color:var(--color-text-secondary);font-size:13px}.panel-card{padding:22px;margin-bottom:18px}.section-heading{display:flex;align-items:center;gap:12px;margin-bottom:18px}.section-heading h2{margin:0;font-size:19px}.section-heading span{color:var(--color-text-tertiary);font-size:13px}.icon-button{margin-left:auto;border:0;background:var(--theme-primary-soft);color:var(--theme-primary);border-radius:10px;padding:8px}.mapping-grid{display:grid;grid-template-columns:repeat(5,minmax(130px,1fr));gap:12px;margin-bottom:20px}.mapping-grid label{display:flex;flex-direction:column;gap:6px;color:var(--color-text-secondary);font-size:13px}.mapping-grid select{border:1px solid var(--color-border);border-radius:10px;padding:9px;background:var(--color-bg-card);color:var(--color-text-primary)}.table-wrap{overflow:auto;border:1px solid var(--color-border-light);border-radius:14px}table{width:100%;border-collapse:collapse;min-width:760px}th,td{padding:11px 12px;text-align:left;border-bottom:1px solid var(--color-border-light);font-size:13px}th{background:var(--theme-primary-soft);color:var(--color-text-secondary);font-weight:700}tr:last-child td{border-bottom:0}.duplicate td{color:var(--color-text-tertiary);background:rgba(255,200,87,.06)}.invalid td{color:var(--color-expense);background:var(--color-expense-bg)}.actions-row{display:flex;justify-content:flex-end;gap:10px;margin-top:18px}.ghost-button{border:1px solid var(--color-border);background:transparent;color:var(--color-text-secondary);border-radius:11px;padding:10px 17px}.batch-row{display:flex;align-items:center;gap:18px;padding:14px 0;border-top:1px solid var(--color-border-light)}.batch-row>div:first-child{flex:1}.batch-row strong,.batch-row small{display:block}.batch-row small{margin-top:5px;color:var(--color-text-tertiary)}.batch-stat{color:var(--color-text-secondary);font-size:13px}.rollback-button{display:inline-flex;align-items:center;gap:5px;border:1px solid var(--color-expense);border-radius:10px;background:transparent;color:var(--color-expense);padding:7px 10px}.rolled-back,.empty{color:var(--color-text-tertiary);font-size:13px}.empty{text-align:center;padding:28px}@media(max-width:1100px){.mapping-grid{grid-template-columns:repeat(2,minmax(160px,1fr))}}@media(max-width:700px){.import-page{padding:18px 14px}.page-title-row{align-items:flex-start}.page-title-row h1{font-size:23px}.mapping-grid{grid-template-columns:1fr}.batch-row{align-items:flex-start;flex-wrap:wrap}.batch-stat{margin-left:auto}}
</style>
