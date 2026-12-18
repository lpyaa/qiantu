<script setup lang="ts">
import {financialUnread} from '@shared/stores/pulse'
import { tr } from '@shared/stores/preferences'
import { loadProfile, profile } from '@shared/stores/profile'
import ProfileAvatar from '@shared/components/ProfileAvatar.vue'
loadProfile().catch(() => {})
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Sparkles, Wallet, Settings, Bell, UsersRound, BookOpen } from 'lucide-vue-next'
import logoUrl from '@shared/assets/logo.png'
import NotificationCenter from '@desktop/components/NotificationCenter.vue'
import { noticeApi } from '@shared/api/notice'
import { isHandledError } from '@shared/api/request'

import LedgerNav from '@shared/components/LedgerNav.vue'
import { ledgerTabs } from '@shared/constants/ledgerTabs'

const route = useRoute()
const inLedger = computed(() => ledgerTabs.some(tab => tab.path === route.path))
const router = useRouter()

// 通知中心
const notificationOpen = ref(false)
const noticeCount = ref(0)
const unreadCount = computed(()=>noticeCount.value+financialUnread.value)
const unreadDisplay = computed(() => (unreadCount.value > 99 ? '99+' : String(unreadCount.value)))

/** 通知点击跳转对应规则：关抽屉，跳到设置页并触发打开规则编辑
 *  - 在别的路由：sessionStorage 埋值 + 跳 /setting，settings 页 onMounted 读
 *  - 已在 /setting：dispatch 全局自定义事件，settings 页运行时监听
 */
function onNotificationNavigate(payload: { ruleId: number }) {
  notificationOpen.value = false
  const ruleIdStr = String(payload.ruleId)
  if (route.path.startsWith('/setting')) {
    window.dispatchEvent(
      new CustomEvent('open-scheduled-rule', { detail: { ruleId: payload.ruleId } })
    )
  } else {
    sessionStorage.setItem('pendingOpenScheduledRule', ruleIdStr)
    router.push('/setting')
  }
}

async function loadUnreadCount() {
  try {
    const res = await noticeApi.list({ isRead: false })
    noticeCount.value = (res.data.data ?? []).length
  } catch (err) {
    if (!isHandledError(err)) {
      // 静默：顶栏徽章不打扰用户
      noticeCount.value = 0
    }
  }
}

// 滚动状态
const isScrolled = ref(false)

function handleScroll() {
  isScrolled.value = window.scrollY > 20
}

onMounted(() => {
  window.addEventListener('scroll', handleScroll, { passive: true })
  handleScroll()
  loadUnreadCount()
})

onUnmounted(() => {
  window.removeEventListener('scroll', handleScroll)
})

// Tab 配置
const tabs = [
  { path: '/ai', icon: Sparkles, label: '管家', en: 'Assistant' },
  { path: '/board', icon: Wallet, label: '账本', en: 'Ledger' },
  { path: '/decision-square', icon: UsersRound, label: '决策广场', en: 'Square' },
  { path: '/finance-learning', icon: BookOpen, label: '学堂', en: 'Learn' },
  { path: '/setting', icon: Settings, label: '设置', en: 'Me' },
]

// 当前激活的 tab 索引
const activeIndex = computed(() => {
  if (inLedger.value) return tabs.findIndex(tab => tab.path === '/board')
  const idx = tabs.findIndex(tab => route.path === tab.path || route.path.startsWith(tab.path + '/'))
  return idx >= 0 ? idx : 0
})

// 滑块位置样式（横向）
const sliderStyle = computed(() => ({
  transform: `translateX(${activeIndex.value * 100}%)`,
  width: `${100 / tabs.length}%`,
}))
</script>

<template>
  <div class="home-layout" :class="{ 'manager-home': route.path === '/ai' }">
    <!-- 顶部导航栏 -->
    <header class="top-header" :class="{ 'is-scrolled': isScrolled }">
      <div class="header-inner">
        <!-- 左侧 Logo -->
        <div class="header-left">
          <img :src="logoUrl" alt="钱途" class="logo-img" />
          <span class="app-name">钱途</span>
        </div>

        <!-- 中间导航 -->
        <nav class="header-nav">
          <div class="floating-nav">
            <!-- 滑块 -->
            <div class="slider-track">
              <div class="slider" :style="sliderStyle"></div>
            </div>
            <!-- Nav 项 -->
            <router-link
              v-for="(tab, index) in tabs"
              :key="tab.path"
              :to="tab.path"
              class="nav-item"
              :class="{ active: activeIndex === index }"
            >
              <component :is="tab.icon" :size="18" class="nav-icon" />
              <span class="nav-label">{{ tr(tab.label, tab.en) }}</span>
            </router-link>
          </div>
        </nav>

        <!-- 右侧：通知铃铛 -->
        <div class="header-right">
          <router-link v-if="profile" to="/setting" :title="profile.nickname" style="margin-right:10px;text-decoration:none"><ProfileAvatar /></router-link>
          <button
            class="bell-btn"
            type="button"
            title="消息通知"
            @click="notificationOpen = true"
          >
            <Bell :size="20" :stroke-width="1.75" />
            <span v-if="unreadCount > 0" class="bell-badge">{{ unreadDisplay }}</span>
          </button>
        </div>
      </div>
    </header>

    <!-- 内容容器 -->
    <div class="content-wrapper">
      <!-- 主内容区 -->
      <main class="main-content">
        <LedgerNav v-if="inLedger" />
        <router-view v-slot="{ Component }">
          <keep-alive>
            <component :is="Component" />
          </keep-alive>
        </router-view>
      </main>

    </div>

    <!-- 通知中心 -->
    <NotificationCenter
      v-model:visible="notificationOpen"
      @changed="loadUnreadCount"
      @navigate="onNotificationNavigate"
    />
  </div>
