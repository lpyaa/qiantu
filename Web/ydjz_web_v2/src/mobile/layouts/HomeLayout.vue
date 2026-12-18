<script setup lang="ts">
import { tr } from '@shared/stores/preferences'
import { loadProfile, profile } from '@shared/stores/profile'
import ProfileAvatar from '@shared/components/ProfileAvatar.vue'
loadProfile().catch(() => {})
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { useThemeStore } from '@shared/stores/theme'
import { Wallet, Settings, Sparkles, UsersRound, BookOpen } from 'lucide-vue-next'

import LedgerNav from '@shared/components/LedgerNav.vue'
import { ledgerTabs } from '@shared/constants/ledgerTabs'

const route = useRoute()
const inLedger = computed(() => ledgerTabs.some(tab => tab.path === route.path))
const themeStore = useThemeStore()

// Vant 主题：'light' | 'dark'
const vantTheme = computed(() => themeStore.effectiveTheme)

// Tab 配置（icon 用 Lucide 双端统一）
const tabs = [
  { path: '/ai', icon: Sparkles, label: '管家', en: 'Assistant' },
  { path: '/board', icon: Wallet, label: '账本', en: 'Ledger' },
  { path: '/decision-square', icon: UsersRound, label: '广场', en: 'Square' },
  { path: '/finance-learning', icon: BookOpen, label: '学堂', en: 'Learn' },
  { path: '/setting', icon: Settings, label: '设置', en: 'Me' },
]

// 当前激活的 tab 索引
const activeIndex = computed(() => {
  if (inLedger.value) return tabs.findIndex(tab => tab.path === '/board')
  const idx = tabs.findIndex(tab => route.path.startsWith(tab.path))
  return idx >= 0 ? idx : 0
})

// 滑块位置样式
const sliderStyle = computed(() => ({
  transform: `translateX(${activeIndex.value * 100}%)`,
  width: `${100 / tabs.length}%`,
}))
</script>

<template>
  <van-config-provider :theme="vantTheme">
    <div class="home-layout">
      <LedgerNav v-if="inLedger" compact />
      <router-view v-slot="{ Component }">
        <keep-alive>
          <component :is="Component" :class="route.path === '/ai' ? 'assistant-content' : 'page-content'"  />
        </keep-alive>
      </router-view>


      <!-- 浮动 Tabbar 容器 -->
      <div class="tabbar-wrapper">
        <div class="floating-tabbar">
          <!-- 滑块背景 -->
          <div class="slider-track">
            <div class="slider" :style="sliderStyle"></div>
          </div>
          <!-- Tab 项 -->
          <router-link
            v-for="(tab, index) in tabs"
            :key="tab.path"
            :to="tab.path"
            class="tab-item"
            :class="{ active: activeIndex === index }"
          >
            <ProfileAvatar v-if="tab.path === '/setting' && profile" style="width:21px;height:21px;font-size:12px" />
            <component v-else :is="tab.icon" :size="20" :stroke-width="1.75" class="tab-icon" />
            <span class="tab-label">{{ tr(tab.label, tab.en) }}</span>
          </router-link>
        </div>
      </div>
    </div>
  </van-config-provider>
</template>

<style scoped>
.home-layout {
  min-height: 100vh;
  background: transparent; /* 透明，使用 body 背景 */
  position: relative;
  /* 确保内容可以滚动到 tabbar 下方 */
  overflow-x: hidden;
}


.assistant-content { position: relative; z-index: 1; }

.page-content {
  padding-bottom: 100px;
  position: relative;
  z-index: 1;
}

.tabbar-wrapper {
  position: fixed;
  bottom: 0;
  left: 0;
  right: 0;
  padding: 16px 24px calc(20px + env(safe-area-inset-bottom));
  pointer-events: none;
  z-index: 10; /* 降低层级，让弹窗能覆盖 */
}

/* 自定义 Tabbar 样式 */
.floating-tabbar {
  position: relative;
  display: flex;
  align-items: center;
  height: 56px;
  padding: 0 8px;
}

/* 滑块轨道 */
.slider-track {
  position: absolute;
  top: 6px;
  bottom: 6px;
  left: 8px;
  right: 8px;
  pointer-events: none;
}

/* 滑块 */
.slider {
  width: calc(100% / 4);
  height: 100%;
  background: var(--color-transfer);
  border-radius: 14px;
  transition: transform 0.3s cubic-bezier(0.4, 0, 0.2, 1);
}

/* Tab 项 */
.tab-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  text-decoration: none;
  color: var(--color-text-tertiary);
  transition: color 0.2s ease;
  position: relative;
  z-index: 1;
}

.tab-item.active {
  color: #ffffff;
}

.tab-label {
  font-size: 12px;
  font-weight: 500;
}
</style>

<!-- 非 scoped 样式用于主题切换 -->
<style>
.floating-tabbar {
  pointer-events: auto;
  border-radius: 20px;
  overflow: hidden;

  /* 亮色模式 - 轻度毛玻璃 */
  background: color-mix(in srgb, var(--color-bg-card) 94%, transparent);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
  box-shadow: var(--theme-shadow);
  border: 1px solid var(--color-border-light);
}

/* 暗色模式 */
html.dark .floating-tabbar {
  background: rgba(40, 40, 40, 0.6);
  border: 1px solid rgba(255, 255, 255, 0.1);
  box-shadow: 0 2px 16px rgba(0, 0, 0, 0.3);
}

html.dark .slider {
  background: rgba(116, 192, 252, 0.25);
}

html.dark .tab-item.active {
  color: var(--color-transfer);
}
</style>
