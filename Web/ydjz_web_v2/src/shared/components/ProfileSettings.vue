<script setup lang="ts">
import { ref } from 'vue'
import { ChevronDown, Pencil, Camera, Check } from 'lucide-vue-next'
import { profile, loadProfile, saveProfile, profileError, type Profile } from '../stores/profile'
import { palettes, prefs, tr } from '../stores/preferences'
import { useThemeStore } from '../stores/theme'
import ProfileAvatar from './ProfileAvatar.vue'

const theme = useThemeStore()
const username = localStorage.getItem('easyaccounts.username')
const draft = ref<Profile>()
const busy = ref(false)
const message = ref('')
const picker = ref<HTMLInputElement>()
const colors = { blue: ['海蓝','Blue'], jade: ['松绿','Jade'], rose: ['玫瑰','Rose'], iris: ['鸢尾','Iris'], amber: ['琥珀','Amber'] }
function retry() { loadProfile().catch(() => {}) }
retry()
async function upload() {
  const file = picker.value?.files?.[0]
  if (!file || !draft.value) return
  picker.value!.value = ''
  message.value = ''
  busy.value = true
  try {
    if (!['image/jpeg','image/png','image/webp'].includes(file.type) || file.size > 5 * 1024 * 1024) throw Error()
    const bitmap = await createImageBitmap(file)
    const side = Math.min(bitmap.width, bitmap.height)
    const canvas = document.createElement('canvas')
    canvas.width = canvas.height = 192
    const ctx = canvas.getContext('2d')!
    ctx.fillStyle = '#fff'
    ctx.fillRect(0,0,192,192)
    ctx.drawImage(bitmap,(bitmap.width-side)/2,(bitmap.height-side)/2,side,side,0,0,192,192)
    bitmap.close()
    draft.value.avatar = canvas.toDataURL('image/jpeg', .82)
  } catch { message.value = tr('请选择 5 MB 以内的 JPG、PNG 或 WebP 图片','Choose a JPG, PNG or WebP up to 5 MB') }
  finally { busy.value = false }
}
async function save() {
  if (!draft.value || !draft.value.nickname.trim()) return
  busy.value = true
  try {
    await saveProfile(draft.value)
    draft.value = undefined
    message.value = tr('资料已保存','Profile saved')
  } catch { message.value = tr('保存失败，请重试','Could not save. Try again.') }
  finally { busy.value = false }
}
</script>

