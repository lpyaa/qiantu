<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { showToast } from 'vant'
import { typeApi, type TypeWithChildren } from '@shared/api/type'
import { categoryIcon } from '@shared/utils/category-icons'
import CategoryIconPicker from '@shared/components/CategoryIconPicker.vue'

export interface TypePickerValue { id: number; tname: string; icon?: string }
const props = defineProps<{ actionId: number | null; modelValue: TypePickerValue | null; open: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: TypePickerValue | null]; 'update:open': [value: boolean] }>()
const types = ref<TypeWithChildren[]>([])
const loading = ref(false)
const loadFailed = ref(false)
const keyword = ref('')
const activeParentId = ref<number | null>(null)
const editorOpen = ref(false)
const newName = ref('')
const newIcon = ref('🧾')
const createParent = ref<TypeWithChildren | null>(null)
const saving = ref(false)
let fetchToken = 0
const activeParent = computed(() => types.value.find(t => t.id === activeParentId.value))
const filteredTypes = computed(() => {
  const query = keyword.value.trim().toLowerCase()
  return types.value.filter(t => !query || t.tname.toLowerCase().includes(query) || t.childrenTypes?.some(c => c.tname.toLowerCase().includes(query)))
})
const children = computed(() => {
  const list = activeParent.value?.childrenTypes || []
  const query = keyword.value.trim().toLowerCase()
  if (!query || activeParent.value?.tname.toLowerCase().includes(query)) return list
  return list.filter(c => c.tname.toLowerCase().includes(query))
})
async function fetchTypes() {
  const token = ++fetchToken
  types.value = []; loadFailed.value = false
  if (!props.actionId) { loading.value = false; return }
  loading.value = true
  try {
    const result = await typeApi.getByActionId(props.actionId)
    if (token !== fetchToken) return
    types.value = result.data.data || []
  } catch {
    if (token === fetchToken) loadFailed.value = true
  } finally {
    if (token === fetchToken) loading.value = false
  }
}
function select(type: TypeWithChildren, parent?: TypeWithChildren) {
  emit('update:modelValue', { id: type.id, tname: parent ? `${parent.tname}/${type.tname}` : type.tname, icon: categoryIcon(type.tname, type.icon) })
  emit('update:open', false)
}
function chooseParent(parent: TypeWithChildren) {
  if (parent.childrenTypes?.length) activeParentId.value = parent.id
  else select(parent)
}
function openEditor(parent: TypeWithChildren | null) {
  createParent.value = parent
  newName.value = ''; newIcon.value = parent ? categoryIcon(parent.tname, parent.icon) : '🧾'
  editorOpen.value = true
}
async function saveCategory() {
  if (saving.value) return
  const name = newName.value.trim()
  if (!name || name.length > 50) { showToast('请输入1至50个字符的分类名称'); return }
  const actionId = props.actionId
  if (!actionId) { showToast('请先选择收支类型'); return }
  const parent = createParent.value
  saving.value = true
  try {
    await typeApi.add({ tname: name, icon: newIcon.value, parent: parent?.id ?? -1, actionId: parent?.action?.id ?? actionId, analysisDisable: false })
    editorOpen.value = false
    showToast('分类已添加')
    await fetchTypes()
    if (props.actionId !== actionId) return
    if (parent) activeParentId.value = parent.id
    const created = parent ? types.value.find(t => t.id === parent.id)?.childrenTypes?.find(t => t.tname === name) : types.value.find(t => t.tname === name)
    if (created) select(created, parent || undefined)
  } catch (error) {
    showToast(error instanceof Error ? error.message : '添加失败，请重试')
  } finally { saving.value = false }
}
watch(() => props.open, open => {
  if (open) { keyword.value = ''; activeParentId.value = null; fetchTypes() }
  else { editorOpen.value = false; fetchToken++ }
}, { immediate: true })
watch(() => props.actionId, () => {
  activeParentId.value = null; editorOpen.value = false
  if (props.open) fetchTypes()
  else fetchToken++
})
</script>

