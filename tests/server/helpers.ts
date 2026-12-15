import assert from 'node:assert/strict';
import type { Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { loadConfig, type AppConfig } from '../../server/config.js';
import { createApp, type AppInstance } from '../../server/app.js';

export const TEST_ADMIN_PASSWORD = 'Adm1nStr0ngPass!';
export const TEST_TEMP_PASSWORD = 'TempPassw0rd!';
export const TEST_USER_PASSWORD = 'Us3rStr0ngPass!';

export function testConfig(overrides: Partial<AppConfig> = {}): AppConfig {
  return loadConfig({
    nodeEnv: 'test',
    isProduction: false,
    host: '127.0.0.1',
    port: 0,
    databasePath: ':memory:',
    staticDir: 'dist-does-not-exist-in-tests',
    secureCookies: false,
    trustProxy: false,
    allowedOrigins: [],
    bcryptRounds: 4,
    defaultAdminUsername: 'admin',
    defaultAdminDisplayName: 'Administrator',
    defaultAdminPassword: 'admin123',
    loginMaxAttempts: 5,
    loginWindowMs: 15 * 60_000,
    loginLockMs: 15 * 60_000,
    loginIpMaxAttempts: 10_000,
    loginIpWindowMs: 15 * 60_000,
    apiRateLimitMax: 100_000,
    apiRateLimitWindowMs: 60_000,
    maxLocationsPerUser: 25,
    maxJsonBody: '256kb',
    ...overrides,
  });
}

export interface RawResponse {
  status: number;
  headers: Headers;
  body: any;
  text: string;
}

interface RequestOptions {
  body?: unknown;
  headers?: Record<string, string>;
  /** Set false to omit the CSRF header intentionally. */
  csrf?: boolean;
  csrfHeaderValue?: string;
}

const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS']);

export class TestClient {
  readonly server: TestServer;
  readonly cookies = new Map<string, string>();
  lastResponse: RawResponse | null = null;

  constructor(server: TestServer) {
    this.server = server;
  }

  cookieHeader(): string {
    return [...this.cookies.entries()].map(([name, value]) => `${name}=${value}`).join('; ');
  }

  private storeCookies(response: Response): void {
    const list =
      typeof response.headers.getSetCookie === 'function' ? response.headers.getSetCookie() : [];
    for (const line of list) {
      const [pair, ...attributes] = line.split(';');
      const index = pair.indexOf('=');
      if (index <= 0) continue;
      const name = pair.slice(0, index).trim();
      const value = pair.slice(index + 1).trim();
      const expired = attributes.some((attr) => /^\s*max-age=0\s*$/i.test(attr));
      if (!value || expired) this.cookies.delete(name);
      else this.cookies.set(name, value);
    }
  }

  async request(method: string, path: string, options: RequestOptions = {}): Promise<RawResponse> {
    const upper = method.toUpperCase();
    const headers: Record<string, string> = { ...(options.headers ?? {}) };
    let bodyText: string | undefined;
    if (options.body !== undefined) {
      if (typeof options.body === 'string') {
        bodyText = options.body;
      } else {
        bodyText = JSON.stringify(options.body);
        if (!Object.keys(headers).some((key) => key.toLowerCase() === 'content-type')) {
          headers['Content-Type'] = 'application/json';
        }
      }
    }
    if (!SAFE_METHODS.has(upper) && options.csrf !== false) {
      if (!this.cookies.has('ocl_csrf')) await this.getCsrf();
      const token = options.csrfHeaderValue ?? this.cookies.get('ocl_csrf') ?? '';
      if (!Object.keys(headers).some((key) => key.toLowerCase() === 'x-csrf-token')) {
        headers['X-CSRF-Token'] = token;
      }
    }
    const cookie = this.cookieHeader();
    if (cookie) headers.Cookie = cookie;
    const response = await fetch(`${this.server.baseUrl}${path}`, {
      method: upper,
      headers,
      body: bodyText,
      redirect: 'manual',
    });
    this.storeCookies(response);
    const text = await response.text();
    let parsed: unknown = null;
    if (text) {
      try {
        parsed = JSON.parse(text);
      } catch {
        parsed = text;
      }
    }
    const result: RawResponse = { status: response.status, headers: response.headers, body: parsed, text };
    this.lastResponse = result;
    return result;
  }

  get(path: string, options: RequestOptions = {}) {
    return this.request('GET', path, options);
  }
  post(path: string, body?: unknown, options: RequestOptions = {}) {
    return this.request('POST', path, { ...options, body });
  }
  patch(path: string, body?: unknown, options: RequestOptions = {}) {
    return this.request('PATCH', path, { ...options, body });
  }
  delete(path: string, options: RequestOptions = {}) {
    return this.request('DELETE', path, options);
  }

  async getCsrf(): Promise<string> {
    const response = await this.request('GET', '/api/auth/csrf');
    assert.equal(response.status, 200, `GET /api/auth/csrf failed: ${response.text}`);
    return response.body.csrfToken as string;
  }

  async login(username: string, password: string, remember = false): Promise<RawResponse> {
    return this.post('/api/auth/login', { username, password, remember });
  }

  async changePassword(currentPassword: string, newPassword: string): Promise<RawResponse> {
    return this.post('/api/auth/change-password', { currentPassword, newPassword });
  }

  async me(): Promise<RawResponse> {
    return this.get('/api/auth/me');
  }

  async logout(): Promise<RawResponse> {
    return this.post('/api/auth/logout');
  }
}

export interface TestServer {
  baseUrl: string;
  instance: AppInstance;
  config: AppConfig;
  client(): TestClient;
  close(): Promise<void>;
}

export async function startTestServer(overrides: Partial<AppConfig> = {}): Promise<TestServer> {
  const config = testConfig(overrides);
  const instance = await createApp({ config });
  const server = await new Promise<Server>((resolve, reject) => {
    const listener = instance.app.listen(0, '127.0.0.1', () => resolve(listener));
    listener.on('error', reject);
  });
  const address = server.address() as AddressInfo;
  const handle: TestServer = {
    baseUrl: `http://127.0.0.1:${address.port}`,
    instance,
    config,
    client: () => new TestClient(handle),
    async close() {
      await new Promise<void>((resolve) => {
        server.closeAllConnections?.();
        server.close(() => resolve());
      });
      instance.close();
    },
  };
  return handle;
}

/** Log in as the seeded admin and replace the forced default password. */
export async function loginAsAdmin(
  server: TestServer,
  newPassword = TEST_ADMIN_PASSWORD,
): Promise<TestClient> {
  const client = server.client();
  const initial = await client.login('admin', 'admin123');
  assert.equal(initial.status, 200, `admin login failed: ${initial.text}`);
  assert.equal(initial.body.user.mustChangePassword, true);
  const changed = await client.changePassword('admin123', newPassword);
  assert.equal(changed.status, 200, `admin password change failed: ${changed.text}`);
  assert.equal(changed.body.user.mustChangePassword, false);
  return client;
}

export interface ProvisionedUser {
  id: string;
  client: TestClient;
  username: string;
  password: string;
  user: any;
}

/** Create an account through the real API, then complete its forced password change. */
export async function provisionUser(
  admin: TestClient,
  input: {
    username: string;
    role?: 'SUPER_ADMIN' | 'ADMIN' | 'USER';
    permissions?: string[];
    displayName?: string;
    email?: string;
    finalPassword?: string;
  },
): Promise<ProvisionedUser> {
  const tempPassword = TEST_TEMP_PASSWORD;
  const finalPassword = input.finalPassword ?? TEST_USER_PASSWORD;
  const body: Record<string, unknown> = {
    username: input.username,
    displayName: input.displayName ?? input.username,
    role: input.role ?? 'USER',
    password: tempPassword,
    ...(input.email !== undefined ? { email: input.email } : {}),
    ...(input.permissions !== undefined ? { permissions: input.permissions } : {}),
  };
  const created = await admin.post('/api/admin/users', body);
  assert.equal(created.status, 201, `create user failed: ${created.text}`);
  const client = admin.server.client();
  const firstLogin = await client.login(input.username, tempPassword);
  assert.equal(firstLogin.status, 200, `first login failed: ${firstLogin.text}`);
  assert.equal(firstLogin.body.user.mustChangePassword, true);
  const changed = await client.changePassword(tempPassword, finalPassword);
  assert.equal(changed.status, 200, `forced password change failed: ${changed.text}`);
  return {
    id: created.body.user.id,
    client,
    username: input.username,
    password: finalPassword,
    user: changed.body.user,
  };
}
