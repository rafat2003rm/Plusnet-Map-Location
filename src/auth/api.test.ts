// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  ApiError,
  UNAUTHORIZED_EVENT,
  apiFetch,
  ensureCsrfToken,
  getStoredCsrfToken,
  setStoredCsrfToken,
} from './api';
import { clearCsrfState, installFetchMock } from '../test-utils/apiMock';

beforeEach(() => {
  clearCsrfState();
  setStoredCsrfToken(null);
});

afterEach(() => {
  clearCsrfState();
  setStoredCsrfToken(null);
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('apiFetch', () => {
  it('sends GET requests with same-origin credentials and no CSRF header', async () => {
    const mock = installFetchMock(({ url, method }) => {
      expect(method).toBe('GET');
      if (url === '/api/locations?scope=mine') return { status: 200, body: { locations: [] } };
      return undefined;
    });

    const result = await apiFetch<{ locations: unknown[] }>('/api/locations?scope=mine');
    expect(result).toEqual({ locations: [] });
    expect(mock.calls).toHaveLength(1);
    expect(mock.calls[0].headers['x-csrf-token']).toBeUndefined();
    expect(mock.calls[0].headers.accept).toBe('application/json');
    const init = mock.fetch.mock.calls[0][1] as RequestInit;
    expect(init.credentials).toBe('same-origin');
    expect(init.cache).toBe('no-store');
  });

  it('fetches a CSRF token before the first mutating request and caches it', async () => {
    const mock = installFetchMock(({ url, method, headers, body }) => {
      if (url === '/api/auth/csrf' && method === 'GET') {
        return { status: 200, body: { csrfToken: 'fresh-csrf-token-1234567890' } };
      }
      if (url === '/api/auth/login' && method === 'POST') {
        if (headers['x-csrf-token'] !== 'fresh-csrf-token-1234567890') {
          return {
            status: 403,
            body: { error: { code: 'CSRF_FAILED', message: 'Invalid CSRF token.' } },
          };
        }
        expect(body).toEqual({ username: 'jane', password: 'secret', remember: false });
        expect(headers['content-type']).toBe('application/json');
        return { status: 200, body: { user: { id: 'u1' }, session: {} } };
      }
      return undefined;
    });

    const result = await apiFetch<{ user: { id: string } }>('/api/auth/login', {
      method: 'POST',
      body: { username: 'jane', password: 'secret', remember: false },
    });
    expect(result.user.id).toBe('u1');
    expect(mock.calls.map((call) => `${call.method} ${call.url}`)).toEqual([
      'GET /api/auth/csrf',
      'POST /api/auth/login',
    ]);
    expect(getStoredCsrfToken()).toBe('fresh-csrf-token-1234567890');
  });

  it('reads the CSRF token from the readable cookie without an extra request', async () => {
    document.cookie = 'ocl_csrf=cookie-token-abcdefghijk; path=/';
    const mock = installFetchMock(({ url, method, headers }) => {
      if (url === '/api/locations' && method === 'POST') {
        expect(headers['x-csrf-token']).toBe('cookie-token-abcdefghijk');
        return { status: 201, body: { location: { id: 'loc-9' } } };
      }
      return undefined;
    });

    await apiFetch('/api/locations', { method: 'POST', body: { title: 'Test' } });
    expect(mock.calls).toHaveLength(1);
    expect(await ensureCsrfToken()).toBe('cookie-token-abcdefghijk');
  });

  it('refreshes a stale CSRF token once and retries the mutating request', async () => {
    document.cookie = 'ocl_csrf=stale-token-abcdefghijk; path=/';
    let csrfCounter = 0;
    const mock = installFetchMock(({ url, method, headers }) => {
      if (url === '/api/auth/csrf') {
        csrfCounter += 1;
        return { status: 200, body: { csrfToken: `renewed-csrf-token-${csrfCounter}-abcdef` } };
      }
      if (url === '/api/locations/exports' && method === 'POST') {
        if (headers['x-csrf-token'] !== 'renewed-csrf-token-1-abcdef') {
          return {
            status: 403,
            body: { error: { code: 'CSRF_FAILED', message: 'Security token expired.' } },
          };
        }
        return { status: 204 };
      }
      return undefined;
    });

    await expect(
      apiFetch('/api/locations/exports', {
        method: 'POST',
        body: { format: 'csv', count: 2, scope: 'mine' },
      }),
    ).resolves.toBeUndefined();
    expect(mock.calls.map((call) => `${call.method} ${call.url}`)).toEqual([
      'POST /api/locations/exports',
      'GET /api/auth/csrf',
      'POST /api/locations/exports',
    ]);
    expect(mock.calls[0].headers['x-csrf-token']).toBe('stale-token-abcdefghijk');
    expect(mock.calls[2].headers['x-csrf-token']).toBe('renewed-csrf-token-1-abcdef');
  });

  it('surfaces structured API errors with status, code, message and retry details', async () => {
    document.cookie = 'ocl_csrf=error-test-token-1234567890; path=/';
    installFetchMock(({ url }) => {
      if (url === '/api/auth/login') {
        return {
          status: 429,
          headers: { 'Retry-After': '120' },
          body: {
            error: {
              code: 'LOGIN_LOCKED',
              message: 'Too many failed sign-in attempts. Try again later.',
              details: { retryAfterSeconds: 90 },
            },
          },
        };
      }
      if (url === '/api/x') {
        return {
          status: 503,
          headers: { 'Retry-After': '45' },
          body: { error: { code: 'UNAVAILABLE', message: 'Service busy.' } },
        };
      }
      if (url === '/api/html') return { status: 500, body: '<html>oops</html>' };
      return undefined;
    });

    await expect(apiFetch('/api/auth/login', { method: 'POST', body: {} })).rejects.toMatchObject({
      name: 'ApiError',
      status: 429,
      code: 'LOGIN_LOCKED',
      message: 'Too many failed sign-in attempts. Try again later.',
      retryAfterSeconds: 90,
    });

    await expect(apiFetch('/api/x')).rejects.toMatchObject({
      status: 503,
      code: 'UNAVAILABLE',
      retryAfterSeconds: 45,
    });

    await expect(apiFetch('/api/html')).rejects.toMatchObject({
      status: 500,
      code: 'REQUEST_FAILED',
      message: 'Request failed (500). Please try again.',
    });
  });

  it('maps network failures to a status-0 NETWORK_ERROR ApiError', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => {
        throw new TypeError('Failed to fetch');
      }),
    );
    const error = await apiFetch('/api/health').catch((caught: unknown) => caught);
    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({
      status: 0,
      code: 'NETWORK_ERROR',
      message: 'Unable to reach the server. Check your connection and try again.',
    });
  });

  it('broadcasts ocl:unauthorized on 401 unless suppressed', async () => {
    installFetchMock(({ url }) => {
      if (url === '/api/locations') {
        return { status: 401, body: { error: { code: 'UNAUTHENTICATED', message: 'Sign in required.' } } };
      }
      if (url === '/api/auth/me') {
        return { status: 401, body: { error: { code: 'UNAUTHENTICATED', message: 'Sign in required.' } } };
      }
      if (url === '/api/admin/dashboard') {
        return { status: 403, body: { error: { code: 'FORBIDDEN', message: 'Not allowed.' } } };
      }
      return undefined;
    });

    const listener = vi.fn();
    window.addEventListener(UNAUTHORIZED_EVENT, listener);

    await expect(apiFetch('/api/locations')).rejects.toMatchObject({ status: 401 });
    expect(listener).toHaveBeenCalledTimes(1);

    await expect(
      apiFetch('/api/auth/me', { suppressUnauthorizedEvent: true }),
    ).rejects.toMatchObject({ status: 401 });
    expect(listener).toHaveBeenCalledTimes(1);

    await expect(apiFetch('/api/admin/dashboard')).rejects.toMatchObject({ status: 403 });
    expect(listener).toHaveBeenCalledTimes(1);

    window.removeEventListener(UNAUTHORIZED_EVENT, listener);
  });

  it('handles 204 responses with an empty body', async () => {
    document.cookie = 'ocl_csrf=delete-test-token-1234567890; path=/';
    installFetchMock(({ url, method }) => {
      if (url === '/api/locations/loc-1' && method === 'DELETE') return { status: 204 };
      return undefined;
    });
    await expect(apiFetch('/api/locations/loc-1', { method: 'DELETE' })).resolves.toBeUndefined();
  });
});
