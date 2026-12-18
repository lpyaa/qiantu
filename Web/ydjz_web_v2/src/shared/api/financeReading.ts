import { getRequest } from './request'
import type { ApiResponse } from '../types'

export interface ReadingNoteInput { blockKey: string; startOffset: number; endOffset: number; quote: string; note: string; color: 'yellow' | 'green' | 'blue' }
export interface ReadingNote extends ReadingNoteInput { id: string; createdAt: number }
export interface ReadingComment { id: string; content: string; author: string; mine: boolean; createdAt: number }
export interface ReadingState { favorite: boolean; notes: ReadingNote[]; comments: ReadingComment[] }
export interface SavedReading { article: { key: string; title: string; source: string; url: string }; favorite: boolean; noteCount: number; updatedAt: number }
const path = (key: string) => `/finance-learning/reading/${encodeURIComponent(key)}`
export const financeReadingApi = {
  state: (key: string) => getRequest().get<ApiResponse<ReadingState>>(path(key)),
  collection: () => getRequest().get<ApiResponse<SavedReading[]>>('/finance-learning/reading/collection'),
  favorite: (key: string, favorite: boolean) => getRequest().put(`${path(key)}/favorite`, { favorite }),
  saveNote: (key: string, input: ReadingNoteInput, id?: string) => id
    ? getRequest().put(`${path(key)}/notes/${id}`, input)
    : getRequest().post(`${path(key)}/notes`, input),
  deleteNote: (key: string, id: string) => getRequest().delete(`${path(key)}/notes/${id}`),
  comment: (key: string, content: string) => getRequest().post(`${path(key)}/comments`, { content }),
  deleteComment: (key: string, id: string) => getRequest().delete(`${path(key)}/comments/${id}`),
}
