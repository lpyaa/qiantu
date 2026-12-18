<script setup lang="ts">
import { ref, computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { showDialog, showLoadingToast, closeToast, showToast } from 'vant'
import MD5 from 'crypto-js/md5'
import { authApi } from '@shared/api/auth'
import { ApiCode } from '@shared/types'
import { useThemeStore } from '@shared/stores/theme'
import logoUrl from '@shared/assets/logo.png'

const route = useRoute()
const router = useRouter()
const themeStore = useThemeStore()

// mode 控制登录与注册表单，新用户可随时注册独立账本
// mode=0 未注册 → 注册页
// mode=1 未登录 → 登录页
const isLogin = computed(() => route.query.mode !== '0')
const title = computed(() => isLogin.value ? '欢迎回来' : '创建账户')
const subtitle = computed(() => isLogin.value ? '登录钱途，继续管理你的收支与目标。' : '注册后，你会拥有自己的独立账本。')
const buttonText = computed(() => isLogin.value ? '登录' : '注册')

const username = ref('')
const password = ref('')
const loading = ref(false)

// password autocomplete：登录用 current-password，注册用 new-password
const passwordAutocomplete = computed(() => isLogin.value ? 'current-password' : 'new-password')

// 表单验证
function validate(): string | null {
  const u = username.value.trim()
  const p = password.value.trim()

  if (u.length < 3) return '用户名长度至少3位'
  if (u.length > 10) return '用户名长度最多10位'
  if (u.includes(' ')) return '用户名不能包含空格'
  if (p.length < 6) return '密码长度至少6位'
  if (p.length > 15) return '密码长度最多15位'
  if (p.includes(' ')) return '密码不能包含空格'

  return null
}

// 提交
async function onSubmit() {
  const error = validate()
  if (error) {
    showDialog({ message: error })
    return
  }

  loading.value = true
  showLoadingToast({ message: '请稍候...', forbidClick: true })

  try {
    const hashedPassword = MD5(password.value.trim()).toString()
    const params = {
      username: username.value.trim(),
      password: hashedPassword,
    }

    const res = isLogin.value
      ? await authApi.login(params)
      : await authApi.register(params)

    if (res.data.code !== 0) {
      showDialog({
        title: isLogin.value ? '登录失败' : '注册失败',
        message: res.data.msg,
      })
      return
    }

    const account = res.data.data
    localStorage.setItem('token', account.token)
    localStorage.setItem('easyaccounts.userId', account.userId)
    localStorage.setItem('easyaccounts.username', account.username)
    localStorage.removeItem('ai_conversation_id')
    sessionStorage.removeItem('plannerScheduledPrefill')
    sessionStorage.removeItem('pendingOpenScheduledRule')
    sessionStorage.removeItem('aiLastAddedFlow')

    // 跳转（使用 replace，不让登录页留在历史记录中）
    const redirect = (route.query.redirect as string) || '/ai'
    // Reload to clear cached stores and private views from the previous account.
    window.location.replace(router.resolve(redirect.startsWith('/') && !redirect.startsWith('//') ? redirect : '/').href)
  } catch (err: any) {
    // 418：登录时用户不存在 → 引导切换到注册模式
    if (err?.code === ApiCode.NOT_REGISTERED && isLogin.value) {
      closeToast()
      showToast(err.message || '用户尚未注册，已切换到注册模式')
      router.replace({
        path: '/auth',
        query: { ...route.query, mode: '0' },
      })
      password.value = ''
      return
    }
    showDialog({
      title: '请求失败',
      message: err.message || '网络错误',
    })
  } finally {
    loading.value = false
    closeToast()
  }
}

// 忘记密码
function onForgotPassword() {
  showDialog({
    title: '忘记密码',
    message: '请联系系统管理员恢复您的账户。请勿删除认证文件，以免失去原有账本的访问权限。也可以使用其他用户名注册独立账户。',
  })
}

// 在登录和注册模式之间切换，保留原来的跳转目标
function switchMode() {
  router.replace({
    path: '/auth',
    query: {
      ...route.query,
      mode: isLogin.value ? '0' : '1',
    },
  })
  password.value = ''
}
</script>

<template>
  <van-config-provider :theme="themeStore.effectiveTheme">
    <div class="auth-page qt-mobile">
      <!-- 头部 -->
      <div class="header">
        <div class="logo-row">
          <img :src="logoUrl" alt="钱途" class="logo-img" />
          <div><strong class="app-name">钱途</strong><span>AI 个性化财务管家</span></div>
        </div>
        
      </div>

      <!-- 登录卡片 -->
      <div class="auth-card">
        <h2 class="card-title">{{ title }}</h2>
        <p class="card-subtitle">{{ subtitle }}</p>

        <van-form @submit="onSubmit">
          <van-cell-group inset class="form-group">
            <van-field
              v-model="username"
              name="username"
              autocomplete="username"
              label="用户名" label-width="4em"
              placeholder="请输入用户名"
              :rules="[{ required: true, message: '请填写用户名' }]"
              clearable
            />
            <van-field
              v-model="password"
              name="password"
              :autocomplete="passwordAutocomplete"
              label="密码" label-width="4em"
              type="password"
              placeholder="请输入密码"
              :rules="[{ required: true, message: '请填写密码' }]"
            />
          </van-cell-group>

          <div class="forgot-row" v-if="isLogin">
            <button type="button" class="forgot-link" @click="onForgotPassword">忘记密码？</button>
          </div>

          <div class="submit-row">
            <van-button
              type="primary"
              block
              round
              native-type="submit"
              :loading="loading"
              class="submit-btn"
            >
              {{ buttonText }}
            </van-button>
          </div>
        </van-form>

        <div class="auth-switch">
          <span>{{ isLogin ? '还没有账户？' : '已有账户？' }}</span>
          <button type="button" class="switch-link" @click="switchMode">
            {{ isLogin ? '去注册' : '去登录' }}
          </button>
        </div>

      </div>
    </div>
  </van-config-provider>
</template>

<style scoped src="../../shared/assets/qiantu-auth.css"></style>
