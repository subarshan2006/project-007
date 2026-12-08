import React, { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react';
import { configureAuthTransport } from '../api/apiClient';
import {
  type AuthSession,
  type CentreProfile,
  type UserSummary,
  fetchCurrentMe,
  logoutAllAuthSessions,
  logoutAuthSession,
  refreshAuthSession,
} from './authApi';

const STORAGE_KEY = 'tutorflow.auth.session.v1';

interface AuthContextValue {
  session: AuthSession | null;
  user: UserSummary | null;
  centre: CentreProfile | null;
  initializing: boolean;
  setAuthenticatedSession: (session: AuthSession) => void;
  updateCentreState: (centre: CentreProfile) => void;
  refreshUser: () => Promise<void>;
  hasPermission: (permissionCode: string) => boolean;
  hasAnyPermission: (...permissionCodes: string[]) => boolean;
  hasRole: (roleCode: string) => boolean;
  signOut: () => Promise<void>;
  signOutAll: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

function readStoredSession(): AuthSession | null {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) {
      return null;
    }
    return JSON.parse(raw) as AuthSession;
  } catch {
    return null;
  }
}

function writeStoredSession(session: AuthSession | null): void {
  try {
    if (session) {
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(session));
    } else {
      window.localStorage.removeItem(STORAGE_KEY);
    }
  } catch {
    // Ignore storage quota errors in restricted environments
  }
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [session, setSession] = useState<AuthSession | null>(() => readStoredSession());
  const [initializing, setInitializing] = useState<boolean>(() => readStoredSession() !== null);
  const sessionRef = useRef<AuthSession | null>(session);
  const refreshInFlightRef = useRef<Promise<string | null> | null>(null);

  const applySession = useCallback((next: AuthSession | null) => {
    sessionRef.current = next;
    setSession(next);
    writeStoredSession(next);
  }, []);

  const tryRefreshSession = useCallback(async (): Promise<string | null> => {
    const current = sessionRef.current;
    if (!current?.refreshToken) {
      return null;
    }
    if (refreshInFlightRef.current) {
      return refreshInFlightRef.current;
    }

    const promise = (async () => {
      try {
        const refreshed = await refreshAuthSession(current.refreshToken);
        applySession(refreshed);
        return refreshed.accessToken;
      } catch {
        applySession(null);
        return null;
      } finally {
        refreshInFlightRef.current = null;
      }
    })();

    refreshInFlightRef.current = promise;
    return promise;
  }, [applySession]);

  useEffect(() => {
    configureAuthTransport({
      getAccessToken: () => sessionRef.current?.accessToken ?? null,
      tryRefreshSession,
      onUnauthorized: () => applySession(null),
    });
    return () => configureAuthTransport(null);
  }, [applySession, tryRefreshSession]);

  useEffect(() => {
    let active = true;
    const initial = sessionRef.current;
    if (!initial) {
      setInitializing(false);
      return;
    }

    (async () => {
      try {
        const me = await fetchCurrentMe();
        if (active && sessionRef.current) {
          applySession({
            ...sessionRef.current,
            user: me.user,
            centre: me.centre,
            sessionId: me.sessionId,
          });
        }
      } catch {
        if (active) {
          applySession(null);
        }
      } finally {
        if (active) {
          setInitializing(false);
        }
      }
    })();

    return () => {
      active = false;
    };
  }, [applySession]);

  const setAuthenticatedSession = useCallback(
    (next: AuthSession) => {
      applySession(next);
      setInitializing(false);
    },
    [applySession]
  );

  const updateCentreState = useCallback(
    (centre: CentreProfile) => {
      if (!sessionRef.current) {
        return;
      }
      applySession({
        ...sessionRef.current,
        centre,
      });
    },
    [applySession]
  );

  const refreshUser = useCallback(async () => {
    if (!sessionRef.current) {
      return;
    }
    const me = await fetchCurrentMe();
    if (sessionRef.current) {
      applySession({
        ...sessionRef.current,
        user: me.user,
        centre: me.centre,
        sessionId: me.sessionId,
      });
    }
  }, [applySession]);

  const hasPermission = useCallback(
    (permissionCode: string) => {
      const user = session?.user;
      if (!user) return false;
      return user.permissions.includes(permissionCode);
    },
    [session]
  );

  const hasAnyPermission = useCallback(
    (...permissionCodes: string[]) => {
      const user = session?.user;
      if (!user) return false;
      return permissionCodes.some((code) => user.permissions.includes(code));
    },
    [session]
  );

  const hasRole = useCallback(
    (roleCode: string) => {
      const user = session?.user;
      if (!user) return false;
      return user.roles.includes(roleCode);
    },
    [session]
  );

  const signOut = useCallback(async () => {
    try {
      if (sessionRef.current) {
        await logoutAuthSession();
      }
    } catch {
      // Clear local session regardless of server logout errors
    } finally {
      applySession(null);
    }
  }, [applySession]);

  const signOutAll = useCallback(async () => {
    try {
      if (sessionRef.current) {
        await logoutAllAuthSessions();
      }
    } finally {
      applySession(null);
    }
  }, [applySession]);

  return (
    <AuthContext.Provider
      value={{
        session,
        user: session?.user ?? null,
        centre: session?.centre ?? null,
        initializing,
        setAuthenticatedSession,
        updateCentreState,
        refreshUser,
        hasPermission,
        hasAnyPermission,
        hasRole,
        signOut,
        signOutAll,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used within AuthProvider');
  }
  return ctx;
}
