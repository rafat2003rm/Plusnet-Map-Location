import { useEffect, useRef, useState } from 'react';
import type { PublicUser } from '../../shared/auth';
import { initialsFor, roleLabel } from '../lib/adminFormat';
import { getNavItems, isNavActive, roleBadgeClass } from './navigation';
import { ChevronDownIcon, LogOutIcon } from './icons';

interface AccountMenuProps {
  user: PublicUser;
  path: string;
  onNavigate: (to: string) => void;
  onLogout: () => void;
  /** Compact circular avatar trigger for the map header. */
  compact?: boolean;
}

/**
 * Account dropdown: identity, role, permission-filtered navigation and sign
 * out. Rendered inside a floating header (compact) or the mobile top bar.
 */
export function AccountMenu({ user, path, onNavigate, onLogout, compact = false }: AccountMenuProps) {
  const [open, setOpen] = useState(false);
  const rootRef = useRef<HTMLDivElement>(null);
  const items = getNavItems((permission) => user.role === 'SUPER_ADMIN' || user.permissions.includes(permission));

  useEffect(() => {
    if (!open) return undefined;
    const onPointerDown = (event: PointerEvent | MouseEvent) => {
      if (rootRef.current && !rootRef.current.contains(event.target as Node)) setOpen(false);
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setOpen(false);
    };
    document.addEventListener('pointerdown', onPointerDown);
    document.addEventListener('mousedown', onPointerDown);
    window.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('pointerdown', onPointerDown);
      document.removeEventListener('mousedown', onPointerDown);
      window.removeEventListener('keydown', onKeyDown);
    };
  }, [open]);

  return (
    <div ref={rootRef} className="relative">
      {compact ? (
        <button
          type="button"
          onClick={() => setOpen((value) => !value)}
          aria-haspopup="menu"
          aria-expanded={open}
          aria-label={`Account menu — ${user.displayName}`}
          title={`${user.displayName} (@${user.username})`}
          className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full border border-slate-200/70 bg-white/90 text-xs font-bold text-white shadow-lift backdrop-blur-xl transition hover:scale-105 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-700/60 dark:bg-slate-900/85"
        >
          <span className="flex h-8 w-8 items-center justify-center rounded-full bg-gradient-to-br from-slate-800 to-slate-600 text-[11px] tracking-wide dark:from-blue-500 dark:to-cyan-400">
            {initialsFor(user.displayName)}
          </span>
        </button>
      ) : (
        <button
          type="button"
          onClick={() => setOpen((value) => !value)}
          aria-haspopup="menu"
          aria-expanded={open}
          aria-label={`Account menu — ${user.displayName}`}
          className="flex h-11 items-center gap-2.5 rounded-full border border-slate-200/80 bg-white/90 px-1.5 py-1 shadow-sm transition hover:bg-white focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-700/70 dark:bg-slate-900/85 dark:hover:bg-slate-900"
        >
          <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-gradient-to-br from-slate-800 to-slate-600 text-[11px] font-bold tracking-wide text-white dark:from-blue-500 dark:to-cyan-400">
            {initialsFor(user.displayName)}
          </span>
          <span className="hidden min-w-0 text-left leading-tight sm:block">
            <span className="block max-w-[9rem] truncate text-xs font-bold text-slate-800 dark:text-slate-100">
              {user.displayName}
            </span>
            <span className="block text-[10px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">
              {roleLabel(user.role)}
            </span>
          </span>
          <ChevronDownIcon className={`mr-1.5 h-4 w-4 shrink-0 text-slate-400 transition ${open ? 'rotate-180' : ''}`} />
        </button>
      )}

      {open && (
        <div
          role="menu"
          aria-label="Account menu"
          className="animate-fade-up absolute right-0 top-full z-50 mt-2 w-72 overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-panel dark:border-slate-700 dark:bg-slate-900"
        >
          <div className="flex items-center gap-3 border-b border-slate-100 px-4 py-3.5 dark:border-slate-800">
            <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-gradient-to-br from-slate-800 to-slate-600 text-xs font-bold text-white dark:from-blue-500 dark:to-cyan-400">
              {initialsFor(user.displayName)}
            </span>
            <div className="min-w-0">
              <p className="truncate text-sm font-bold text-slate-900 dark:text-white">{user.displayName}</p>
              <p className="truncate text-xs text-slate-500 dark:text-slate-400">@{user.username}</p>
              <span
                className={`mt-1 inline-flex rounded-full px-2 py-0.5 text-[10px] font-bold uppercase tracking-wide ring-1 ${roleBadgeClass(user.role)}`}
              >
                {roleLabel(user.role)}
              </span>
            </div>
          </div>
          <div className="p-1.5">
            {items.map((item) => {
              const Icon = item.icon;
              const active = isNavActive(path, item.href);
              return (
                <a
                  key={item.href}
                  href={item.href}
                  role="menuitem"
                  aria-current={active ? 'page' : undefined}
                  onClick={(event) => {
                    event.preventDefault();
                    setOpen(false);
                    onNavigate(item.href);
                  }}
                  className={`flex items-center gap-2.5 rounded-xl px-3 py-2 text-sm font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 ${
                    active
                      ? 'bg-blue-50 text-blue-700 dark:bg-blue-950/50 dark:text-blue-300'
                      : 'text-slate-600 hover:bg-slate-50 hover:text-slate-900 dark:text-slate-300 dark:hover:bg-slate-800 dark:hover:text-white'
                  }`}
                >
                  <Icon className="h-[18px] w-[18px] shrink-0" />
                  {item.label}
                </a>
              );
            })}
          </div>
          <div className="border-t border-slate-100 p-1.5 dark:border-slate-800">
            <button
              type="button"
              role="menuitem"
              onClick={() => {
                setOpen(false);
                onLogout();
              }}
              className="flex w-full items-center gap-2.5 rounded-xl px-3 py-2 text-left text-sm font-semibold text-rose-600 transition hover:bg-rose-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-500 dark:text-rose-400 dark:hover:bg-rose-950/40"
            >
              <LogOutIcon className="h-[18px] w-[18px] shrink-0" />
              Sign out
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
