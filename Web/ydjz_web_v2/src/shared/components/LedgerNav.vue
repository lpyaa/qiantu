<script setup lang="ts">
import { ledgerTabs } from '@shared/constants/ledgerTabs'
import { tr } from '@shared/stores/preferences'
defineProps<{ compact?: boolean }>()
</script>

<template>
  <nav class="ledger-nav" :class="{ compact }" aria-label="账本">
    <router-link v-for="tab in ledgerTabs" :key="tab.path" :to="tab.path">
      <component :is="tab.icon" :size="16" />{{ tr(tab.label, tab.en) }}
    </router-link>
  </nav>
</template>

<style scoped>
.ledger-nav {
  display: flex;
  background: var(--color-bg-card);
  border-radius: 16px;
  padding: 6px;
  max-width: 540px;
  margin: 4px auto 20px;
  box-shadow: var(--theme-shadow);
}
.compact {
  position: fixed;
  inset: 0 0 auto;
  z-index: 55;
  max-width: none;
  margin: 0;
  border-radius: 0;
  padding: 8px;
}
a {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  height: 36px;
  text-decoration: none;
  color: var(--color-text-secondary);
  font-size: clamp(14px, 3.8vw, 16px);
  border-radius: 11px;
}
.router-link-active {
  color: var(--theme-primary);
  background: color-mix(in srgb, currentColor 11%, transparent);
  font-weight: 600;
}
@media(max-width:420px){.compact a{flex-direction:column;gap:1px;font-size:12px;min-width:0}}
</style>