</template>

<style scoped>
.home-layout {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  position: relative;
  overflow-x: hidden;
}

.manager-home {
  overflow-x: clip;
}

.home-layout .floating-nav,
.home-layout .bell-btn {
  background: var(--color-bg-card);
  border-color: var(--color-border-light);
  box-shadow: var(--theme-shadow);
}
.home-layout .top-header.is-scrolled {
  background: color-mix(in srgb, var(--color-bg-card) 93%, transparent);
}
.manager-home .main-content {
  max-width: 1160px;
  min-width: 0;
  box-sizing: border-box;
  padding-inline: 32px;
  padding-bottom: 16px;
}


/* 顶部导航栏 */
.top-header {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  z-index: 100;
  padding: 16px 32px;
  transition: background 0.3s, backdrop-filter 0.3s, box-shadow 0.3s;
}

.top-header.is-scrolled {
  background: rgba(255, 255, 255, 0.75);
  backdrop-filter: blur(20px);
  -webkit-backdrop-filter: blur(20px);
  box-shadow: 0 2px 16px rgba(0, 0, 0, 0.06);
}

.header-inner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  max-width: 1280px;
  margin: 0 auto;
}

/* 左侧 Logo */
.header-left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 180px; /* 与右侧对称，保持胶囊居中 */
}

.logo-img {
  border-radius: 23%;
  width: 36px;
  height: 36px;
}

.app-name {
  font-size: 20px;
  font-weight: 600;
  color: var(--color-text-primary);
}

/* 中间导航 */
.header-nav {
  flex: 1;
  display: flex;
  justify-content: center;
  min-width: 0;
}

/* 右侧：通知铃铛 */
.header-right {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  min-width: 52px;
}

.bell-btn {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  background: rgba(255, 255, 255, 0.65);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
  border: 1px solid rgba(255, 255, 255, 0.5);
  border-radius: 50%;
  color: var(--color-text-secondary);
  cursor: pointer;
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.05);
  transition: all 0.2s;
  padding: 0;
}

.bell-btn:hover {
  color: var(--color-transfer);
  transform: translateY(-1px);
  box-shadow: 0 4px 14px rgba(0, 0, 0, 0.08);
}

.bell-btn:active {
  transform: translateY(0);
}

.bell-badge {
  position: absolute;
  top: -4px;
  right: -4px;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  background: var(--color-expense);
  color: #fff;
  border-radius: 9px;
  font-size: 11px;
  font-weight: 600;
  line-height: 18px;
  text-align: center;
  box-shadow: 0 0 0 2px var(--color-bg-card, #fff);
  font-variant-numeric: tabular-nums;
}

.floating-nav {
  position: relative;
  display: flex;
  align-items: center;
  width: min(740px, 100%);
  max-width: 100%;
  box-sizing: border-box;
  height: 48px;
  padding: 0 6px;
  border-radius: 24px;

  /* 毛玻璃效果 */
  background: rgba(255, 255, 255, 0.65);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
  box-shadow: 0 2px 16px rgba(0, 0, 0, 0.06);
  border: 1px solid rgba(255, 255, 255, 0.5);
}

/* 滑块轨道 */
.slider-track {
  position: absolute;
  top: 6px;
  bottom: 6px;
  left: 6px;
  right: 6px;
  pointer-events: none;
}

/* 滑块 */
.slider {
  width: 20%;
  height: 100%;
  background: var(--color-transfer);
  border-radius: 18px;
  transition: transform 0.3s cubic-bezier(0.4, 0, 0.2, 1);
}

/* 导航项 */
.nav-item {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  flex: 1 1 0;
  min-width: 0;
  padding: 0 8px;
  height: 36px;
  text-decoration: none;
  color: var(--color-text-tertiary);
  transition: color 0.2s ease;
  white-space: nowrap;
}

.nav-item.active {
  color: #ffffff;
}

.nav-item:hover:not(.active) {
  color: var(--color-text-primary);
}

.nav-label {
  font-size: 16px;
  font-weight: 500;
}

/* 内容容器 */
.content-wrapper {
  display: flex;
  flex: 1;
  padding-top: 80px;
  transition: padding-right 0.3s ease;
}

/* 主内容区 */
.main-content {
  flex: 1;
  box-sizing: border-box;
  min-width: 0;
  padding: 0 32px 32px;
  position: relative;
  max-width: 1280px;
  margin: 0 auto;
  width: 100%;
}
</style>

<!-- 暗色模式样式 -->
<style>
html.dark .top-header.is-scrolled {
  background: rgba(20, 20, 20, 0.75);
  box-shadow: 0 2px 16px rgba(0, 0, 0, 0.3);
}

html.dark .floating-nav {
  background: rgba(40, 40, 40, 0.6);
  border: 1px solid rgba(255, 255, 255, 0.1);
  box-shadow: 0 2px 16px rgba(0, 0, 0, 0.3);
}

html.dark .slider {
  background: rgba(116, 192, 252, 0.25);
}

html.dark .nav-item.active {
  color: var(--color-transfer);
}


html.dark .bell-btn {
  background: rgba(40, 40, 40, 0.6);
  border: 1px solid rgba(255, 255, 255, 0.1);
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.3);
}

html.dark .bell-btn:hover {
  background: rgba(50, 50, 50, 0.8);
}

html.dark .bell-badge {
  box-shadow: 0 0 0 2px #1a1a1a;
}
</style>
