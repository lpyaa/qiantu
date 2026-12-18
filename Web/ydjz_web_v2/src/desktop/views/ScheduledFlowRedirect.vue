<script setup lang="ts">
import { onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'

const route = useRoute()
const router = useRouter()

onMounted(() => {
  const prefill = {
    name: String(route.query.name || ''),
    amount: String(route.query.amount || ''),
    note: String(route.query.note || ''),
  }
  sessionStorage.setItem('plannerScheduledPrefill', JSON.stringify(prefill))
  router.replace('/setting?openScheduledCreate=1')
})
</script>

<template><div></div></template>
