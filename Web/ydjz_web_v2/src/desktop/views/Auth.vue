<script setup lang="ts">
import { ref, computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, ElLoading } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import MD5 from 'crypto-js/md5'
import { authApi } from '@shared/api/auth'
import { ApiCode } from '@shared/types'
import logoUrl from '@shared/assets/logo.png'

const route = useRoute()
const router = useRouter()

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
    ElMessage.warning(error)
    return
  }

  loading.value = true
  const loadingInstance = ElLoading.service({
    fullscreen: true,
    text: '请稍候...',
    background: 'rgba(0, 0, 0, 0.5)'
  })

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
      ElMessageBox.alert(res.data.msg, isLogin.value ? '登录失败' : '注册失败', {
        type: 'error'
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

    ElMessage.success(isLogin.value ? '登录成功' : '注册成功')

    // 跳转（使用 replace，不让登录页留在历史记录中）
    const redirect = (route.query.redirect as string) || '/'
    // Reload to clear cached stores and private views from the previous account.
    window.location.replace(router.resolve(redirect.startsWith('/') && !redirect.startsWith('//') ? redirect : '/').href)
  } catch (err: any) {
    // 418：登录时用户不存在 → 引导切换到注册模式
    if (err?.code === ApiCode.NOT_REGISTERED && isLogin.value) {
      ElMessage.warning(err.message || '用户尚未注册，已切换到注册模式')
      // 切到注册模式（保留 redirect query 等其它参数）
      router.replace({
        path: '/auth',
        query: { ...route.query, mode: '0' },
      })
      // 清空密码，引导用户重新设置（用户名保留）
      password.value = ''
      return
    }
    ElMessageBox.alert(err.message || '网络错误', '请求失败', {
      type: 'error'
    })
  } finally {
    loading.value = false
    loadingInstance.close()
  }
}

// 忘记密码
function onForgotPassword() {
  ElMessageBox.alert(
    '请联系系统管理员恢复您的账户。请勿删除认证文件，以免失去原有账本的访问权限。也可以使用其他用户名注册独立账户。',
    '忘记密码',
    { type: 'info' }
  )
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

// password 输入框 autocomplete：登录用 current-password，注册用 new-password
// 这样浏览器密码管理器才能正确识别表单语义（避免注册时误填旧密码）
const passwordAutocomplete = computed(() => isLogin.value ? 'current-password' : 'new-password')
</script>

<template>
  <div class="auth-page">
    <!-- 内容区域 -->
    <div class="auth-content">
      <!-- 左侧品牌区 -->
      <div class="brand-section">
        <div class="brand-inner">
          <div class="logo-row">
            <img :src="logoUrl" alt="钱途" class="logo-img" />
            <div><strong class="app-name">钱途</strong><span>AI 个性化财务管家</span></div>
          </div>
          
        </div>
      </div>

      <!-- 右侧登录卡片 -->
      <div class="auth-card">
        <h2 class="card-title">{{ title }}</h2>
        <p class="card-subtitle">{{ subtitle }}</p>

        <el-form label-position="top" class="auth-form" @submit.prevent="onSubmit">
          <el-form-item label="用户名" label-position="top">
            <el-input
              v-model="username"
              name="username"
              autocomplete="username"
              placeholder="请输入用户名"
              size="large"
              clearable
              :prefix-icon="User"
            />
          </el-form-item>

          <el-form-item label="密码" label-position="top">
            <el-input
              v-model="password"
              type="password"
              name="password"
              :autocomplete="passwordAutocomplete"
              placeholder="请输入密码"
              size="large"
              show-password
              :prefix-icon="Lock"
            />
          </el-form-item>

          <div class="forgot-row" v-if="isLogin">
            <el-link type="primary" :underline="false" @click="onForgotPassword">
              忘记密码？
            </el-link>
          </div>

          <el-form-item class="submit-item">
            <el-button
              type="primary"
              size="large"
              native-type="submit"
              :loading="loading"
              class="submit-btn"
            >
              {{ buttonText }}
            </el-button>
          </el-form-item>
        </el-form>

        <div class="auth-switch">
          <span>{{ isLogin ? '还没有账户？' : '已有账户？' }}</span>
          <el-link type="primary" :underline="false" @click="switchMode">
            {{ isLogin ? '去注册' : '去登录' }}
          </el-link>
        </div>
      </div>
    </div>

  </div>
</template>

<style scoped src="../../shared/assets/qiantu-auth.css"></style>
