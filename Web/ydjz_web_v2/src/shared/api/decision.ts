import { getRequest } from './request'
import type { ApiResponse } from '../types'
export type DecisionType = 'APPROVAL' | 'POLL'
export type DecisionRule = 'SINGLE' | 'TIME' | 'QUOTA'
export interface DecisionOption { label: string; price: number | null }
export interface DecisionInput {
  title: string; item: string; type: DecisionType; reason: string; alternative: string
  price: number | null; currency: string; tags: string[]; images: string[]
  options: DecisionOption[]; rule: DecisionRule; hours: number; quota: number; draft: boolean
}
export interface DecisionPost extends DecisionInput {
  id: string; author: string; mine: boolean; createdAt: number; deadline: number
  closed: boolean; result: string; myChoice: string
  responses: Array<{ mine: boolean; author: string; choice: string; note: string; time: number }>
  comments: Array<{ mine: boolean; author: string; text: string; time: number }>
}
export const decisionTags = ['综合','生活','食物','穿搭','美妆','数码','追星','二次元','游戏','艺术','旅行','运动','宠物','学习','职场','情感','家居','母婴']
export const decisionApi = {
  async list() { return (await getRequest().get<ApiResponse<DecisionPost[]>>('/decision/posts')).data.data },
  async save(data: DecisionInput, id?: string) {
    const r = id ? await getRequest().put<ApiResponse<DecisionPost>>('/decision/posts/' + id, data) : await getRequest().post<ApiResponse<DecisionPost>>('/decision/posts', data)
    return r.data.data
  },
  async respond(id: string, choice: string, note: string) { return (await getRequest().post<ApiResponse<DecisionPost>>('/decision/posts/' + id + '/responses', { choice, note })).data.data },
  async comment(id: string, text: string) { return (await getRequest().post<ApiResponse<DecisionPost>>('/decision/posts/' + id + '/comments', { text })).data.data },
  async delete(id: string) { await getRequest().delete('/decision/posts/' + id) },
}
