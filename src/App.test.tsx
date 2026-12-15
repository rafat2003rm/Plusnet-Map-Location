// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import App from './App';
import { AuthProvider } from './auth/AuthContext';
import { UNAUTHORIZED_EVENT, setStoredCsrfToken } from './auth/api';
import {
  clearCsrfState,
  installBrowserStubs,
  installFetchMock,
} from './test-utils/apiMock';
import { makeAdminUser, makeDashboardData, makeSession, makeUser } from './test-utils/fixtures';

function unauthenticated(): { status: number; body: unknown } {
  return {
    status: 401,
    body: { error: { code: 'UNAUTHENTICATED', message: 'Authentication required.' } },
  };
}

function renderApp() {
  return render(
    <AuthProvider>
      <App />
    </AuthProvider>,
  );
}

function fillLogin(username: string, password: string, remember = false) {
  fireEvent.change(screen.getByLabelText('Username'), { target: { value: username } });
  fireEvent.change(screen.getByLabelText('Password'), { target: { value: password } });
  if (remember) fireEvent.click(screen.getByRole('checkbox'));
  fireEvent.click(screen.getByRole('button', { name: /^Sign in$/ }));
}

beforeEach(() => {
  installBrowserStubs();
  clearCsrfState();
  setStoredCsrfToken(null);
  window.localStorage.clear();
  window.sessionStorage.clear();
  window.history.replaceState({}, '', '/');
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  clearCsrfState();
  setStoredCsrfToken(null);
  window.history.replaceState({}, '', '/');
});

