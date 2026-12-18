<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { categoryPlan, cents, type diagnose } from '@shared/utils/coach'
import { budgetApi, type BudgetCategory, type BudgetSummary } from '@shared/api/budget'
import { typeApi, type TypeWithChildren } from '@shared/api/type'
import { notifyFlowChanged } from '@shared/utils/flow-details'

const props=defineProps<{history:ReturnType<typeof diagnose>['rows'];ceiling:number;budget:BudgetSummary}>()
const emit=defineEmits<{saved:[message:string]}>()
const types=ref<TypeWithChildren[]>([]), existing=ref<BudgetCategory[]>([])
const loading=ref(true), failed=ref(false), retry=ref(0), independent=ref(false)
const review=ref(false), pending=ref(false), error=ref('')
const edits=ref<Record<number,string>>({})
const yuan=(n:number)=>(n/100).toFixed(2)
const money=(n:number)=>'¥'+yuan(n)
async function readSettings(){
  const [config,categories]=await Promise.all([budgetApi.getConfig(),budgetApi.getCategories()])
  const cfg=config.data.data, items=categories.data.data
  if(config.data.code!==0 || categories.data.code!==0 || !cfg || !Array.isArray(items) ||
    !items.every(c=>Number.isInteger(c.typeId)&&Number.isSafeInteger(cents(c.amount))&&cents(c.amount)>=0))
    throw Error('无法读取分类预算')
  return {items,independent:!!cfg.categoryIndependent,total:cents(cfg.amount),configured:!!cfg.configured,start:cfg.startDay}
}
const signature=ref('')
watch([()=>props.budget,retry],async(_,__,cleanup)=>{
  let stale=false
  cleanup(()=>{stale=true})
  loading.value=true
  failed.value=false
  try{
    const [tree,settings]=await Promise.all([typeApi.getAll(),readSettings()])
    if(stale)return
    if(tree.data.code!==0 || !Array.isArray(tree.data.data))throw Error()
    types.value=tree.data.data
    existing.value=settings.items
    independent.value=settings.independent
    total.value=settings.configured?settings.total:0
    signature.value=JSON.stringify(settings)
    edits.value={}
  }catch{if(!stale)failed.value=true}
  finally{if(!stale)loading.value=false}
},{immediate:true})
const total=ref(0)
const limit=computed(()=>!independent.value && total.value>0?Math.min(props.ceiling,total.value):props.ceiling)
const plan=computed(()=>categoryPlan(props.history,types.value,existing.value,limit.value))
const rows=computed(()=>plan.value.rows.map(r=>{
  const text=edits.value[r.id]??yuan(r.suggested)
  return {...r,text,value:text.trim()?cents(text):NaN}
}))
const sum=computed(()=>rows.value.reduce((n,r)=>n+r.value,plan.value.retained))
const invalid=computed(()=>rows.value.some(r=>!Number.isSafeInteger(r.value)||r.value<0))
const allocations=computed(()=>Object.fromEntries([
  ...plan.value.keep.map(c=>[plan.value.names.get(c.typeId)||c.typeName||'分类 '+c.typeId,cents(c.amount)] as const),
  ...rows.value.map(r=>[r.name,r.value] as const)
]))
defineExpose({allocations,invalid,loading})
const changes=computed(()=>rows.value.filter(r=>r.value!==(r.previous??0)))
const blocked=computed(()=>invalid.value||sum.value>limit.value||!changes.value.length||(!independent.value&&!total.value))
watch([rows,limit],()=>{review.value=false;error.value=''})
async function apply(){
  if(!review.value||blocked.value||pending.value)return
  pending.value=true
  error.value=''
  try{
    const settings=await readSettings()
    if(!review.value || JSON.stringify(settings)!==signature.value)
      throw Error('预算已有变化，请重新读取后核对。')
    const payload=plan.value.keep.map(c=>({typeId:c.typeId,amount:yuan(cents(c.amount))}))
    for(const r of rows.value)if(r.previous!=null||r.value>0)payload.push({typeId:r.id,amount:yuan(r.value)})
    const {data}=await budgetApi.updateCategories(payload)
    if(data.code!==0)throw Error(data.msg||'分类预算保存失败')
    review.value=false
    emit('saved','已应用分类预算，合计 '+money(sum.value)+'。总预算和账户余额未变。')
    notifyFlowChanged()
  }catch(e){error.value=e instanceof Error?e.message:'保存失败，请核对后重试。'}
  finally{pending.value=false}
}
</script>
<template>
  <section class="allocation">
    <h3>每月各类消费怎么安排？</h3>
    <p v-if="loading">正在核对分类预算…</p>
    <p v-else-if="failed">暂时无法读取分类。<button @click="retry++">重新读取</button></p>
    <template v-else>
      <p v-if="!rows.length">近三个完整月暂无可匹配的支出记录，记账后即可查看分类建议。</p>
      <template v-else>
        <p>近三个完整月中有 {{plan.months}} 个月有记录。按可匹配支出的占比分配，最多按历史月均总额安排。必要支出已包含在各分类中。</p>
        <p v-if="limit<ceiling">现有总预算较低，按 {{money(limit)}} 分配。可保留原总预算。</p>
        <div class="line head"><span>分类 · 占比</span><span>历史月均</span><span>计划金额（元）</span></div>
        <div v-for="r in rows" :key="r.id" class="line">
          <div><b>{{r.name}}</b><small>{{r.share}}% · {{r.previous==null?'未设预算':'原 '+money(r.previous)}}</small></div>
          <span>{{money(r.average)}}</span>
          <div><input inputmode="decimal" :aria-label="r.name+'计划金额'" :value="r.text" maxlength="14" :disabled="pending"
            @input="edits[r.id]=($event.target as HTMLInputElement).value"/>
            <small v-if="edits[r.id]!=null">建议 {{money(r.suggested)}}</small>
          </div>
        </div>
        <p v-if="plan.keep.length">保留其他已有额度 {{money(plan.retained)}}（{{plan.keep.map(c=>c.typeName||'分类 '+c.typeId).join('、')}}）。</p>
        <p v-if="invalid" class="warn">请输入非负金额，最多两位小数。</p>
        <p v-else :class="{warn:sum>limit}"><b>分类合计 {{money(sum)}}</b> · {{sum>limit?'超出上限':'机动额度'}} {{money(Math.abs(limit-sum))}}</p>
        <p v-if="!independent && !total">当前未设正数总预算，可先查看方案。保存分类需设置总预算或开启独立分类预算。</p>
        <p v-else-if="!changes.length">当前分类预算与方案一致。</p>
        <button v-if="Object.keys(edits).length" :disabled="pending" @click="edits={}">恢复建议</button>
        <button v-if="!review" :disabled="blocked" @click="review=true">预览分类预算调整</button>
        <div v-else class="confirm">
          <b>核对 {{changes.length}} 项变更</b>
          <p v-for="r in changes" :key="r.id">{{r.name}}　{{r.previous==null?'新增':money(r.previous)}} → {{money(r.value)}}</p>
          <p>立即应用到本期，后续周期沿用。总预算、其他分类和账单保持不变。</p>
          <button class="primary" :disabled="pending" @click="apply">{{pending?'保存中…':'确认应用分类预算'}}</button>
          <button :disabled="pending" @click="review=false">取消调整</button>
        </div>
        <p v-if="error" role="alert">{{error}} <button @click="retry++">重新读取</button></p>
      </template>
      <p v-if="plan.skipped.length">以下分类未匹配或预算层级重叠，未参与分配。{{plan.skipped.join('、')}}</p>
    </template>
  </section>
</template>
<style scoped>
.allocation{background:var(--color-bg-container,#fff);border-radius:14px;padding:14px;margin-top:16px;overflow-wrap:anywhere}
h3{font-size:17px;margin:0 0 6px}
p,small,.head{color:var(--color-text-secondary);font-size:13px;margin:6px 0}
small{display:block;font-size:12px}
.line{display:grid;grid-template-columns:1fr 1fr 1.18fr;gap:8px;align-items:center;border-bottom:1px solid var(--color-border,#ddd);padding:8px 0;font-variant-numeric:tabular-nums}
.line>*{min-width:0}
.line>:last-child{text-align:right}
input,button{font:inherit;color:inherit;box-sizing:border-box;border:1px solid var(--color-border,#ddd);border-radius:9px;padding:7px;background:transparent}
input{width:100%;max-width:160px;text-align:right;font-size:16px}
button{margin:6px 6px 0 0;cursor:pointer;color:var(--accent);font-weight:600;font-size:14px}
button:disabled{opacity:.48;cursor:default}
.confirm{background:var(--theme-primary-soft,#eeefff);border-radius:10px;padding:12px;margin-top:10px}
.primary{background:var(--accent);color:white}
.warn{color:var(--color-expense,#b84829)}
</style>
