import { ref } from 'vue'
import { getRequest } from '../api/request'
import type { ApiResponse } from '../types'

export interface Profile { nickname: string; avatar: string; bio: string; goal: string }
export const profile = ref<Profile>()
export const profileError = ref(false)
const account = localStorage.getItem('easyaccounts.userId') || 'legacy'
const endpoint = '/profile/current'
let pending: Promise<Profile> | undefined

export function loadProfile() {
  if (profile.value) return Promise.resolve(profile.value)
  if (pending) return pending
  profileError.value = false
  const api = getRequest()
  const oldKey = 'easyaccounts.decision.identity:' + account + ':' + (api.defaults.baseURL || '/api')
  const legacy = localStorage.getItem(oldKey)
  pending = api.post<ApiResponse<Profile>>(endpoint, {}, {
    headers: legacy ? { 'X-Decision-Token': legacy } : {},
  }).then(({ data }) => {
    if (!data.data?.nickname) throw new Error('Missing profile')
    profile.value = data.data
    return data.data
  }).catch(error => {
    profileError.value = true
    throw error
  }).finally(() => { pending = undefined })
  return pending
}

export async function saveProfile(input: Profile) {
  if (account !== (localStorage.getItem('easyaccounts.userId') || 'legacy')) {
    window.location.reload()
    return
  }
  const { data } = await getRequest().put<ApiResponse<Profile>>(endpoint, input)
  profile.value = data.data
}

export function watchedKey() {
  const api = getRequest().defaults.baseURL || '/api'
  const old = localStorage.getItem('easyaccounts.decision.identity:' + account + ':' + api)
  return 'easyaccounts.decision.watched:' + (old ? old.slice(0,16) : account + ':' + api)
}