describe('App authentication guard', () => {
  it('redirects unauthenticated visitors to the login page without exposing default credentials', async () => {
    const mock = installFetchMock(({ url }) => {
      if (url === '/api/auth/me') return unauthenticated();
      return undefined;
    });
    window.history.replaceState({}, '', '/dashboard');
    renderApp();

    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeTruthy();
    await waitFor(() => expect(window.location.pathname).toBe('/login'));
    expect(document.body.textContent).not.toContain('admin123');
    expect(document.body.textContent).not.toMatch(/default password/i);

    // Empty submit is rejected client-side without hitting the login endpoint.
    fireEvent.click(screen.getByRole('button', { name: /^Sign in$/ }));
    expect((await screen.findByRole('alert')).textContent).toContain(
      'Enter your username and password.',
    );
    expect(mock.calls.some((call) => call.url === '/api/auth/login')).toBe(false);
  });

  it('signs in, restores the intended route and signs out with a rotated CSRF token', async () => {
    const superAdmin = makeUser({
      id: 'root-1',
      username: 'root',
      displayName: 'Root Admin',
      role: 'SUPER_ADMIN',
    });
    const mock = installFetchMock(({ url, method }) => {
      if (url === '/api/auth/me') return unauthenticated();
      if (url === '/api/auth/csrf' && method === 'GET') {
        return { status: 200, body: { csrfToken: 'csrf-login-token-1234567890' } };
      }
      if (url === '/api/auth/login' && method === 'POST') {
        return {
          status: 200,
          body: {
            user: superAdmin,
            session: makeSession({ remember: true, csrfToken: 'csrf-session-token-1234567890' }),
          },
        };
      }
      if (url === '/api/admin/dashboard' && method === 'GET') {
        return { status: 200, body: makeDashboardData() };
      }
      if (url === '/api/auth/logout' && method === 'POST') return { status: 204 };
      return undefined;
    });

    window.history.replaceState({}, '', '/dashboard');
    renderApp();
    await screen.findByRole('heading', { name: 'Sign in' });

    fillLogin('root', 'CorrectHorse1', true);

    expect(await screen.findByText('Total saved locations')).toBeTruthy();
    expect(screen.getByText('12')).toBeTruthy();
    await waitFor(() => expect(window.location.pathname).toBe('/dashboard'));

    const loginCall = mock.calls.find((call) => call.url === '/api/auth/login');
    expect(loginCall?.headers['x-csrf-token']).toBe('csrf-login-token-1234567890');
    expect(loginCall?.body).toEqual({
      username: 'root',
      password: 'CorrectHorse1',
      remember: true,
    });

    fireEvent.click(screen.getByRole('button', { name: /Sign out/i }));

    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeTruthy();
    await waitFor(() => expect(window.location.pathname).toBe('/login'));

    const logoutCall = mock.calls.find((call) => call.url === '/api/auth/logout');
    expect(logoutCall?.method).toBe('POST');
    expect(logoutCall?.headers['x-csrf-token']).toBe('csrf-session-token-1234567890');
  });

  it('shows API errors for invalid credentials and locks the form after a 429', async () => {
    let loginAttempts = 0;
    installFetchMock(({ url, method }) => {
      if (url === '/api/auth/me') return unauthenticated();
      if (url === '/api/auth/csrf') {
        return { status: 200, body: { csrfToken: 'csrf-login-token-1234567890' } };
      }
      if (url === '/api/auth/login' && method === 'POST') {
        loginAttempts += 1;
        if (loginAttempts === 1) {
          return {
            status: 401,
            body: { error: { code: 'INVALID_CREDENTIALS', message: 'Invalid username or password.' } },
          };
        }
        return {
          status: 429,
          headers: { 'Retry-After': '60' },
          body: {
            error: {
              code: 'LOGIN_LOCKED',
              message: 'Too many failed sign-in attempts. Please try again later.',
              details: { retryAfterSeconds: 60 },
            },
          },
        };
      }
      return undefined;
    });

    renderApp();
    await screen.findByRole('heading', { name: 'Sign in' });
    fillLogin('jane', 'WrongPassword1');

    expect((await screen.findByRole('alert')).textContent).toContain(
      'Invalid username or password.',
    );
    expect((screen.getByLabelText('Password') as HTMLInputElement).value).toBe('');
    expect(window.location.pathname).toBe('/login');

    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'WrongPassword2' } });
    fireEvent.click(screen.getByRole('button', { name: /^Sign in$/ }));

    const lockedButton = await screen.findByRole('button', { name: /Locked \(1 minute\)/ });
    expect((lockedButton as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByRole('alert').textContent).toContain(
      'Too many failed attempts. Try again in 1 minute.',
    );
    expect(loginAttempts).toBe(2);
  });

  it('forces a temporary-password user to change password before opening the intended admin page', async () => {
    const adminForced = makeAdminUser({
      id: 'admin-1',
      username: 'admin',
      displayName: 'Administrator',
      role: 'SUPER_ADMIN',
      mustChangePassword: true,
    });
    const adminReady = makeAdminUser({
      ...adminForced,
      mustChangePassword: false,
      passwordChangedAt: Date.now(),
    });
    const mock = installFetchMock(({ url, method }) => {
      if (url === '/api/auth/me') return unauthenticated();
      if (url === '/api/auth/csrf') {
        return { status: 200, body: { csrfToken: 'csrf-login-token-1234567890' } };
      }
      if (url === '/api/auth/login' && method === 'POST') {
        return {
          status: 200,
          body: {
            user: adminForced,
            session: makeSession({ csrfToken: 'csrf-after-login-1234567890' }),
          },
        };
      }
      if (url === '/api/auth/change-password' && method === 'POST') {
        return {
          status: 200,
          body: {
            user: adminReady,
            session: makeSession({ csrfToken: 'csrf-after-change-1234567890' }),
          },
        };
      }
      if (url === '/api/admin/users' && method === 'GET') {
        return { status: 200, body: { users: [adminReady, makeAdminUser({ id: 'u2', username: 'bob' })] } };
      }
      return undefined;
    });

    window.history.replaceState({}, '', '/users');
    renderApp();
    await screen.findByRole('heading', { name: 'Sign in' });

    fillLogin('admin', 'admin123');

    expect(await screen.findByRole('heading', { name: 'Change your password' })).toBeTruthy();
    await waitFor(() => expect(window.location.pathname).toBe('/change-password'));
    // The admin page is not reachable while the temporary password is active.
    expect(screen.queryByRole('heading', { name: 'User management' })).toBeNull();
    expect(mock.calls.some((call) => call.url.startsWith('/api/admin/users'))).toBe(false);

    const current = screen.getByLabelText('Temporary / current password');
    const next = screen.getByLabelText('New password');
    const confirm = screen.getByLabelText('Confirm new password');

    fireEvent.change(current, { target: { value: 'admin123' } });
    fireEvent.change(next, { target: { value: 'NewStrongPass1' } });
    fireEvent.change(confirm, { target: { value: 'NewStrongPass2' } });
    fireEvent.click(screen.getByRole('button', { name: /Save password & continue/i }));
    expect((await screen.findByRole('alert')).textContent).toContain(
      'The new password and confirmation do not match.',
    );
    expect(mock.calls.some((call) => call.url === '/api/auth/change-password')).toBe(false);

    fireEvent.change(confirm, { target: { value: 'NewStrongPass1' } });
    fireEvent.click(screen.getByRole('button', { name: /Save password & continue/i }));

    await waitFor(() => expect(window.location.pathname).toBe('/users'));
    expect(await screen.findByRole('heading', { level: 1, name: 'User management' })).toBeTruthy();
    expect(await screen.findByText('Create user')).toBeTruthy();
    expect(screen.getByText(/@bob/)).toBeTruthy();

    const loginCall = mock.calls.find((call) => call.url === '/api/auth/login');
    expect(loginCall?.body).toEqual({ username: 'admin', password: 'admin123', remember: false });
    expect(loginCall?.headers['x-csrf-token']).toBe('csrf-login-token-1234567890');
    const changeCall = mock.calls.find((call) => call.url === '/api/auth/change-password');
    expect(changeCall?.headers['x-csrf-token']).toBe('csrf-after-login-1234567890');
    expect(changeCall?.body).toEqual({
      currentPassword: 'admin123',
      newPassword: 'NewStrongPass1',
    });
    // The post-change session token is now used for subsequent mutations.
    expect(changeCall?.method).toBe('POST');
  });

  it('blocks routes the user lacks permission for and renders a not-found state for unknown routes', async () => {
    const regularUser = makeUser({ id: 'user-7', username: 'jane', displayName: 'Jane Doe' });
    const mock = installFetchMock(({ url }) => {
      if (url === '/api/auth/me') {
        return {
          status: 200,
          body: { user: regularUser, session: makeSession() },
        };
      }
      if (url === '/api/locations?scope=mine') return { status: 200, body: { locations: [] } };
      return undefined;
    });

    window.history.replaceState({}, '', '/users');
    renderApp();

    expect(await screen.findByText('You do not have access to this page')).toBeTruthy();
    expect(screen.queryByRole('link', { name: 'Users' })).toBeNull();
    expect(screen.queryByRole('link', { name: 'Dashboard' })).toBeNull();
    expect(screen.queryByRole('link', { name: 'Activity' })).toBeNull();
    expect(screen.getAllByRole('link', { name: 'Map' }).length).toBeGreaterThan(0);
    expect(mock.calls.some((call) => call.url.startsWith('/api/admin/users'))).toBe(false);

    // The user can return to the map workspace (setup guide shown without a Maps key).
    fireEvent.click(screen.getByRole('button', { name: 'Go to the map' }));
    expect(await screen.findByText('Add your Google Maps API key')).toBeTruthy();
    await waitFor(() => expect(window.location.pathname).toBe('/'));
    expect(screen.getByRole('button', { name: /Account menu — Jane Doe/i })).toBeTruthy();
    expect(mock.calls.some((call) => call.url === '/api/locations?scope=mine')).toBe(true);

    // Unknown routes show a friendly 404 inside the shell.
    act(() => {
      window.history.pushState({}, '', '/does-not-exist');
      window.dispatchEvent(new PopStateEvent('popstate'));
    });
    expect(await screen.findByText('404')).toBeTruthy();
    expect(screen.getAllByRole('heading', { name: 'Page not found' }).length).toBeGreaterThan(0);
  });

  it('returns to the login page on a 401 event and restores the page after re-authentication', async () => {
    const regularUser = makeUser({ id: 'user-7', username: 'jane', displayName: 'Jane Doe' });
    let loggedOut = false;
    installFetchMock(({ url, method }) => {
      if (url === '/api/auth/me') {
        if (!loggedOut) return { status: 200, body: { user: regularUser, session: makeSession() } };
        return unauthenticated();
      }
      if (url === '/api/auth/csrf') {
        return { status: 200, body: { csrfToken: 'csrf-login-token-1234567890' } };
      }
      if (url === '/api/auth/login' && method === 'POST') {
        loggedOut = false;
        return {
          status: 200,
          body: { user: regularUser, session: makeSession({ csrfToken: 'csrf-new-session-1234567890' }) },
        };
      }
      return undefined;
    });

    window.history.replaceState({}, '', '/profile');
    renderApp();
    expect(await screen.findByText('Your permissions')).toBeTruthy();

    act(() => {
      window.dispatchEvent(new Event(UNAUTHORIZED_EVENT));
    });

    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeTruthy();
    expect(screen.getByRole('status').textContent).toContain('Your session has expired');
    await waitFor(() => expect(window.location.pathname).toBe('/login'));

    loggedOut = true;
    fillLogin('jane', 'CorrectHorse1');
    expect(await screen.findByText('Your permissions')).toBeTruthy();
    await waitFor(() => expect(window.location.pathname).toBe('/profile'));
  });
});
