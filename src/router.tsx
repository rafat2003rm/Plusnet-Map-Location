import { useCallback, useEffect, useState } from 'react';

export interface RouterState {
  /** Current pathname (no query string or hash). */
  path: string;
  navigate: (to: string, options?: { replace?: boolean }) => void;
}

export function normalizePath(pathname: string): string {
  if (!pathname || pathname === '/') return '/';
  const trimmed = pathname.replace(/\/+$/, '');
  return trimmed === '' ? '/' : trimmed;
}

/**
 * Minimal history-based router — enough for the handful of app routes and
 * compatible with the Express SPA fallback on deep links / refresh.
 */
export function useRouter(): RouterState {
  const [path, setPath] = useState(() =>
    typeof window === 'undefined' ? '/' : normalizePath(window.location.pathname),
  );

  useEffect(() => {
    const onPopState = () => setPath(normalizePath(window.location.pathname));
    window.addEventListener('popstate', onPopState);
    return () => window.removeEventListener('popstate', onPopState);
  }, []);

  const navigate = useCallback((to: string, options: { replace?: boolean } = {}) => {
    const target = to.startsWith('/') ? to : `/${to}`;
    try {
      if (options.replace) window.history.replaceState({}, '', target);
      else window.history.pushState({}, '', target);
    } catch {
      window.location.assign(target);
      return;
    }
    setPath(normalizePath(target.split(/[?#]/)[0] ?? '/'));
    window.scrollTo({ top: 0, behavior: 'auto' });
  }, []);

  return { path, navigate };
}
