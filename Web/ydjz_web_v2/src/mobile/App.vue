<script setup lang="ts">
import PulseHost from '@shared/components/PulseHost.vue'
import { applyPreferences, prefs } from '@shared/stores/preferences'
import '@shared/styles/preferences.css'
applyPreferences()
import { watchEffect } from 'vue'
import { Locale } from 'vant'
import en from 'vant/es/locale/lang/en-US'
import zh from 'vant/es/locale/lang/zh-CN'
watchEffect(() => prefs.language === 'en' ? Locale.use('en-US', en) : Locale.use('zh-CN', zh))
</script>

<template>
  <router-view /><PulseHost mobile />
</template>
