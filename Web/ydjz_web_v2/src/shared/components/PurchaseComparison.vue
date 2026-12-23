<script setup lang="ts">
import { computed } from 'vue'
import { CheckCircle2, Circle, Scale } from 'lucide-vue-next'
import { cash } from '../utils/audit'
import type { PurchaseChoice, PurchaseMode, PurchaseSettings } from '../utils/purchases'

const props = defineProps<{ choices: PurchaseChoice[]; available: number | null }>()
const mode = defineModel<PurchaseMode>({ required: true })
const settings = defineModel<PurchaseSettings>('settings', { required: true })
const selected = computed(() => props.choices.find(o => o.mode === mode.value))
const plan = computed(() => selected.value?.plan)
const price = computed(() => props.choices.find(o => o.mode === 'full')!.plan!.total)
const daily = (n: number) => n < 1 ? '不足 ¥0.01' : cash(Math.round(n))
</script>

<template>
  <section class="comparison">
    <strong><Scale :size="18"/> 选择购买方式</strong>
    <div class="choices" role="group" aria-label="购买方式">
      <button v-for="o in choices" :key="o.mode" type="button" :aria-pressed="mode===o.mode"
        :aria-label="o.label" @click="mode=o.mode">
        <b><component :is="mode===o.mode ? CheckCircle2 : Circle" :size="16"/>{{o.label}}</b>
        <template v-if="o.plan">
          <span v-if="o.mode==='save'">{{settings.savingDays}} 天日均存 <em>{{daily(o.plan.total / Number(settings.savingDays))}}</em></span>
          <span v-else>{{o.mode==='monthly' ? settings.months+' 期 · 首期' : '今天付'}} <em>{{cash(o.plan.todayCost)}}</em></span>
          <span v-if="available!=null">{{available < o.plan.cycleCost ? '本期超出' : '本期可用'}}
            <em :class="{risk:available < o.plan.cycleCost}">{{cash(Math.abs(available-o.plan.cycleCost))}}</em>
          </span>
          <span v-else>合计 <em>{{cash(o.plan.total)}}</em></span>
        </template>
        <span v-else class="risk">点此调整参数</span>
      </button>
    </div>
    <div v-if="mode==='monthly'" class="terms">
      <label>分期月数<input v-model="settings.months" inputmode="numeric" maxlength="3" aria-label="分期月数"/></label>
      <label>总手续费（元）<input v-model="settings.fee" inputmode="decimal" maxlength="14" placeholder="默认 0.00" aria-label="总手续费"/></label>
    </div>
    <div v-if="mode==='save'" class="terms">
      <label>攒钱天数（含今天）<input v-model="settings.savingDays" inputmode="numeric" maxlength="4" aria-label="攒钱天数"/></label>
    </div>
    <div v-if="mode!=='full'" class="presets">
      <template v-if="mode==='monthly'">
        <button v-for="n in [3,6,12,24]" :key="n" :aria-pressed="Number(settings.months)===n" @click="settings.months=String(n)">{{n}} 期</button>
      </template>
      <template v-else>
        <button v-for="n in [30,60,90,180]" :key="n" :aria-pressed="Number(settings.savingDays)===n" @click="settings.savingDays=String(n)">{{n}} 天</button>
      </template>
    </div>
    <p v-if="selected?.error" class="risk" role="alert">{{selected.error}}</p>
    <template v-else-if="plan">
      <template v-if="mode==='monthly'">
        <p>与一次付清相比，今天{{plan.todayCost<=price?'少付':'多付'}} {{cash(Math.abs(price-plan.todayCost))}}，{{plan.total===price?'总价不变':'总共多付 '+cash(plan.total-price)}}。</p>
        <details>
          <summary>共付 {{cash(plan.total)}} · 首期后还需 {{cash(plan.total-plan.todayCost)}} · 查看明细</summary>
          <p>今天付首期，之后每月同日付款，遇短月取月末。不能均分时，前几期各多付 0.01 元。</p>
          <ol>
            <li v-for="(payment,i) in plan.payments" :key="payment.date">
              <span>第 {{i+1}} 期</span><time>{{payment.date}}</time><b>{{cash(payment.amount)}}</b>
            </li>
          </ol>
        </details>
      </template>
      <p v-else-if="mode==='save'">从今天开始存，预计 {{plan.payments[0].date}} 攒够 {{cash(plan.total)}} 后付清。{{plan.monthReserve ? '本月需先留出 '+cash(plan.monthReserve)+'。' : '本月即可攒够。'}}存钱不占预算，付款时才计入。</p>
      <div class="usage">
        <label>按天分摊 · 预计使用 <input v-model="settings.useDays" inputmode="numeric" maxlength="4" aria-label="预计使用天数"/> 天</label>
        <b v-if="plan.dailyUse!=null">日均约 {{daily(plan.total / Number(settings.useDays))}}</b>
        <span v-else class="risk" role="alert">请输入 1 至 3650 的整数天数。</span>
      </div>
      <small>日均成本 = 总付款额 ÷ 使用天数。调整天数不会改变实际付款和预算。</small>
    </template>
  </section>
