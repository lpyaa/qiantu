<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { yuan, type Spending } from '../services/chat/spending'

const { bill } = defineProps<{ bill: Spending }>()
const expanded = ref(false)
const dialog = ref<HTMLDialogElement>()
const image = ref('')
const answer = bill.answer

function printBill() {
  const paper = document.createElement('canvas')
  const height = 418 + bill.groups.length * 40
  paper.width = 900
  paper.height = height * 2
  const c = paper.getContext('2d')!
  c.scale(2,2)
  c.fillStyle = '#fffdf5'
  c.fillRect(0,0,450,height-10)
  for(let x=0;x<450;x+=18) {
    c.beginPath()
    c.moveTo(x,height-11)
    c.lineTo(x+9,height)
    c.lineTo(x+18,height-11)
    c.fill()
  }
  function label(text:string,x:number,y:number,size=17,align:CanvasTextAlign='left',color='#293b3a',width=380) {
    c.font = (size>=22?'bold ':'')+size+'px "Microsoft YaHei", sans-serif'
    c.textAlign=align
    c.fillStyle=color
    c.fillText(text,x,y,width)
  }
  function rule(y:number) {
    c.setLineDash([5,5])
    c.strokeStyle='#b7b5a7'
    c.beginPath()
    c.moveTo(30,y)
    c.lineTo(420,y)
    c.stroke()
  }
  label('E A S Y   A C C O U N T S',225,39,14,'center','#277c70')
  label('✦  '+bill.label+'小票  ✦',225,84,28,'center')
  label(bill.range,225,120,17,'center')
  label(bill.scope || '按分类汇总',225,148,15,'center','#637571')
  rule(168)
  let y=202
  for(const [name,value] of bill.groups) {
    label(name,32,y,18,'left','#293b3a',202)
    label(yuan(value),418,y,18,'right','#293b3a',170)
    y+=40
  }
  rule(y-15)
  c.fillStyle='#ffe0a5'
  c.fillRect(25,y,400,54)
  label(bill.label+' · '+bill.items.length+' 笔',35,y+35)
  label(yuan(bill.total),410,y+37,26,'right','#293b3a',238)
  label('把日子收进小票里',32,y+104,20)
  label('每一笔，都是生活的注脚。',32,y+135,15)
  c.translate(365,y+114)
  c.rotate(-0.22)
  c.setLineDash([])
  c.strokeStyle='#c86c47'
  for(const radius of [44,39]) {
    c.beginPath()
    c.arc(0,0,radius,0,Math.PI*2)
    c.stroke()
  }
  label('已记录',0,6,18,'center','#c86c47')
  image.value=paper.toDataURL('image/png')
  dialog.value?.showModal()
}
onMounted(()=>{ if(bill.print && bill.items.length) printBill() })
</script>

<template>
  <section class="summary">
    <div>{{ answer }}</div>
    <template v-if="bill.items.length">
      <button @click="expanded=!expanded">{{ expanded?'收起明细':'查看明细' }}</button>
      <button class="primary" @click="printBill">打印小票</button>
      <div v-if="expanded" class="rows">
        <div v-for="(item,i) in bill.items" :key="i">
          <span>{{ item.date }} · {{ item.name }}</span><b>{{ yuan(item.amount) }}</b>
        </div>
      </div>
    </template>
    <Teleport to="body">
      <dialog ref="dialog" aria-label="收支小票" @click.self="dialog?.close()">
        <div class="controls">
          <button @click="dialog?.close()">关闭</button>
          <a :href="image" :download="'钱途-'+bill.range+'.png'">保存图片</a>
        </div>
        <div class="printer">钱途 <i></i></div>
        <div class="slot"><img v-if="image" :src="image" alt="分类收支小票"></div>
      </dialog>
    </Teleport>
  </section>
</template>

<style scoped>
.summary {white-space:pre-line;line-height:1.65;overflow-wrap:anywhere}
button,a {display:inline-block;border:0;border-radius:20px;padding:8px 15px;margin:10px 6px 0 0;background:#e4f2ef;color:#15695f;font:500 14px sans-serif;cursor:pointer;text-decoration:none}
.primary,a {background:#176e62;color:white}
.rows {max-height:245px;overflow:auto;font-size:13px}
.rows div,.controls {display:flex;justify-content:space-between;gap:8px;padding:6px 0}
.rows b {white-space:nowrap}
dialog {border:0;border-radius:22px;width:min(430px,92vw);max-height:88dvh;padding:0 16px 22px;box-sizing:border-box;background:#dae9fa;overflow:auto}
dialog::backdrop {background:#12263599}
.controls {position:sticky;top:0;z-index:2;background:#dae9fa;padding-bottom:16px}
.printer {text-align:center;background:#395562;color:white;letter-spacing:2px;padding:12px 0 18px;border-radius:16px 16px 6px 6px;box-shadow:inset 0 -9px #203944}
.printer i {display:inline-block;width:7px;height:7px;background:#83efbd;border-radius:50%}
.slot {width:91%;margin:-6px auto 0;overflow:hidden;filter:drop-shadow(0 5px 5px #22334422)}
img {display:block;width:100%}
@media(prefers-reduced-motion:no-preference){dialog[open] img {animation:feed 1.35s steps(32)}}
@keyframes feed {from{transform:translateY(-100%)}to{transform:translateY(0)}}
</style>
