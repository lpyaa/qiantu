<script setup lang="ts">
import {syncHistory} from '../stores/accountHistory'
import {computed} from 'vue'
import {archives} from '../stores/planning'
import {autoStatus} from '../services/monthReview'
import {shift} from '../utils/audit'
import {month,active,unread,settings,auditOpen,checked} from '../stores/pulse'
defineProps<{compact?:boolean}>()
const last=computed(()=>archives.value.find(a=>a.month===shift(month.value,-1)))
</script>
<template>
<button class="pulse-link" @click="auditOpen=true">
  <strong>财务提醒与账单核对</strong><span>{{!settings.hours?'主动提醒已关闭':checked?unread.length+' 项未读 · '+active.length+' 项待核对':'开始检查'}} ›</span>
  <small v-if="!compact&&settings.hours&&unread.length">{{unread[0].title}} · {{unread[0].detail}}</small>
</button>
<button v-if="compact&&unread.length" class="read-finance" @click="syncHistory({seen:unread.slice(0,200).map(i=>i.key)})">标记财务提醒已读（{{Math.min(200,unread.length)}}）</button>
<details v-if="last" class="pulse-link" style="display:block">
  <summary>{{last.month}} 月度复盘已归档 · 查看报告</summary>
  <div style="white-space:pre-wrap;line-height:1.7">{{last.answer}}</div>
</details>
<small v-else-if="autoStatus">{{autoStatus}}</small>
</template>
<style scoped>
.read-finance{border:none;background:none;color:var(--theme-primary);cursor:pointer;padding:6px 0}
.pulse-link{display:flex;flex-wrap:wrap;align-items:center;gap:6px 10px;width:100%;text-align:left;border:1px solid var(--color-border,#ddd);background:var(--theme-primary-soft,#eef3ff);border-radius:13px;padding:12px 14px;margin:8px 0;font:inherit;font-size:15px;color:var(--theme-primary-text,#3654ae);cursor:pointer;overflow-wrap:anywhere}
span{margin-left:auto;font-size:14px}small{width:100%;line-height:1.6;color:var(--color-text-primary,#24354c)}
</style>