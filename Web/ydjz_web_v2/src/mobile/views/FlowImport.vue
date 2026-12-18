<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { closeToast, showConfirmDialog, showLoadingToast, showToast } from 'vant'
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
const selectedCount = computed(() => preview.value?.rows.filter(row => row.selected && row.valid && !row.duplicate).length || 0)

function flattenTypes(items: TypeWithChildren[], output: Type[] = []) {
  for (const item of items) {
    if (item.childrenTypes?.length) flattenTypes(item.childrenTypes, output)
    else if (!item.disable && !item.archive) output.push(item)
  }
  return output
}

async function loadOptions() {
  try {
    const [actionsRes, typesRes, accountsRes] = await Promise.all([actionApi.getAll(), typeApi.getAll(), accountApi.getAll()])
    actions.value = actionsRes.data.data || []
    types.value = flattenTypes(typesRes.data.data || [])
    accounts.value = accountsRes.data.data || []
    expenseActionId.value ||= expenseActions.value[0]?.id
    incomeActionId.value ||= incomeActions.value[0]?.id
    expenseTypeId.value ||= types.value.find(item => item.actionId === expenseActionId.value)?.id || types.value[0]?.id
    incomeTypeId.value ||= types.value.find(item => item.actionId === incomeActionId.value)?.id || types.value[0]?.id
  } catch { showToast('导入选项加载失败') }
}

async function loadBatches() {
  try {
    const res = await flowImportApi.batches()
    batches.value = res.data.data || []
  } catch { showToast('导入记录加载失败') }
}

async function selectFile(event: Event) {
  const target = event.target as HTMLInputElement
  const file = target.files?.[0]
  if (!file) return
  loading.value = true
  showLoadingToast({ message: '正在识别账单…', forbidClick: true, duration: 0 })
  try {
    const res = await flowImportApi.preview(file)
    preview.value = res.data.data || null
    closeToast()
    if (preview.value) showToast(`识别到 ${preview.value.totalCount} 条${sourceLabels[preview.value.sourceType] || ''}账单`)
  } catch { closeToast(); showToast('账单识别失败，请检查 CSV 格式') }
  finally { loading.value = false; target.value = '' }
}

async function confirmImport() {
  if (!preview.value) return
  if (!expenseActionId.value || !incomeActionId.value || !expenseTypeId.value || !incomeTypeId.value) return showToast('请先选择收入和支出的默认类型与分类')
  if (!selectedCount.value) return showToast('没有可导入的新账单')
  confirming.value = true
  showLoadingToast({ message: '正在导入…', forbidClick: true, duration: 0 })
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
    preview.value = null
    await loadBatches()
    closeToast()
    showToast(`导入完成：新增 ${res.data.data?.importedCount || 0} 条`)
  } catch { closeToast(); showToast('账单导入失败') }
  finally { confirming.value = false }
}

async function rollback(batch: FlowImportBatch) {
  try {
    await showConfirmDialog({ title: '回滚导入', message: `将删除该批次导入的 ${batch.importedCount} 条流水并恢复账户余额，是否继续？` })
    showLoadingToast({ message: '正在回滚…', forbidClick: true, duration: 0 })
    const res = await flowImportApi.rollback(batch.id)
    await loadBatches()
    closeToast()
    showToast(`已回滚 ${res.data.data || 0} 条流水`)
  } catch { closeToast() }
}

onMounted(() => Promise.all([loadOptions(), loadBatches()]))
</script>

