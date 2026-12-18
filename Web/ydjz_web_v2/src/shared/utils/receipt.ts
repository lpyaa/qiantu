import type { Flow } from '@shared/api/flow'

function escapeHtml(value: unknown): string {
  return String(value ?? '').replace(/[&<>'"]/g, char => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', "'": '&#39;', '"': '&quot;' })[char] || char)
}

export function exportFlowReceipt(flow: Flow): void {
  const sign = flow.handle === 0 ? '+' : flow.handle === 1 ? '-' : ''
  const color = flow.handle === 1 ? '#dc2626' : '#16a34a'
  const html = `<!doctype html><meta charset="utf-8"><title>账单回执</title><style>body{font-family:Arial,"Microsoft YaHei",sans-serif;max-width:520px;margin:40px auto;padding:24px;color:#1f2937}h1{font-size:22px;border-bottom:2px solid #2563eb;padding-bottom:12px}.row{display:flex;justify-content:space-between;padding:10px 0;border-bottom:1px solid #e5e7eb}.label{color:#6b7280}.money{font-size:28px;font-weight:700;color:${color}}</style><h1>钱途 账单回执</h1><div class="row"><span class="label">金额</span><strong class="money">${escapeHtml(sign + flow.money)}</strong></div><div class="row"><span class="label">日期</span><span>${escapeHtml(flow.fdate)}</span></div><div class="row"><span class="label">分类</span><span>${escapeHtml(flow.tname)}</span></div><div class="row"><span class="label">账户</span><span>${escapeHtml(flow.aname)}${flow.toAName ? ` → ${escapeHtml(flow.toAName)}` : ''}</span></div><div class="row"><span class="label">备注</span><span>${escapeHtml(flow.note || '-')}</span></div>`
  const blob = new Blob([html], { type: 'text/html;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `receipt-${flow.id}.html`
  link.click()
  URL.revokeObjectURL(url)
}
