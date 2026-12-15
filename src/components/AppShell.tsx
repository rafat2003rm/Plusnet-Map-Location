import type { ReactNode } from 'react';
import { PERMISSIONS, type PublicUser } from '../../shared/auth';
import { initialsFor, roleLabel } from '../lib/adminFormat';
import { AccountMenu } from './AccountMenu';
import { ThemeToggle } from './ThemeToggle';
import { LogOutIcon, PinIcon } from './icons';
import { getNavItems, isNavActive, roleBadgeClass } from './navigation';

interface AppShellProps {
  user: PublicUser;
  path: string;
  title: string;
  subtitle?: string;
  navigate: (to: string) => void;
  onLogout: () => void;
  children: ReactNode;
}

/**
 * Responsive workspace shell for dashboard, user management, activity and
 * profile pages: persistent sidebar on desktop, top bar + scrollable nav on
 * mobile. Navigation is filtered by the user's effective permissions.
 */
export function AppShell({ user, path, title, subtitle, navigate, onLogout, children }: AppShellProps) {
  const can = (permission: (typeof PERMISSIONS)[keyof typeof PERMISSIONS]) =>
    user.role === 'SUPER_ADMIN' || user.permissions.includes(permission);
  const navItems = getNavItems(can);

  const go = (event: React.MouseEvent<HTMLAnchorElement>, href: string) => {
    event.preventDefault();
    navigate(href);
  };

  return (
    <div className="min-h-dvh bg-slate-100 text-slate-900 dark:bg-slate-950 dark:text-slate-100">
      {/* Desktop sidebar */}
      <aside className="fixed inset-y-0 left-0 z-30 hidden w-64 flex-col border-r border-slate-200/80 bg-white/95 backdrop-blur-xl dark:border-slate-800 dark:bg-slate-950/95 lg:flex">
        <div className="flex items-center gap-3 px-5 py-5">
          <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-gradient-to-br from-blue-600 to-cyan-500 text-white shadow-md shadow-blue-600/30">
            <PinIcon className="h-6 w-6" />
          </span>
          <span className="min-w-0 leading-tight">
            <span className="block truncate text-sm font-bold tracking-tight text-slate-900 dark:text-white">
              OneClick
            </span>
            <span className="block truncate text-[11px] font-medium text-slate-500 dark:text-slate-400">
              Location Manager
            </span>
          </span>
        </div>

        <nav aria-label="Primary" className="flex-1 space-y-1 overflow-y-auto px-3 py-2">
          <p className="px-3 pb-2 pt-1 text-[10px] font-bold uppercase tracking-[0.16em] text-slate-400 dark:text-slate-500">
            Workspace
          </p>
          {navItems.map((item) => {
            const Icon = item.icon;
            const active = isNavActive(path, item.href);
            return (
              <a
                key={item.href}
                href={item.href}
                aria-current={active ? 'page' : undefined}
                onClick={(event) => go(event, item.href)}
                className={`group flex items-center gap-3 rounded-xl px-3 py-2.5 text-sm font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 ${
                  active
                    ? 'bg-blue-600 text-white shadow-md shadow-blue-600/25'
                    : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900 dark:text-slate-300 dark:hover:bg-slate-800/70 dark:hover:text-white'
                }`}
              >
                <Icon
                  className={`h-5 w-5 shrink-0 ${active ? 'text-white' : 'text-slate-400 group-hover:text-slate-600 dark:group-hover:text-slate-200'}`}
                />
                <span className="min-w-0 flex-1 truncate">{item.label}</span>
                {item.href === '/dashboard' && user.role === 'SUPER_ADMIN' && (
                  <span
                    className={`rounded-full px-1.5 py-0.5 text-[9px] font-bold uppercase tracking-wide ${
                      active ? 'bg-white/20 text-white' : 'bg-violet-100 text-violet-700 dark:bg-violet-950/60 dark:text-violet-300'
                    }`}
                  >
                    Admin
                  </span>
                )}
              </a>
            );
          })}
        </nav>

        <div className="border-t border-slate-200/80 p-4 dark:border-slate-800">
          <div className="flex items-center gap-3">
            <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-gradient-to-br from-slate-800 to-slate-600 text-xs font-bold text-white dark:from-blue-500 dark:to-cyan-400">
              {initialsFor(user.displayName)}
            </span>
            <div className="min-w-0 flex-1">
              <p className="truncate text-sm font-bold text-slate-900 dark:text-white">{user.displayName}</p>
              <p className="truncate text-xs text-slate-500 dark:text-slate-400">@{user.username}</p>
            </div>
            <span
              className={`shrink-0 rounded-full px-2 py-0.5 text-[10px] font-bold uppercase tracking-wide ring-1 ${roleBadgeClass(user.role)}`}
            >
              {roleLabel(user.role)}
            </span>
          </div>
          <button
            type="button"
            onClick={onLogout}
            className="mt-3 inline-flex w-full items-center justify-center gap-2 rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs font-semibold text-slate-600 shadow-sm transition hover:border-rose-200 hover:bg-rose-50 hover:text-rose-700 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-300 dark:hover:border-rose-900 dark:hover:bg-rose-950/40 dark:hover:text-rose-300"
          >
            <LogOutIcon className="h-4 w-4" />
            Sign out
          </button>
        </div>
      </aside>

      {/* Main column */}
      <div className="flex min-h-dvh min-w-0 flex-col lg:pl-64">
        <header className="sticky top-0 z-20 flex h-16 items-center justify-between gap-3 border-b border-slate-200/80 bg-white/85 px-4 backdrop-blur-xl dark:border-slate-800 dark:bg-slate-950/85 sm:px-6 lg:px-8">
          <div className="flex min-w-0 items-center gap-2.5">
            <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-gradient-to-br from-blue-600 to-cyan-500 text-white shadow-md shadow-blue-600/25 lg:hidden">
              <PinIcon className="h-5 w-5" />
            </span>
            <div className="min-w-0 leading-tight">
              <p className="truncate text-sm font-bold text-slate-900 dark:text-white lg:hidden">
                {title}
              </p>
              <p className="hidden text-xs font-medium text-slate-400 dark:text-slate-500 lg:block">
                Workspace <span className="mx-1.5 text-slate-300 dark:text-slate-600">/</span>
                <span className="font-semibold text-slate-600 dark:text-slate-300">{title}</span>
              </p>
            </div>
          </div>
          <div className="flex shrink-0 items-center gap-2">
            <ThemeToggle />
            <div className="lg:hidden">
              <AccountMenu user={user} path={path} onNavigate={navigate} onLogout={onLogout} />
            </div>
          </div>
        </header>

        {/* Mobile navigation strip */}
        <nav
          aria-label="Primary mobile"
          className="flex gap-1.5 overflow-x-auto border-b border-slate-200/80 bg-white/70 px-3 py-2 backdrop-blur-xl dark:border-slate-800 dark:bg-slate-950/70 lg:hidden"
        >
          {navItems.map((item) => {
            const Icon = item.icon;
            const active = isNavActive(path, item.href);
            return (
              <a
                key={item.href}
                href={item.href}
                aria-current={active ? 'page' : undefined}
                onClick={(event) => go(event, item.href)}
                className={`inline-flex shrink-0 items-center gap-1.5 rounded-full px-3 py-1.5 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 ${
                  active
                    ? 'bg-blue-600 text-white shadow-sm shadow-blue-600/25'
                    : 'text-slate-600 hover:bg-slate-100 dark:text-slate-300 dark:hover:bg-slate-800'
                }`}
              >
                <Icon className="h-4 w-4" />
                {item.label}
              </a>
            );
          })}
        </nav>

        <main className="mx-auto w-full max-w-7xl flex-1 px-4 pb-12 pt-6 sm:px-6 lg:px-8">
          {(title || subtitle) && (
            <div className="mb-6 hidden flex-col gap-1 lg:flex">
              <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">{title}</h1>
              {subtitle && <p className="text-sm text-slate-500 dark:text-slate-400">{subtitle}</p>}
            </div>
          )}
          {children}
        </main>
      </div>
    </div>
  );
}
