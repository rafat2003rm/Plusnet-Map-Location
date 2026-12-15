import { useCallback, useEffect, useRef, type ReactNode } from 'react';
import { PERMISSIONS, type Permission } from '../shared/auth';
import { useAuth } from './auth/AuthContext';
import { AppShell } from './components/AppShell';
import { ActivityPage } from './pages/ActivityPage';
import { ChangePasswordPage } from './pages/ChangePasswordPage';
import { DashboardPage } from './pages/DashboardPage';
import { LocationPage } from './pages/LocationPage';
import { LoginPage } from './pages/LoginPage';
import { ProfilePage } from './pages/ProfilePage';
import { AccessDeniedContent, BootScreen, NotFoundContent } from './pages/StatePages';
import { UsersPage } from './pages/UsersPage';
import { FirstRunSetupPage } from './pages/FirstRunSetupPage';
import { HomePage } from './pages/HomePage';
import { RecordsPage } from './pages/RecordsPage';
import { ExportBackupPage } from './pages/ExportBackupPage';
import { useRouter } from './router';

const ROUTE_META: Record<string, { title: string; subtitle: string }> = {
  '/home': {
    title: 'Home',
    subtitle: 'Your on-device location workspace at a glance. Everything works offline.',
  },
  '/saved': {
    title: 'Saved Locations',
    subtitle: 'Search, filter and reopen the locations saved on this device.',
  },
  '/notes': {
    title: 'Notes',
    subtitle: 'Location notes and history, stored only on this device.',
  },
  '/export': {
    title: 'Export & Backup',
    subtitle: 'PDF and CSV reports, encrypted backups and validated restore — all local.',
  },
  '/dashboard': {
    title: 'Admin dashboard',
    subtitle: 'Users, saved locations, recent activity, security alerts and system health.',
  },
  '/users': {
    title: 'User management',
    subtitle: 'Accounts, roles, permissions and access status.',
  },
  '/activity': {
    title: 'Activity & audit log',
    subtitle: 'Sign-ins, account changes, exports and security events, newest first.',
  },
  '/profile': {
    title: 'Profile & Settings',
    subtitle: 'Your account, permissions, active session, security and password.',
  },
};

interface ShellRouteProps {
  path: string;
  navigate: (to: string) => void;
  onLogout: () => void;
  can: (permission: Permission) => boolean;
  canViewDashboard: boolean;
}

/** Authenticated, non-map routes wrapped in the workspace shell. */
function ShellRoute({ path, navigate, onLogout, can, canViewDashboard }: ShellRouteProps) {
  const { user } = useAuth();
  if (!user) return null;

  const meta = ROUTE_META[path];
  let title = meta?.title ?? 'Page not found';
  let subtitle = meta?.subtitle;
  let content: ReactNode;

  const denied = (permissionLabel: string): ReactNode => {
    title = 'Access denied';
    subtitle = `This page requires the “${permissionLabel}” permission.`;
    return <AccessDeniedContent onNavigate={navigate} canViewDashboard={canViewDashboard} />;
  };

  if (path === '/home') {
    content = <HomePage user={user} navigate={navigate} />;
  } else if (path === '/saved') {
    content = <RecordsPage user={user} navigate={navigate} variant="saved" />;
  } else if (path === '/notes') {
    content = <RecordsPage user={user} navigate={navigate} variant="notes" />;
  } else if (path === '/export') {
    content = <ExportBackupPage user={user} />;
  } else if (path === '/dashboard') {
    content = can(PERMISSIONS.DASHBOARD_VIEW) ? <DashboardPage /> : denied('View dashboard');
  } else if (path === '/users') {
    content = can(PERMISSIONS.USERS_VIEW) ? <UsersPage /> : denied('View user directory');
  } else if (path === '/activity') {
    content = can(PERMISSIONS.AUDIT_VIEW) ? <ActivityPage /> : denied('View audit log');
  } else if (path === '/profile') {
    content = <ProfilePage />;
  } else {
    content = <NotFoundContent onNavigate={navigate} />;
  }

  return (
    <AppShell
      user={user}
      path={path}
      title={title}
      subtitle={subtitle}
      navigate={navigate}
      onLogout={onLogout}
    >
      {content}
    </AppShell>
  );
}

/**
 * Application root: session bootstrap, authentication guard, forced password
 * change gate, permission-aware routing and the map workspace.
 */
export default function App() {
  const { status, user, logout, can } = useAuth();
  const { path, navigate } = useRouter();
  const intendedPathRef = useRef<string | null>(null);
  const loggingOutRef = useRef(false);
  const postChangeTargetRef = useRef<string | null>(null);

  const rememberIntended = useCallback((from: string) => {
    if (from === '/' || from === '/login' || from === '/change-password') return;
    if (!intendedPathRef.current) intendedPathRef.current = from;
  }, []);

  // Unauthenticated users are sent to /login; remember where they wanted to go.
  useEffect(() => {
    if (status !== 'unauthenticated') return;
    if (loggingOutRef.current) {
      loggingOutRef.current = false;
      if (path !== '/login') navigate('/login', { replace: true });
      return;
    }
    if (path !== '/login') {
      rememberIntended(path);
      navigate('/login', { replace: true });
    }
  }, [status, path, navigate, rememberIntended]);

  // Route authenticated users: forced password change gate + post-login redirect.
  useEffect(() => {
    if (status !== 'authenticated' || !user) return;
    if (user.mustChangePassword) {
      postChangeTargetRef.current = null;
      if (path !== '/change-password') navigate('/change-password', { replace: true });
      return;
    }
    if (path !== '/change-password') postChangeTargetRef.current = null;
    if (path === '/login') {
      const target = intendedPathRef.current ?? '/home';
      intendedPathRef.current = null;
      navigate(target, { replace: true });
    } else if (path === '/change-password') {
      const target = postChangeTargetRef.current ?? '/profile';
      postChangeTargetRef.current = null;
      navigate(target, { replace: true });
    }
  }, [status, user, path, navigate]);

  const handleLogout = useCallback(() => {
    intendedPathRef.current = null;
    loggingOutRef.current = true;
    void logout().catch(() => undefined);
  }, [logout]);

  const handlePasswordChanged = useCallback(() => {
    const target = intendedPathRef.current ?? '/home';
    intendedPathRef.current = null;
    postChangeTargetRef.current = target;
    navigate(target, { replace: true });
  }, [navigate]);

  if (status === 'loading') return <BootScreen />;

  if (status === 'needs-setup') {
    return <FirstRunSetupPage />;
  }

  if (status === 'unauthenticated' || !user) {
    return <LoginPage />;
  }

  if (user.mustChangePassword) {
    return <ChangePasswordPage onDone={handlePasswordChanged} />;
  }

  // Post-login / post-password-change redirect is in flight.
  if (path === '/login' || path === '/change-password') {
    return <BootScreen label="Opening your workspace…" />;
  }

  if (path === '/') {
    return (
      <LocationPage user={user} path={path} navigate={navigate} onLogout={handleLogout} />
    );
  }

  return (
    <ShellRoute
      path={path}
      navigate={navigate}
      onLogout={handleLogout}
      can={can}
      canViewDashboard={can(PERMISSIONS.DASHBOARD_VIEW)}
    />
  );
}
