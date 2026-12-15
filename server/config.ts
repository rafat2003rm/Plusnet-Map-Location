import path from 'node:path';

export type NodeEnv = 'development' | 'test' | 'production';

export interface AppConfig {
  nodeEnv: NodeEnv;
  isProduction: boolean;
  host: string;
  port: number;
  databasePath: string;
  staticDir: string;
  secureCookies: boolean;
  trustProxy: boolean;
  allowedOrigins: string[];
  sessionCookieName: string;
  csrfCookieName: string;
  csrfHeaderName: string;
  sessionAbsoluteMs: number;
  sessionIdleMs: number;
  rememberAbsoluteMs: number;
  rememberIdleMs: number;
  sessionTouchIntervalMs: number;
  bcryptRounds: number;
  defaultAdminUsername: string;
  defaultAdminPassword: string;
  defaultAdminDisplayName: string;
  loginMaxAttempts: number;
  loginWindowMs: number;
  loginLockMs: number;
  loginIpMaxAttempts: number;
  loginIpWindowMs: number;
  apiRateLimitMax: number;
  apiRateLimitWindowMs: number;
  maxLocationsPerUser: number;
  maxJsonBody: string;
  enableHsts: boolean;
}

const MINUTE = 60_000;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;

function envString(name: string): string | undefined {
  const value = process.env[name];
  return value === undefined || value.trim() === '' ? undefined : value.trim();
}

function envInt(name: string, fallback: number): number {
  const raw = envString(name);
  if (!raw) return fallback;
  const parsed = Number(raw);
  if (!Number.isFinite(parsed) || !Number.isInteger(parsed)) {
    throw new Error(`Environment variable ${name} must be an integer.`);
  }
  return parsed;
}

function envBool(name: string, fallback: boolean): boolean {
  const raw = envString(name);
  if (!raw) return fallback;
  if (['1', 'true', 'yes', 'on'].includes(raw.toLowerCase())) return true;
  if (['0', 'false', 'no', 'off'].includes(raw.toLowerCase())) return false;
  throw new Error(`Environment variable ${name} must be true or false.`);
}

function parseNodeEnv(): NodeEnv {
  const raw = (envString('NODE_ENV') ?? 'development').toLowerCase();
  if (raw === 'production' || raw === 'test' || raw === 'development') return raw;
  throw new Error('NODE_ENV must be development, test or production.');
}

export function loadConfig(overrides: Partial<AppConfig> = {}): AppConfig {
  const nodeEnv = parseNodeEnv();
  const isProduction = nodeEnv === 'production';
  const isTest = nodeEnv === 'test';

  const configuredPassword = envString('DEFAULT_ADMIN_PASSWORD');
  const defaultAdminPassword = configuredPassword ?? (isProduction ? '' : 'admin123');
  if (isProduction) {
    if (!defaultAdminPassword) {
      throw new Error(
        'DEFAULT_ADMIN_PASSWORD must be set before starting in production (used only when seeding the first Super Admin).',
      );
    }
    if (
      defaultAdminPassword === 'admin123' &&
      !envBool('ALLOW_INSECURE_DEFAULT_ADMIN', false)
    ) {
      throw new Error(
        'Refusing to seed the default "admin123" password in production. Set a strong DEFAULT_ADMIN_PASSWORD.',
      );
    }
  }

  const port = envInt('PORT', 8787);
  if (port < 1 || port > 65_535) throw new Error('PORT must be between 1 and 65535.');

  const bcryptRounds = envInt('BCRYPT_ROUNDS', isTest ? 4 : 12);
  if (bcryptRounds < 4 || bcryptRounds > 15) {
    throw new Error('BCRYPT_ROUNDS must be between 4 and 15.');
  }

  const sessionAbsoluteMs = envInt('SESSION_ABSOLUTE_MINUTES', 8 * 60) * MINUTE;
  const sessionIdleMs = envInt('SESSION_IDLE_MINUTES', 30) * MINUTE;
  const rememberAbsoluteMs = envInt('REMEMBER_ABSOLUTE_DAYS', 7) * DAY;
  const rememberIdleMs = envInt('REMEMBER_IDLE_HOURS', 24) * HOUR;

  const allowedOrigins = (envString('ALLOWED_ORIGINS') ?? '')
    .split(',')
    .map((value) => value.trim())
    .filter(Boolean);

  const staticDir = path.resolve(envString('STATIC_DIR') ?? 'dist');
  const databasePath =
    envString('DATABASE_PATH') ?? (isTest ? ':memory:' : path.resolve('data', 'location-finder.sqlite'));

  const secureCookies = envBool('SESSION_COOKIE_SECURE', isProduction);

  return {
    nodeEnv,
    isProduction,
    host: envString('HOST') ?? '127.0.0.1',
    port,
    databasePath,
    staticDir,
    secureCookies,
    trustProxy: envBool('TRUST_PROXY', false),
    allowedOrigins,
    sessionCookieName: 'ocl_session',
    csrfCookieName: 'ocl_csrf',
    csrfHeaderName: 'x-csrf-token',
    sessionAbsoluteMs,
    sessionIdleMs,
    rememberAbsoluteMs,
    rememberIdleMs,
    sessionTouchIntervalMs: 60_000,
    bcryptRounds,
    defaultAdminUsername: envString('DEFAULT_ADMIN_USERNAME') ?? 'admin',
    defaultAdminPassword,
    defaultAdminDisplayName: envString('DEFAULT_ADMIN_DISPLAY_NAME') ?? 'Administrator',
    loginMaxAttempts: envInt('LOGIN_MAX_ATTEMPTS', 5),
    loginWindowMs: envInt('LOGIN_WINDOW_MINUTES', 15) * MINUTE,
    loginLockMs: envInt('LOGIN_LOCK_MINUTES', 15) * MINUTE,
    loginIpMaxAttempts: envInt('LOGIN_IP_MAX_ATTEMPTS', 30),
    loginIpWindowMs: envInt('LOGIN_IP_WINDOW_MINUTES', 15) * MINUTE,
    apiRateLimitMax: envInt('API_RATE_LIMIT_MAX', 600),
    apiRateLimitWindowMs: envInt('API_RATE_LIMIT_WINDOW_MINUTES', 1) * MINUTE,
    maxLocationsPerUser: envInt('MAX_LOCATIONS_PER_USER', 5_000),
    maxJsonBody: envString('MAX_JSON_BODY') ?? '256kb',
    enableHsts: envBool('ENABLE_HSTS', isProduction),
    ...overrides,
  };
}
