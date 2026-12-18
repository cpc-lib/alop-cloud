import React, { createContext, useContext, useEffect, useMemo, useState } from 'react';
import { fetchCurrentUser } from '@/api/auth';

interface PermissionContextValue {
  permissions: Set<string>;
  loading: boolean;
  hasPermission: (code: string) => boolean;
  hasAnyPermission: (codes: string[]) => boolean;
}

const PermissionContext = createContext<PermissionContextValue>({
  permissions: new Set(),
  loading: false,
  hasPermission: () => false,
  hasAnyPermission: () => false,
});

export const PermissionProvider: React.FC<{
  token: string | null;
  tenantId: number | null;
  children: React.ReactNode;
}> = ({ token, tenantId, children }) => {
  const [permissions, setPermissions] = useState<Set<string>>(new Set());
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!token) {
      setPermissions(new Set());
      return;
    }
    let cancelled = false;
    setLoading(true);
    fetchCurrentUser()
      .then((user) => {
        if (!cancelled) {
          setPermissions(new Set(user.permissions ?? []));
        }
      })
      .catch(() => {
        if (!cancelled) {
          setPermissions(new Set());
        }
      })
      .finally(() => {
        if (!cancelled) {
          setLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [token, tenantId]);

  const value = useMemo<PermissionContextValue>(
    () => ({
      permissions,
      loading,
      hasPermission: (code: string) => permissions.has(code),
      hasAnyPermission: (codes: string[]) => codes.some((c) => permissions.has(c)),
    }),
    [permissions, loading]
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
