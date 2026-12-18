<script setup lang="ts">
import { profile } from '../stores/profile'
defineProps<{ image?: string; name?: string }>()
</script>
<template>
  <span class="user-face">
    <img v-if="image ?? profile?.avatar" :src="image ?? profile?.avatar" alt="" />
    <template v-else>{{ Array.from(name || profile?.nickname || 'EA')[0] }}</template>
  </span>
</template>
<style scoped>
.user-face { display:inline-grid; place-items:center; flex:none; overflow:hidden; border-radius:50%; width:36px; height:36px; background:var(--theme-primary); color:white; font-weight:600; }
img { width:100%; height:100%; object-fit:cover; }
</style>
