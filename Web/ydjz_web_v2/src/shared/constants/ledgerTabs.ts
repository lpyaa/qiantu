import { LayoutDashboard, List, Upload, Wallet, BarChart3 } from 'lucide-vue-next'

export const ledgerTabs = [
  { path: '/board', icon: LayoutDashboard, label: '总览', en: 'Overview' },
  { path: '/flow', icon: List, label: '明细', en: 'Entries' },
  { path: '/budget', icon: Wallet, label: '预算', en: 'Budget' },
  { path: '/flow-import', icon: Upload, label: '导入', en: 'Import' },
  { path: '/analysis', icon: BarChart3, label: '统计', en: 'Stats' },
]
