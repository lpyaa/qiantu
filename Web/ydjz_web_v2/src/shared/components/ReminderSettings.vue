<script setup lang="ts">
import { auditOpen, settings, changeHours } from '../stores/pulse'
import { autoEnabled, setAuto } from '../services/monthReview'
import { historyError, syncHistory } from '../stores/accountHistory'
</script>
<template>
<section aria-label="财务提醒设置">
  <strong>财务提醒与复盘</strong>
  <label>应用内提醒频率
    <select :value="settings.hours" @change="changeHours(Number(($event.target as HTMLSelectElement).value))">
      <option value="1">每小时最多一次</option><option value="24">每天最多一次</option>
      <option value="168">每周最多一次</option><option value="0">关闭</option>
    </select>
  </label>
  <label><input type="checkbox" :checked="autoEnabled" @change="setAuto(($event.target as HTMLInputElement).checked)">自动生成上月 AI 复盘</label>
  <small>同一账号多端同步。开启自动复盘后会向 AI 发送汇总数据。</small>
  <button @click="auditOpen=true">查看提醒历史与账单核对 ›</button>
  <button v-if="historyError" @click="syncHistory()">{{historyError}} · 重试</button>
</section>
</template>
<style scoped>
section{display:grid;gap:12px;padding:16px;border-radius:14px;background:var(--color-bg-card,#fff);margin:12px 0;color:var(--color-text-primary);font-size:15px}
label{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
small{color:var(--color-text-secondary);line-height:1.6}
select{background:transparent;color:inherit;border:1px solid var(--color-border,#ddd);padding:5px;border-radius:8px}
button{text-align:left;cursor:pointer;border:none;background:none;color:var(--theme-primary);padding:0;font:inherit}
</style>