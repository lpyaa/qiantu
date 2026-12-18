<script setup lang="ts">
import PulseHost from '@shared/components/PulseHost.vue'
import { applyPreferences, prefs } from '@shared/stores/preferences'
import '@shared/styles/preferences.css'
applyPreferences()
import en from 'element-plus/es/locale/lang/en'
import zh from 'element-plus/es/locale/lang/zh-cn'
</script>

<template>
  <el-config-provider :locale="prefs.language === 'en' ? en : zh"><router-view /><PulseHost /></el-config-provider>
</template>

<style>
body {
  margin: 0;
  font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Oxygen,
    Ubuntu, Cantarell, 'Open Sans', 'Helvetica Neue', sans-serif;
}
</style>
