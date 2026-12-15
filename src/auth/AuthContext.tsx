import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react';
import type { AuthResponse, Permission, PublicUser, SessionInfo } from '../../shared/auth';
import { hasPermission as sharedHasPermission } from '../../shared/auth';
import {
  ApiError,
  UNAUTHORIZED_EVENT,
  apiFetch,
  isApiError,
  setStoredCsrfToken,
} from './api';

export type AuthStatus = 'loading' | 'authenticated' | 'unauthenticated';

interface AuthState {
  status: AuthStatus;
  user: PublicUser | null;
  session: SessionInfo | null;
  notice: string | null;
  bootError: string | null;
}

export interface LoginInput {
  username: string;
  password: string;
  remember: boolean;
}

export interface AuthContextValue {
  status: AuthStatus;
  user: PublicUser | null;
  session: SessionInfo | null;
  /** Informational banner for the login page (e.g. session expired). */
  notice: string | null;
  /** Set when the initial /auth/me call could not reach the server. */
  bootError: string | null;
  login: (input: LoginInput) => Promise<PublicUser>;
  logout: () => Promise<void>;
  changePassword: (currentPassword: string, newPassword: string) => Promise<PublicUser>;
  refreshSession: () => Promise<void>;
  clearNotice: () => void;
  can: (permission: Permission) => boolean;
}

const AuthContext = createContext<AuthContextValue | null>(null);

const UNAUTHENTICATED: Omit<AuthState, 'notice' | 'bootError'> = {
  status: 'unauthenticated',
  user: null,
  session: null,
};

export function AuthProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AuthState>({
    status: 'loading',
    user: null,
    session: null,
    notice: null,
    bootError: null,
  });

  const refreshSession = useCallback(async () => {
    try {
      const data = await apiFetch<AuthResponse>('/api/auth/me', {
        suppressUnauthorizedEvent: true,
      });
      setStoredCsrfToken(data.session.csrfToken);
      setState((current) => ({
        ...current,
        status: 'authenticated',
        user: data.user,
        session: data.session,
        bootError: null,
      }));
    } catch (error) {
      if (isApiError(error) && error.status === 401) {
        setStoredCsrfToken(null);
        setState((current) => ({
          ...UNAUTHENTICATED,
          notice:
            current.status === 'authenticated'
              ? 'Your session has expired. Please sign in again.'
              : current.notice,
          bootError: null,
        }));
      }
      // Network errors keep the current state; the next request revalidates.
    }
  }, []);

  // Initial session check.
  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const data = await apiFetch<AuthResponse>('/api/auth/me', {
          suppressUnauthorizedEvent: true,
        });
        if (cancelled) return;
        setStoredCsrfToken(data.session.csrfToken);
        setState({
          status: 'authenticated',
          user: data.user,
          session: data.session,
          notice: null,
          bootError: null,
        });
      } catch (error) {
        if (cancelled) return;
        const unreachable = isApiError(error) && error.status === 0;
        setState({
          ...UNAUTHENTICATED,
          notice: null,
          bootError: unreachable
            ? 'Unable to reach the server. Make sure the API is running, then refresh the page.'
            : null,
        });
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  // Any API call that receives a 401 broadcasts this event.
  useEffect(() => {
    const onUnauthorized = () => {
      setStoredCsrfToken(null);
      setState((current) => {
        if (current.status === 'unauthenticated') return current;
        return {
          ...UNAUTHENTICATED,
          notice:
            current.status === 'authenticated'
              ? 'Your session has expired. Please sign in again.'
              : current.notice,
          bootError: null,
        };
      });
    };
    window.addEventListener(UNAUTHORIZED_EVENT, onUnauthorized);
    return () => window.removeEventListener(UNAUTHORIZED_EVENT, onUnauthorized);
  }, []);

  // Revalidate when the tab becomes visible again (catches server-side expiry).
  useEffect(() => {
    if (state.status !== 'authenticated') return undefined;
    const onVisibility = () => {
      if (document.visibilityState === 'visible') void refreshSession();
    };
    document.addEventListener('visibilitychange', onVisibility);
    return () => document.removeEventListener('visibilitychange', onVisibility);
  }, [state.status, refreshSession]);

  // Proactively revalidate at the session's absolute or idle deadline.
  useEffect(() => {
    if (state.status !== 'authenticated' || !state.session) return undefined;
    const deadline = Math.min(state.session.expiresAt, state.session.idleExpiresAt);
    const delay = Math.max(500, Math.min(deadline - Date.now() + 250, 2_147_483_647));
    const timer = window.setTimeout(() => {
      void refreshSession();
    }, delay);
    return () => window.clearTimeout(timer);
  }, [state.status, state.session, refreshSession]);

  const login = useCallback(async (input: LoginInput): Promise<PublicUser> => {
    const data = await apiFetch<AuthResponse>('/api/auth/login', {
      method: 'POST',
      body: input,
      suppressUnauthorizedEvent: true,
    });
    setStoredCsrfToken(data.session.csrfToken);
    setState({
      status: 'authenticated',
      user: data.user,
      session: data.session,
      notice: null,
      bootError: null,
    });
    return data.user;
  }, []);

  const logout = useCallback(async (): Promise<void> => {
    try {
      await apiFetch<void>('/api/auth/logout', {
        method: 'POST',
        suppressUnauthorizedEvent: true,
      });
    } catch (error) {
      // Even if the server cannot be reached, clear local auth state. A 401
      // means the session was already gone.
      if (!(error instanceof ApiError)) throw error;
    } finally {
      setStoredCsrfToken(null);
      setState({ ...UNAUTHENTICATED, notice: null, bootError: null });
    }
  }, []);

  const changePassword = useCallback(
    async (currentPassword: string, newPassword: string): Promise<PublicUser> => {
      const data = await apiFetch<AuthResponse>('/api/auth/change-password', {
        method: 'POST',
        body: { currentPassword, newPassword },
        suppressUnauthorizedEvent: true,
      });
      setStoredCsrfToken(data.session.csrfToken);
      setState({
        status: 'authenticated',
        user: data.user,
        session: data.session,
        notice: null,
        bootError: null,
      });
      return data.user;
    },
    [],
  );

  const clearNotice = useCallback(() => {
    setState((current) => (current.notice ? { ...current, notice: null } : current));
  }, []);

  const can = useCallback(
    (permission: Permission) => sharedHasPermission(state.user, permission),
    [state.user],
  );

  const value = useMemo<AuthContextValue>(
    () => ({
      status: state.status,
      user: state.user,
      session: state.session,
      notice: state.notice,
      bootError: state.bootError,
      login,
      logout,
      changePassword,
      refreshSession,
      clearNotice,
      can,
    }),
    [
      state.status,
      state.user,
      state.session,
      state.notice,
      state.bootError,
      login,
      logout,
      changePassword,
      refreshSession,
      clearNotice,
      can,
    ],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) throw new Error('useAuth must be used inside <AuthProvider>.');
  return context;
}
