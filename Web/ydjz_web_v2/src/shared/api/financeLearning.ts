import { getRequest } from './request'
import type { ApiResponse } from '../types'

export interface FinanceNews {
  id: string
  title: string
  summary: string
  source: string
  url: string
  publishedAt: string | null
}

export interface FinanceFeed {
  articles: FinanceNews[]
  knowledgeArticles: FinanceNews[]
  sources: { name: string; status: 'ok' | 'stale' | 'unavailable'; updatedAt: string | null }[]
  checkedAt: string
}

export interface FinanceArticleDetail {
  article: FinanceNews
  blocks: { type: 'paragraph' | 'heading' | 'image'; text: string; imageUrl: string | null }[]
  fetchedAt: string
  hasUnsupportedMedia: boolean
}

export const financeLearningApi = {
  news: () => getRequest().get<ApiResponse<FinanceFeed>>('/finance-learning/news', { timeout: 12000 }),
  article: (id: string) => getRequest().get<ApiResponse<FinanceArticleDetail>>(`/finance-learning/articles/${encodeURIComponent(id)}`, { timeout: 20000 }),
  image: (id: string, index: number) => getRequest().get<Blob>(`/finance-learning/articles/${encodeURIComponent(id)}/images/${index}`, { responseType: 'blob', timeout: 20000 }),
}
