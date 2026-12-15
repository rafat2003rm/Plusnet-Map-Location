import { vi } from 'vitest';

export interface MockRequest {
  url: string;
  method: string;
  headers: Record<string, string>;
  body: unknown;
  rawBody: string | undefined;
}

export interface MockReply {
  status?: number;
  body?: unknown;
  headers?: Record<string, string>;
}

export type MockHandler = (
  request: MockRequest,
) => MockReply | undefined | Promise<MockReply | undefined>;

/** Minimal Response stand-in that works in jsdom without relying on undici globals. */
export function makeResponse(status = 200, body?: unknown, headers: Record<string, string> = {}): Response {
  const text =
    body === undefined || status === 204 ? '' : typeof body === 'string' ? body : JSON.stringify(body);
  const lower = Object.fromEntries(Object.entries(headers).map(([key, value]) => [key.toLowerCase(), value]));
  return {
    status,
    ok: status >= 200 && status < 300,
    async text() {
      return text;
    },
    async json() {
      return text ? (JSON.parse(text) as unknown) : null;
    },
    headers: {
      get: (name: string) => lower[name.toLowerCase()] ?? null,
    },
  } as unknown as Response;
}

export interface FetchMock {
  calls: MockRequest[];
  fetch: ReturnType<typeof vi.fn>;
}

/** Install a `fetch` stub backed by a request handler, recording every call. */
export function installFetchMock(handler: MockHandler): FetchMock {
  const calls: MockRequest[] = [];
  const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url =
      typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
    const method = (init?.method ?? 'GET').toUpperCase();
    const headers: Record<string, string> = {};
    if (init?.headers) {
      if (init.headers instanceof Headers) {
        init.headers.forEach((value, key) => {
          headers[key.toLowerCase()] = value;
        });
      } else {
        for (const [key, value] of Object.entries(init.headers as Record<string, string>)) {
          headers[key.toLowerCase()] = String(value);
        }
      }
    }
    const rawBody = typeof init?.body === 'string' ? init.body : undefined;
    let body: unknown;
    if (rawBody !== undefined) {
      try {
        body = JSON.parse(rawBody);
      } catch {
        body = rawBody;
      }
    }
    const request: MockRequest = { url, method, headers, body, rawBody };
    calls.push(request);
    const reply = await handler(request);
    if (!reply) throw new Error(`Unhandled fetch mock request: ${method} ${url}`);
    return makeResponse(reply.status ?? 200, reply.body, reply.headers);
  });
  vi.stubGlobal('fetch', fetchMock);
  return { calls, fetch: fetchMock };
}

/** Remove the readable CSRF cookie and clear any cached token between tests. */
export function clearCsrfState(): void {
  document.cookie = 'ocl_csrf=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
}

/** Install browser APIs jsdom lacks (matchMedia, scrollTo) needed by theme/router code. */
export function installBrowserStubs(): void {
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    configurable: true,
    value: vi.fn().mockImplementation((query: string) => ({
      matches: false,
      media: query,
      onchange: null,
      addListener: vi.fn(),
      removeListener: vi.fn(),
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      dispatchEvent: vi.fn(),
    })),
  });
  window.scrollTo = vi.fn() as unknown as typeof window.scrollTo;
}
