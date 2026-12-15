/**
 * Thin same-origin API client.
 *
 * - Uses HttpOnly session cookies (credentials: 'same-origin').
 * - Sends the double-submit CSRF token from the readable `ocl_csrf` cookie
 *   as `X-CSRF-Token` on every state-changing request.
 * - Normalises API errors into {@link ApiError}; 401 responses broadcast an
 *   `ocl:unauthorized` event so the auth provider can return to the login page.
 */

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly details?: unknown;
  readonly retryAfterSeconds?: number;

  constructor(
    status: number,
    code: string,
    message: string,
    details?: unknown,
    retryAfterSeconds?: number,
  ) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.details = details;
    this.retryAfterSeconds = retryAfterSeconds;
  }
}

export function isApiError(error: unknown): error is ApiError {
  return error instanceof ApiError;
}

export const UNAUTHORIZED_EVENT = 'ocl:unauthorized';
export const CSRF_COOKIE_NAME = 'ocl_csrf';
export const CSRF_HEADER_NAME = 'X-CSRF-Token';
const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS']);

let memoryCsrfToken: string | null = null;

function readCookie(name: string): string | null {
  if (typeof document === 'undefined') return null;
  for (const part of document.cookie.split(';')) {
    const index = part.indexOf('=');
    if (index <= 0) continue;
    const key = part.slice(0, index).trim();
    if (key !== name) continue;
    try {
      return decodeURIComponent(part.slice(index + 1).trim()) || null;
    } catch {
      return part.slice(index + 1).trim() || null;
    }
  }
  return null;
}

export function setStoredCsrfToken(token: string | null): void {
  memoryCsrfToken = token;
}

export function getStoredCsrfToken(): string | null {
  return readCookie(CSRF_COOKIE_NAME) ?? memoryCsrfToken;
}

async function fetchFreshCsrfToken(): Promise<string> {
  let response: Response;
  try {
    response = await fetch('/api/auth/csrf', {
      method: 'GET',
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
      cache: 'no-store',
    });
  } catch {
    throw new ApiError(0, 'NETWORK_ERROR', 'Unable to reach the server. Check your connection and try again.');
  }
  if (!response.ok) {
    throw new ApiError(response.status, 'CSRF_FAILED', 'Could not establish a secure session. Refresh the page and try again.');
  }
  const data = (await response.json()) as { csrfToken?: unknown };
  if (typeof data.csrfToken !== 'string' || data.csrfToken.length < 16) {
    throw new ApiError(500, 'CSRF_FAILED', 'The server returned an invalid security token.');
  }
  memoryCsrfToken = data.csrfToken;
  return data.csrfToken;
}

export async function ensureCsrfToken(forceRefresh = false): Promise<string> {
  if (!forceRefresh) {
    const existing = readCookie(CSRF_COOKIE_NAME) ?? memoryCsrfToken;
    if (existing) return existing;
  }
  return fetchFreshCsrfToken();
}

function parseRetryAfter(response: Response, details: unknown): number | undefined {
  if (details && typeof details === 'object' && 'retryAfterSeconds' in details) {
    const value = Number((details as { retryAfterSeconds?: unknown }).retryAfterSeconds);
    if (Number.isFinite(value) && value > 0) return value;
  }
  const header = response.headers.get('Retry-After');
  if (header) {
    const value = Number(header);
    if (Number.isFinite(value) && value > 0) return value;
  }
  return undefined;
}

function isAbortError(error: unknown): boolean {
  return (
    typeof error === 'object' &&
    error !== null &&
    'name' in error &&
    (error as { name?: string }).name === 'AbortError'
  );
}

export interface ApiRequestOptions {
  method?: 'GET' | 'POST' | 'PATCH' | 'PUT' | 'DELETE';
  body?: unknown;
  signal?: AbortSignal;
  /** Do not broadcast the global unauthorized event (used by /auth/me and login). */
  suppressUnauthorizedEvent?: boolean;
}

export async function apiFetch<T>(path: string, options: ApiRequestOptions = {}): Promise<T> {
  const method = (options.method ?? 'GET').toUpperCase();
  const mutating = !SAFE_METHODS.has(method);
  let csrfRetry = 0;

  for (;;) {
    const headers: Record<string, string> = { Accept: 'application/json' };
    let body: string | undefined;
    if (options.body !== undefined) {
      headers['Content-Type'] = 'application/json';
      body = JSON.stringify(options.body);
    }
    if (mutating) {
      headers[CSRF_HEADER_NAME] = await ensureCsrfToken(csrfRetry > 0);
    }

    let response: Response;
    try {
      response = await fetch(path, {
        method,
        credentials: 'same-origin',
        headers,
        body,
        signal: options.signal,
        cache: 'no-store',
      });
    } catch (error) {
      if (isAbortError(error)) throw error;
      throw new ApiError(
        0,
        'NETWORK_ERROR',
        'Unable to reach the server. Check your connection and try again.',
      );
    }

    if (response.status === 204) return undefined as T;

    let data: unknown = null;
    const text = await response.text();
    if (text) {
      try {
        data = JSON.parse(text);
      } catch {
        data = null;
      }
    }

    if (response.ok) return data as T;

    const errorBody =
      data && typeof data === 'object' && 'error' in data
        ? (data as { error?: { code?: unknown; message?: unknown; details?: unknown } }).error
        : undefined;
    const code = typeof errorBody?.code === 'string' ? errorBody.code : 'REQUEST_FAILED';

    // A stale double-submit token can happen after the cookie is rotated in
    // another tab. Refresh once or twice from the server and retry.
    if (code === 'CSRF_FAILED' && mutating && csrfRetry < 2) {
      csrfRetry += 1;
      memoryCsrfToken = null;
      continue;
    }

    if (response.status === 401 && !options.suppressUnauthorizedEvent && typeof window !== 'undefined') {
      window.dispatchEvent(new Event(UNAUTHORIZED_EVENT));
    }

    const message =
      typeof errorBody?.message === 'string' && errorBody.message.trim()
        ? errorBody.message
        : `Request failed (${response.status}). Please try again.`;
    throw new ApiError(
      response.status,
      code,
      message,
      errorBody?.details,
      parseRetryAfter(response, errorBody?.details),
    );
  }
}

export function describeError(error: unknown, fallback = 'Something went wrong. Please try again.'): string {
  if (isApiError(error)) {
    if (error.code === 'NETWORK_ERROR') return error.message;
    return error.message || fallback;
  }
  if (error instanceof Error && error.message) return error.message;
  return fallback;
}
