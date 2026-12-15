import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from 'react';
import type { Permission, PublicUser, SessionInfo } from '../../shared/auth';
import { hasPermission as sharedHasPermission } from '../../shared/auth';
import {
  bootstrapLocalAuth,
  changeOwnPassword,
  createFirstSuperAdmin,
  login as loginService,
  logoutCurrentSession,
  restoreSession,
  type AuthServiceResult,
} from '../features/auth/authService';

export type AuthStatus = 'loading' | 'needs-setup' | 'authenticated' | 'unauthenticated';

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
  notice: string | null;
  bootError: string | null;
  /** True when no account exists yet and first-run Super Admin setup is required. */
  needsSetup: boolean;
  login: (input: LoginInput) => Promise<PublicUser>;
  logout: () => Promise<void>;
  /** Lock the app immediately (ends the local session). */
  lockNow: () => Promise<void>;
  changePassword: (currentPassword: string, newPassword: string) => Promise<PublicUser>;
  createSuperAdmin: (input: { username: string; displayName: string; email?: string; password: string }) => Promise<PublicUser>;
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

/**
 * Local authentication provider. On boot it initialises IndexedDB (seeding
 * the dev admin only in dev/test builds), restores any live session and
 * computes idle-lock deadlines. There is no server to contact, so boot
 * never fails because of the network.
 */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AuthState>({
    status: 'loading',
    user: null,
    session: null,
    notice: null,
    bootError: null,
  });
  const stateRef = useRef(state);
  stateRef.current = state;

  const applyResult = useCallback((result: AuthServiceResult) => {
    setState({ status: 'authenticated', user: result.user, session: result.session, notice: null, bootError: null });
  }, []);

  const refreshSession = useCallback(async () => {
    try {
      const result = await restoreSession();
      if (result) {
        applyResult(result);
      } else if (stateRef.current.status === 'authenticated') {
        setState({ ...UNAUTHENTICATED, notice: 'Your session has expired or was locked. Please sign in again.', bootError: null });
      }
    } catch {
      /* keep current state; next interaction revalidates */
    }
  }, [applyResult]);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const { needsSetup } = await bootstrapLocalAuth();
        if (cancelled) return;
        if (needsSetup) {
          setState({ status: 'needs-setup', user: null, session: null, notice: null, bootError: null });
          return;
        }
        const restored = await restoreSession();
        if (cancelled) return;
        if (restored) applyResult(restored);
        else setState({ ...UNAUTHENTICATED, notice: null, bootError: null });
      } catch (error) {
        if (cancelled) return;
        setState({
          ...UNAUTHENTICATED,
          notice: null,
          bootError: error instanceof Error ? `Local storage could not be opened: ${error.message}` : 'Local storage could not be opened.',
        });
      }
    })();
    return () => { cancelled = true; };
  }, [applyResult]);

  // Refresh (and extend idle expiry) when the app becomes visible again;
  // restoreSession drops the session if the idle deadline already passed.
  useEffect(() => {
    if (state.status !== 'authenticated') return undefined;
    const onVisibility = () => { if (document.visibilityState === 'visible') void refreshSession(); };
    document.addEventListener('visibilitychange', onVisibility);
    return () => document.removeEventListener('visibilitychange', onVisibility);
  }, [state.status, refreshSession]);

  // Auto-lock at the idle/absolute deadline.
  useEffect(() => {
    if (state.status !== 'authenticated' || !state.session) return undefined;
    const deadline = Math.min(state.session.expiresAt, state.session.idleExpiresAt);
    const delay = Math.max(500, Math.min(deadline - Date.now() + 250, 2_147_483_647));
    const timer = window.setTimeout(() => { void refreshSession(); }, delay);
    return () => window.clearTimeout(timer);
  }, [state.status, state.session, refreshSession]);

  const login = useCallback(async (input: LoginInput): Promise<PublicUser> => {
    const result = await loginService(input);
    applyResult(result);
    return result.user;
  }, [applyResult]);

  const logout = useCallback(async (): Promise<void> => {
    try { await logoutCurrentSession(); } catch { /* local state still clears below */ }
    setState({ ...UNAUTHENTICATED, notice: null, bootError: null });
  }, []);

  const changePassword = useCallback(async (currentPassword: string, newPassword: string): Promise<PublicUser> => {
    const userId = stateRef.current.user?.id;
    if (!userId) throw new Error('You must be signed in to change your password.');
    const result = await changeOwnPassword(userId, currentPassword, newPassword);
    applyResult(result);
    return result.user;
  }, [applyResult]);

  const createSuperAdmin = useCallback(async (input: { username: string; displayName: string; email?: string; password: string }): Promise<PublicUser> => {
    const result = await createFirstSuperAdmin(input);
    applyResult(result);
    return result.user;
  }, [applyResult]);

  const clearNotice = useCallback(() => {
    setState((current) => (current.notice ? { ...current, notice: null } : current));
  }, []);

  const can = useCallback((permission: Permission) => sharedHasPermission(state.user, permission), [state.user]);

  const value = useMemo<AuthContextValue>(() => ({
    status: state.status,
    user: state.user,
    session: state.session,
    notice: state.notice,
    bootError: state.bootError,
    needsSetup: state.status === 'needs-setup',
    login,
    logout,
    lockNow: logout,
    changePassword,
    createSuperAdmin,
    refreshSession,
    clearNotice,
    can,
  }), [state, login, logout, changePassword, createSuperAdmin, refreshSession, clearNotice, can]);

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) throw new Error('useAuth must be used inside <AuthProvider>.');
  return context;
}