<template>
  <van-popup :show="open" round position="bottom" teleport="body" :style="{ height: '75%' }" @update:show="emit('update:open', $event)">
    <div class="tp-popup">
      <header class="tp-header"><div><span class="eyebrow">账单分类</span><h2>{{ activeParent ? activeParent.tname : '这笔钱用在哪里？' }}</h2></div><button aria-label="关闭分类选择" class="icon-button" @click="emit('update:open', false)"><van-icon name="cross" size="20" /></button></header>
      <div class="tp-toolbar"><button v-if="activeParent" class="back-button" @click="activeParentId = null"><van-icon name="arrow-left" />全部大类</button><van-search v-model="keyword" placeholder="搜索大类或子类" shape="round" /></div>
      <div class="tp-body">
        <div v-if="loading" class="tp-state"><van-loading size="24">加载分类…</van-loading></div>
        <van-empty v-else-if="loadFailed" image="network" description="分类加载失败"><van-button size="small" round @click="fetchTypes">重试</van-button></van-empty>
        <van-empty v-else-if="!actionId" description="请先选择收入、支出或转账" />
        <template v-else-if="activeParent">
          <button class="parent-choice" @click="select(activeParent)"><span class="parent-emoji">{{ categoryIcon(activeParent.tname, activeParent.icon) }}</span><span><b>记入“{{ activeParent.tname }}”</b><small>也可以选择下方子分类</small></span><van-icon name="arrow" /></button>
          <div class="category-grid"><button v-for="child in children" :key="child.id" class="category-tile" :class="{ selected: modelValue?.id === child.id }" @click="select(child, activeParent)"><span class="tile-icon">{{ categoryIcon(child.tname, child.icon) }}</span><span>{{ child.tname }}</span></button><button class="category-tile add-tile" @click="openEditor(activeParent)"><span class="tile-icon"><van-icon name="plus" /></span><span>添加子类</span></button></div>
        </template>
        <template v-else>
          <div class="category-grid"><button v-for="parent in filteredTypes" :key="parent.id" class="category-tile" :class="{ selected: modelValue?.id === parent.id || parent.childrenTypes?.some(c => c.id === modelValue?.id) }" @click="chooseParent(parent)"><span class="tile-icon">{{ categoryIcon(parent.tname, parent.icon) }}<van-icon v-if="parent.childrenTypes?.length" name="arrow-down" class="child-indicator" /></span><span>{{ parent.tname }}</span><small v-if="parent.childrenTypes?.length">{{ parent.childrenTypes.length }}个子类</small></button><button class="category-tile add-tile" @click="openEditor(null)"><span class="tile-icon"><van-icon name="plus" /></span><span>添加大类</span></button></div>
          <p v-if="!types.length" class="hint">还没有分类，点击“添加大类”创建你的第一个分类</p>
          <p v-else-if="!filteredTypes.length" class="hint">没有找到匹配的分类，可以新建一个</p>
        </template>
      </div>
      <footer v-if="activeParent && !loading"><button class="add-child" @click="openEditor(activeParent)"><van-icon name="plus" />在“{{ activeParent.tname }}”下添加子类</button></footer>
    </div>
  </van-popup>
  <van-popup v-model:show="editorOpen" round position="bottom" teleport="body" closeable :close-on-click-overlay="!saving" class="category-editor">
    <h2>{{ createParent ? `添加子类 · ${createParent.tname}` : '添加大类' }}</h2>
    <van-field v-model="newName" label="分类名称" maxlength="50" placeholder="例如：下午茶" clearable />
    <p class="icon-label">选择图标 <span>{{ newIcon }}</span></p>
    <CategoryIconPicker v-model="newIcon" />
    <van-button block round color="var(--theme-primary)" :loading="saving" :disabled="!newName.trim()" class="save-category" @click="saveCategory">保存并选择</van-button>
  </van-popup>
</template>

<style scoped>
.tp-popup { height: 100%; display: flex; flex-direction: column; background: var(--color-bg-card); color: var(--color-text-primary); }
button { font: inherit; color: inherit; border: 0; background: none; cursor: pointer; }
button:focus-visible { outline: 2px solid var(--theme-primary); outline-offset: 2px; }
.tp-header { display: flex; align-items: center; justify-content: space-between; padding: 22px 22px 12px; }
.eyebrow { color: #8296b9; font-size: 11px; letter-spacing: 2px; }
h2 { font-size: 19px; margin: 6px 0 0; }
.icon-button { border-radius: 50%; background: var(--color-bg-page); height: 36px; width: 36px; display: grid; place-items: center; }
.tp-toolbar { display: flex; align-items: center; padding: 0 12px; }
.tp-toolbar :deep(.van-search) { flex: 1; min-width: 0; }
.back-button { flex-shrink: 0; font-size: 12px; color: var(--theme-primary); }
.tp-body { overflow-y: auto; padding: 12px 18px 24px; flex: 1; min-height: 0; }
.tp-state { text-align: center; padding: 60px; }
.category-grid { display: grid; grid-template-columns: repeat(4,minmax(0,1fr)); gap: 22px 10px; }
.category-tile { display: flex; align-items: center; flex-direction: column; gap: 8px; min-width: 0; font-size: 13px; padding: 0; }
.category-tile > span:last-of-type { overflow-wrap: anywhere; }
.tile-icon { width: 58px; height: 58px; border-radius: 50%; background: var(--color-bg-page); border: 1.5px solid var(--color-border-light); display: grid; place-items: center; font-size: 31px; position: relative; }
.selected .tile-icon { background: var(--theme-primary-soft); border-color: var(--theme-primary); box-shadow: 0 0 0 3px var(--color-transfer-bg); }
.selected { color: var(--theme-primary); }
.category-tile small { font-size: 10px; color: var(--color-text-tertiary); margin-top: -4px; }
.child-indicator { position: absolute; bottom: -2px; right: -2px; border-radius: 50%; background: #9caac1; color: white; padding: 3px; font-size: 9px; }
.add-tile { color: #8494ac; }.add-tile .tile-icon { border-style: dashed; font-size: 22px; }
.parent-choice { padding: 15px; border-radius: 16px; background: var(--color-bg-page); margin-bottom: 24px; display: flex; gap: 12px; align-items: center; width: 100%; text-align: left; }
.parent-emoji { font-size: 30px; }.parent-choice > span:nth-child(2) { flex: 1; }.parent-choice b { font-size: 14px; }.parent-choice small { display: block; margin-top: 6px; color: var(--color-text-tertiary); font-size: 11px; }
.hint { text-align: center; font-size: 12px; color: var(--color-text-tertiary); margin-top: 30px; }
footer { padding: 12px 20px max(16px,env(safe-area-inset-bottom)); border-top: 1px solid var(--color-border-light); }
.add-child { width: 100%; color: var(--theme-primary); font-size: 13px; padding: 5px; }
.category-editor { padding: 24px 18px max(24px,env(safe-area-inset-bottom)); box-sizing: border-box; max-height: 85vh; }
.category-editor h2 { margin: 0 0 20px; padding-right: 25px; }.icon-label { font-size: 13px; padding: 0 12px; color: var(--color-text-secondary); }.icon-label span { font-size: 24px; }.save-category { margin-top: 18px; }
@media (min-width: 600px) { .category-grid { grid-template-columns: repeat(6,minmax(0,1fr)); } }
</style>
