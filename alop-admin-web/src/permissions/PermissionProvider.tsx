import React, { createContext, useContext, useEffect, useMemo, useState } from 'react';
import { fetchCurrentUser, type CurrentUserView } from '@/api/auth';

interface PermissionContextValue {
  currentUser: CurrentUserView | null;
  permissions: Set<string>;
  loading: boolean;
  loaded: boolean;
  hasPermission: (code: string) => boolean;
  hasAnyPermission: (codes: string[]) => boolean;
}

const PermissionContext = createContext<PermissionContextValue>({
  currentUser: null,
  permissions: new Set(),
  loading: false,
  loaded: false,
  hasPermission: () => false,
  hasAnyPermission: () => false,
});

export const PermissionProvider: React.FC<{
  token: string | null;
  tenantId: number | null;
  onUserLoaded?: (user: CurrentUserView | null) => void;
  children: React.ReactNode;
}> = ({ token, tenantId, onUserLoaded, children }) => {
  const [currentUser, setCurrentUser] = useState<CurrentUserView | null>(null);
  const [permissions, setPermissions] = useState<Set<string>>(new Set());
  const [loading, setLoading] = useState<boolean>(Boolean(token));
  const [loaded, setLoaded] = useState<boolean>(!token);

  useEffect(() => {
    if (!token) {
      setCurrentUser(null);
      setPermissions(new Set());
      setLoading(false);
      setLoaded(true);
      onUserLoaded?.(null);
      return;
    }
    let cancelled = false;
    setLoading(true);
    setLoaded(false);
    fetchCurrentUser()
      .then((user) => {
        if (!cancelled) {
          setCurrentUser(user);
          setPermissions(new Set(user.permissions ?? []));
          onUserLoaded?.(user);
        }
      })
      .catch(() => {
        if (!cancelled) {
          setCurrentUser(null);
          setPermissions(new Set());
          onUserLoaded?.(null);
        }
      })
      .finally(() => {
        if (!cancelled) {
          setLoading(false);
          setLoaded(true);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [token, tenantId, onUserLoaded]);

  const value = useMemo<PermissionContextValue>(
    () => ({
      currentUser,
      permissions,
      loading,
      loaded,
      hasPermission: (code: string) => permissions.has(code),
      hasAnyPermission: (codes: string[]) => codes.some((c) => permissions.has(c)),
    }),
    [currentUser, permissions, loading, loaded]
  );

  return <PermissionContext.Provider value={value}>{children}</PermissionContext.Provider>;
};

export function usePermissions(): PermissionContextValue {
  return useContext(PermissionContext);
}

export const PermissionGuard: React.FC<{
  code: string | string[];
  fallback?: React.ReactNode;
  children: React.ReactNode;
}> = ({ code, fallback = null, children }) => {
  const { hasPermission, hasAnyPermission } = usePermissions();
  const allowed = Array.isArray(code) ? hasAnyPermission(code) : hasPermission(code);
  return <>{allowed ? children : fallback}</>;
};
