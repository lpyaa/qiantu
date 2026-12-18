import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'

const routes: RouteRecordRaw[] = [
  {
    path: '/',
    component: () => import('./layouts/HomeLayout.vue'),
    children: [
      {
        path: '',
        redirect: '/ai',
      },
      {
        path: 'ai',
        name: 'AI',
        component: () => import('./components/ai-plus/AIDrawer.vue'),
        props: { modelValue: true, fullPage: true },
        meta: { title: 'AI 财务管家' },
      },
      {
        path: 'budget',
        name: 'Budget',
        component: () => import('./views/Budget.vue'),
        meta: { title: '预算与待付' },
      },
      {
        path: 'board',
        name: 'Board',
        component: () => import('./views/Board.vue'),
        meta: { title: '总览' },
      },
      {
        path: 'category-focus',
        name: 'CategoryFocus',
        component: () => import('../shared/components/CategoryFocus.vue'),
        props: {mobile: false},
        meta: {title:'分类明细'},
      },
      {
        path: 'flow',
        name: 'Flow',
        component: () => import('./views/Flow.vue'),
        meta: { title: '明细' },
      },
      {
        path: 'flow-import',
        name: 'FlowImport',
        component: () => import('./views/FlowImport.vue'),
        meta: { title: '账单导入' },
      },
      {
        path: 'analysis',
        name: 'Analysis',
        component: () => import('./views/analysis/index.vue'),
        meta: { title: '统计' },
      },
      {
        path: 'finance-learning',
        name: 'FinanceLearning',
        component: () => import('@shared/components/finance/FinanceLearning.vue'),
        meta: { title: '理财学堂' },
      },
      {
        path: 'finance-learning/read/:externalId',
        name: 'FinanceArticleReader',
        component: () => import('@shared/components/finance/FinanceLearning.vue'),
        meta: { title: '文章阅读' },
      },
      {
        path: 'finance-learning/article/:articleId',
        name: 'FinanceLesson',
        component: () => import('@shared/components/finance/FinanceLearning.vue'),
        meta: { title: '理财知识' },
      },
      {
        path: 'decision-square',
        name: 'DecisionSquare',
        component: () => import('./views/DecisionSquare.vue'),
        meta: { title: '决策广场' },
      },
      {
        path: 'financial-health',
        name: 'FinancialHealth',
        component: () => import('../mobile/views/FinancialHealth.vue'),
        meta: { title: '财务健康' },
      },
      {
        path: 'planner',
        name: 'Planner',
        component: () => import('../mobile/views/Planner.vue'),
        meta: { title: '财务规划中心' },
      },
      {
        path: 'setting',
        name: 'Setting',
        component: () => import('./views/settings/index.vue'),
        meta: { title: '设置' },
      },
    ],
  },
  {
    path: '/setting/scheduled-flow/add',
    name: 'SettingScheduledFlowAdd',
    component: () => import('./views/ScheduledFlowRedirect.vue'),
    meta: { title: '新建定时记账' },
  },
  {
    path: '/auth',
    name: 'Auth',
    component: () => import('./views/Auth.vue'),
    meta: { title: '登录' },
  },
  {
    path: '/api-test',
    name: 'ApiTest',
    component: () => import('./views/ApiTest.vue'),
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

export default router
