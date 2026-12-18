import { request } from '@/utils/request'

export const listNotifications = () =>
  request<any>({ url: '/api/app/v1/notifications/me', method: 'GET' })

export const markNotificationRead = (notificationId: string | number) =>
  request<any>({ url: `/api/app/v1/notifications/${notificationId}/read`, method: 'POST', data: {} })
