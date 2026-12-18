const isWebRuntime =
  typeof window !== 'undefined' &&
  typeof location !== 'undefined' &&
  /^https?:/i.test(location.protocol)

export const API_BASE_URL =
  import.meta.env.VITE_API_BASE_URL ?? (isWebRuntime ? '' : 'http://127.0.0.1:48080')
