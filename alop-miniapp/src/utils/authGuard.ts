import { getToken } from '@/utils/token'

export function isLoggedIn(): boolean {
  return Boolean(getToken())
}

export function requireLogin(redirectUrl?: string): boolean {
  if (isLoggedIn()) return true
  const query = redirectUrl ? `?redirect=${encodeURIComponent(redirectUrl)}` : ''
  uni.showToast({ title: '请先登录后继续', icon: 'none' })
  uni.navigateTo({ url: `/pages/login/index${query}` })
  return false
}