<template>
  <div class="import-page">
    <main>
      <section class="safe-tip"><van-icon name="shield-o" size="22"/><div><strong>安全导入</strong><span>先预览再写入，重复交易自动跳过，已导入批次可以回滚。</span></div></section>
      <van-button block type="primary" icon="upgrade" :loading="loading" @click="fileInput?.click()">上传 CSV 账单</van-button>
      <input ref="fileInput" type="file" accept=".csv,text/csv" hidden @change="selectFile" />

      <section v-if="preview" class="panel">
        <div class="heading"><div><h2>导入预览</h2><span>{{ sourceLabels[preview.sourceType] || preview.sourceType }} · {{ preview.totalCount }} 条，重复 {{ preview.duplicateCount }} 条</span></div><button @click="preview = null">取消</button></div>
        <div class="mapping">
          <label>支出收支类型<select v-model.number="expenseActionId"><option v-for="item in expenseActions" :key="item.id" :value="item.id">{{ item.hname }}</option></select></label>
          <label>支出分类<select v-model.number="expenseTypeId"><option v-for="item in types" :key="item.id" :value="item.id">{{ item.tname }}</option></select></label>
          <label>收入收支类型<select v-model.number="incomeActionId"><option v-for="item in incomeActions" :key="item.id" :value="item.id">{{ item.hname }}</option></select></label>
          <label>收入分类<select v-model.number="incomeTypeId"><option v-for="item in types" :key="item.id" :value="item.id">{{ item.tname }}</option></select></label>
          <label>默认账户（可选）<select v-model.number="accountId"><option :value="undefined">不指定账户</option><option v-for="item in accounts" :key="item.id" :value="item.id">{{ item.name }}</option></select></label>
        </div>
        <div class="preview-list">
          <label v-for="row in preview.rows" :key="row.fingerprint" class="preview-row" :class="{ duplicate: row.duplicate, invalid: !row.valid }">
            <input v-model="row.selected" type="checkbox" :disabled="row.duplicate || !row.valid" />
            <div><strong>{{ row.direction === 'INCOME' ? '+' : '-' }}¥{{ row.money }} · {{ row.merchant || '未知交易方' }}</strong><span>{{ row.occurredAt }} · {{ row.note || row.category || '无摘要' }}</span></div>
            <em>{{ row.duplicate ? '重复' : row.valid ? '待导入' : row.error }}</em>
          </label>
        </div>
        <van-button block type="primary" :loading="confirming" @click="confirmImport">确认导入 {{ selectedCount }} 条</van-button>
      </section>

      <section class="panel">
        <div class="heading"><div><h2>导入批次</h2><span>可查看和回滚历史导入</span></div><button @click="loadBatches">刷新</button></div>
        <van-empty v-if="!batches.length" description="还没有导入批次" />
        <div v-for="batch in batches" :key="batch.id" class="batch-row"><div><strong>#{{ batch.id }} · {{ sourceLabels[batch.sourceType] || batch.sourceType }}</strong><span>{{ batch.fileName }}<br>{{ batch.createdAt }}</span><small>新增 {{ batch.importedCount }} / 重复 {{ batch.duplicateCount }}</small></div><van-button v-if="batch.status === 'COMMITTED'" size="small" plain type="danger" @click="rollback(batch)">回滚</van-button><van-tag v-else>已回滚</van-tag></div>
      </section>
    </main>
  </div>
</template>

<style scoped>
.import-page{padding-top:52px;min-height:100vh;background:var(--color-bg-page);color:var(--color-text-primary)}main{padding:14px 12px 36px}.safe-tip,.panel{background:var(--color-bg-card);border:1px solid var(--color-border-light);border-radius:16px;box-shadow:var(--theme-shadow)}.safe-tip{display:flex;align-items:center;gap:11px;padding:14px;margin-bottom:13px;color:var(--color-income)}.safe-tip strong,.safe-tip span{display:block}.safe-tip span{margin-top:3px;color:var(--color-text-secondary);font-size:12px;line-height:1.5}.panel{margin-top:14px;padding:16px}.heading{display:flex;align-items:center;justify-content:space-between;gap:10px}.heading h2{margin:0;font-size:17px}.heading span{display:block;margin-top:4px;color:var(--color-text-tertiary);font-size:11px}.heading button{border:0;background:transparent;color:var(--theme-primary)}.mapping{display:grid;grid-template-columns:1fr 1fr;gap:9px;margin:15px 0}.mapping label{display:flex;flex-direction:column;gap:5px;color:var(--color-text-secondary);font-size:11px}.mapping label:last-child{grid-column:1/-1}.mapping select{min-width:0;padding:9px;border:1px solid var(--color-border);border-radius:9px;background:var(--color-bg-card);color:var(--color-text-primary)}.preview-list{max-height:390px;overflow:auto;margin-bottom:14px;border-top:1px solid var(--color-border-light)}.preview-row{display:flex;align-items:center;gap:9px;padding:11px 0;border-bottom:1px solid var(--color-border-light)}.preview-row>div{flex:1;min-width:0}.preview-row strong,.preview-row span{display:block}.preview-row strong{font-size:13px}.preview-row span{margin-top:4px;color:var(--color-text-tertiary);font-size:11px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.preview-row em{color:var(--theme-primary);font-size:11px;font-style:normal}.preview-row.duplicate,.preview-row.invalid{opacity:.55}.preview-row.invalid em{color:var(--color-expense)}.batch-row{display:flex;align-items:center;gap:10px;padding:13px 0;border-top:1px solid var(--color-border-light)}.batch-row>div{flex:1;min-width:0}.batch-row strong,.batch-row span,.batch-row small{display:block}.batch-row span{margin-top:4px;color:var(--color-text-tertiary);font-size:11px;word-break:break-all}.batch-row small{margin-top:5px;color:var(--color-text-secondary);font-size:11px}
</style>
