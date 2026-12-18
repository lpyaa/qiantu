<script setup lang="ts">
import { categoryIcons } from '@shared/utils/category-icons'
defineProps<{ modelValue: string }>()
defineEmits<{ 'update:modelValue': [value: string] }>()
</script>

<template>
  <div class="icon-grid" aria-label="分类图标" role="group">
    <button v-for="icon in categoryIcons" :key="icon" type="button" :class="{ selected: modelValue === icon }" :aria-label="`图标 ${icon}`" :aria-pressed="modelValue === icon" @click="$emit('update:modelValue', icon)">{{ icon }}</button>
  </div>
</template>

<style scoped>
.icon-grid { display: grid; grid-template-columns: repeat(7,minmax(0,1fr)); gap: 7px; max-height: 235px; overflow-y: auto; padding: 5px; }
button { font-size: 26px; padding: 7px 0; border: 2px solid transparent; border-radius: 13px; background: var(--color-bg-page); cursor: pointer; }
button.selected { border-color: var(--theme-primary); background: var(--theme-primary-soft); }
button:focus-visible { outline: 2px solid var(--theme-primary); }
</style>