<template>
  <section class="profile-box">
    <div v-if="profile" class="identity">
      <ProfileAvatar class="large" :image="draft?.avatar" :name="draft?.nickname" />
      <div class="copy"><strong>{{ profile.nickname }}</strong><small>{{ tr('登录账号','Account') }} · {{ username }}</small></div>
      <button v-if="!draft" @click="draft = { ...profile }; message = ''"><Pencil :size="14" />{{ tr('编辑资料','Edit') }}</button>
      <button v-else :disabled="busy" @click="picker?.click()"><Camera :size="16" />{{ tr('换头像','Photo') }}</button>
    </div>
    <button v-else-if="profileError" @click="retry">{{ tr('个人资料加载失败，点击重试','Profile unavailable. Retry') }}</button>
    <span v-else>{{ tr('正在加载资料…','Loading profile…') }}</span>
    <form v-if="draft" @submit.prevent="save">
      <input hidden ref="picker" type="file" accept="image/jpeg,image/png,image/webp" @change="upload" />
      <button v-if="draft.avatar" type="button" :disabled="busy" @click="draft.avatar = ''">{{ tr('移除头像','Remove photo') }}</button>
      <label>{{ tr('昵称','Nickname') }}<input required v-model="draft.nickname" maxlength="24" /></label>
      <small>{{ tr('广场展示昵称和头像。下方两项仅自己可见。','Your name and photo appear in the square. The next two fields are private.') }}</small>
      <label>{{ tr('个人简介','About me') }}<input v-model="draft.bio" maxlength="100" /></label>
      <label>{{ tr('记账目标','Money goal') }}<input v-model="draft.goal" maxlength="80" :placeholder="tr('例如，每月存下 1000 元','For example, save ¥1,000 a month')" /></label>
      <div class="actions">
        <button type="button" :disabled="busy" @click="draft = undefined; message = ''">{{ tr('取消','Cancel') }}</button>
        <button class="save" :disabled="busy || !draft.nickname.trim()">{{ tr('保存','Save') }}</button>
      </div>
    </form>
    <template v-else-if="profile">
      <p v-if="profile.bio">{{ profile.bio }}</p>
      <p v-if="profile.goal">{{ tr('记账目标','Goal') }} · {{ profile.goal }}</p>
    </template>
    <small role="status">{{ message }}</small>
    <details>
      <summary>{{ tr('主题、背景与语言','Appearance & language') }}<ChevronDown :size="18" /></summary>
      <label>{{ tr('显示模式','Mode') }}
        <select v-model="theme.mode" @change="theme.set(theme.mode)">
          <option value="system">{{ tr('跟随系统','System') }}</option>
          <option value="light">{{ tr('浅色','Light') }}</option>
          <option value="dark">{{ tr('深色','Dark') }}</option>
        </select>
      </label>
      <div class="swatches">
        <span>{{ tr('主题色','Accent') }}</span>
        <button v-for="(color,key) in palettes" :key="key" :style="{ background: color }"
          :aria-label="tr(colors[key][0], colors[key][1])" :aria-pressed="prefs.accent === key" @click="prefs.accent = key">
          <Check v-if="prefs.accent === key" :size="18" />
        </button>
      </div>
      <label>{{ tr('页面背景','Background') }}
        <select v-model="prefs.background">
          <option value="original">{{ tr('默认','Original') }}</option>
          <option value="plain">{{ tr('纯色','Plain') }}</option>
          <option value="mist">{{ tr('柔光渐变','Soft glow') }}</option>
          <option value="grid">{{ tr('方格纸','Graph paper') }}</option>
          <option value="dots">{{ tr('点阵','Dots') }}</option>
        </select>
      </label>
      <label>{{ tr('界面语言','Language') }}
        <select v-model="prefs.language"><option value="zh-CN">简体中文</option><option value="en">English</option></select>
      </label>
      <small>{{ tr('外观与语言保存在本设备。英文版部分页面仍显示中文。','Preferences are saved on this device. Some pages remain in Chinese.') }}</small>
    </details>
  </section>
</template>

<style scoped>
.profile-box { margin-bottom:24px; padding:20px; border-radius:18px; background:var(--color-bg-card); color:var(--color-text-primary); box-shadow:var(--theme-shadow); font-size:14px; }
.identity, .actions, summary, .swatches, label, button { display:flex; align-items:center; gap:10px; }
.copy, .swatches span { flex:1; min-width:0; }
.large { width:58px; height:58px; font-size:23px; }
strong { font-size:18px; }
small, p, strong { display:block; overflow-wrap:anywhere; }
small, p { margin:5px 0 0; color:var(--color-text-secondary); line-height:1.6; }
small:empty { display:none; }
details { margin-top:16px; border-top:1px solid var(--color-border); }
summary { padding-top:16px; cursor:pointer; list-style:none; font-weight:600; }

details[open] summary svg { transform:rotate(180deg); }
summary, label { justify-content:space-between; }
label, .swatches, form, .actions { margin-top:14px; }
button, input, select { background:var(--color-bg-page); border-radius:10px; border:1px solid var(--color-border); padding:9px 12px; color:inherit; font:inherit; }
button, select { cursor:pointer; }
input:not([hidden]) { width:65%; min-width:0; }
button { border:none; background:var(--color-transfer-bg); color:var(--color-transfer); flex:none; gap:5px; }
.actions { justify-content:flex-end; }
.save, .swatches button { background:var(--theme-primary); color:white; }
button:disabled { opacity:.5; }
.swatches button { height:30px; width:30px; padding:0; border-radius:50%; justify-content:center; }
@media(max-width:600px) {
  .profile-box { margin:0 16px 16px; padding:16px; }
  .swatches { gap:6px; flex-wrap:wrap; }
  .large { width:46px; height:46px; }
  .identity button { padding:8px; }
}
</style>