</template>

<style scoped>
.comparison{margin-top:16px;font-variant-numeric:tabular-nums}
strong,.choices b,.terms,.usage,.usage label,.presets,li{display:flex;align-items:center;gap:7px}
strong,summary,.usage b{color:var(--theme-primary-text,var(--accent))}
.choices{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:10px;margin:10px 0}
button,input{font:inherit;color:inherit;border:1px solid var(--edge);background:var(--paper);border-radius:12px;box-sizing:border-box}
button{cursor:pointer;text-align:left;padding:12px}
button[aria-pressed=true]{border-color:var(--accent);background:color-mix(in srgb,var(--accent) 7%,var(--paper));box-shadow:inset 0 0 0 1px var(--accent)}
button[aria-pressed=true] b{color:var(--theme-primary-text,var(--accent))}
button:focus-visible,input:focus-visible,summary:focus-visible{outline:2px solid var(--accent);outline-offset:2px}
.choices span{display:flex;justify-content:space-between;gap:2px 5px;flex-wrap:wrap;margin-top:5px;color:var(--color-text-secondary);font-size:14px}
em{font-style:normal;font-weight:600;color:var(--color-text-primary)}
.choices .risk,.risk{color:var(--color-expense,#b84829)}
.terms{gap:12px;margin-top:14px}
.terms label{flex:1;max-width:280px;min-width:0;font-size:14px}
input{display:block;font-size:16px;margin-top:4px;padding:9px;width:100%;min-width:0;border-radius:9px;background:var(--color-bg-container,#fff)}
.presets{flex-wrap:wrap;margin:8px 0}
.presets button{font-size:13px;padding:5px 12px;border-radius:20px}
summary{cursor:pointer;font-weight:600;font-size:14px}
details,.usage{margin-top:12px}
ol{max-height:215px;overflow:auto;margin:8px 0;padding:0}
li{justify-content:space-between;padding:6px 2px;border-top:1px solid var(--edge);font-size:14px}
.usage{justify-content:space-between;flex-wrap:wrap;font-size:14px;border-top:1px solid var(--edge);padding-top:10px}
.usage input{width:68px;margin:0;text-align:center;padding:6px}
p,small{display:block;margin:5px 0 0;color:var(--color-text-secondary);font-size:13px}
@container(max-width:720px){
  .choices{grid-template-columns:1fr;gap:7px}
  .choices button{display:grid;grid-template-columns:1.1fr 1fr 1fr;gap:4px;align-items:center;padding:8px;font-size:14px}
  .choices b{gap:4px}
  .choices span{display:block;margin:0;font-size:12px;text-align:right}
  em{display:block;font-size:13px}
  .presets button{flex:1;padding:6px 2px;text-align:center}
}
@container(max-width:330px){.choices b{font-size:13px}.choices b svg{display:none}.choices button{grid-template-columns:60px 1fr 1fr}.usage label{gap:4px}}
</style>
