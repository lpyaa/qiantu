import { reactive, watch } from 'vue'
import { storage } from '../utils/storage'

export const palettes = { blue: '#6f8cff', jade: '#15866c', rose: '#c45374', iris: '#8561d1', amber: '#be6b25' }
const defaults = { accent: 'blue', background: 'original', language: 'zh-CN' }
export const prefs = reactive({ ...defaults, ...storage.getJSON('appearance.v1', defaults) })
export const tr = (zh: string, en: string) => prefs.language === 'en' ? en : zh
export function applyPreferences() {
  const root = document.documentElement
  root.lang = prefs.language
  root.dataset.paper = prefs.background
  const color = palettes[prefs.accent as keyof typeof palettes] || palettes.blue
  root.style.setProperty('--accent', color)
}
watch(prefs, () => {
  applyPreferences()
  storage.setJSON('appearance.v1', prefs)
})
