import { listNotifications } from '@/api/notification'
import { isLoggedIn } from '@/utils/authGuard'

const MESSAGE_TAB_INDEX = 2

export function syncMessageTabBadge(unreadCount: number): void {
  const safe = Number.isFinite(unreadCount) && unreadCount > 0 ? Math.floor(unreadCount) : 0
  try {
    if (safe > 0) {
      uni.setTabBarBadge({
        index: MESSAGE_TAB_INDEX,
        text: safe > 99 ? '99+' : String(safe),
        fail: () => {}
      })
    } else {
      uni.removeTabBarBadge({
        index: MESSAGE_TAB_INDEX,
        fail: () => {}
      })
    }
  } catch {
    // Ignore when called from a non-TabBar subpage
  }
}

export async function refreshMessageTabBadge(): Promise<number> {
  if (!isLoggedIn()) {
    syncMessageTabBadge(0)
    return 0
  }
  try {
    const list = await listNotifications()
    const count = Array.isArray(list) ? list.filter((n: any) => n?.status !== 'READ').length : 0
    syncMessageTabBadge(count)
    return count
  } catch {
    return 0
  }
}
