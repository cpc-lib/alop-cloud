import { request } from '@/utils/request'

export const createReservation = (data: Record<string, any>) =>
  request<any>({ url: '/api/app/v1/reservations', method: 'POST', data })

export const listReservations = () =>
  request<any>({ url: '/api/app/v1/reservations/me', method: 'GET' })

export const cancelReservation = (id: string | number, data?: Record<string, any>) =>
  request<any>({ url: `/api/app/v1/reservations/${id}/cancel`, method: 'POST', data: data || {} })
