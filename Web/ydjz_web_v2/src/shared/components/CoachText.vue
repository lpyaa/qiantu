<script setup lang="ts">
import {computed} from 'vue'
const props=defineProps<{text:string}>()
const blocks=computed(()=>{
  const rows:string[]=[]
  for(const line of props.text.split(/\n+/)){
    let block=''
    for(const sentence of line.trim().split(/(?<=[。！？])/)){
      if(block && block.length+sentence.length>92){rows.push(block);block=''}
      block+=sentence
    }
    if(block)rows.push(block)
  }
  return rows
})
</script>
<template>
  <div class="notes">
    <div v-for="(block,i) in blocks" :key="i">{{block}}</div>
  </div>
</template>
<style scoped>
.notes{display:grid;gap:8px;margin:8px 0;white-space:pre-wrap;line-height:1.75;overflow-wrap:anywhere}
.notes>div{padding:10px 14px;border-radius:4px 12px 12px 4px;border-left:3px solid var(--theme-primary);background:color-mix(in srgb,var(--theme-primary) 6%,transparent)}
.notes>div:nth-child(3n+2){border-color:#28ab91}
.notes>div:nth-child(3n){border-color:#e4a342}
</style>