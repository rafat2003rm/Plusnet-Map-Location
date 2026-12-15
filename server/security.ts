import { createHash, randomBytes, timingSafeEqual } from 'node:crypto';
import type { NextFunction, Request, Response } from 'express';
import type { AppConfig } from './config.js';
import { HttpError } from './errors.js';

export const DAY_SECONDS = 24 * 60 * 60;

export function randomToken(bytes = 32): string {
  return randomBytes(bytes).toString('base64url');
}

export function sha256Hex(value: string): string {
  return createHash('sha256').update(value, 'utf8').digest('hex');
}

export function safeEqualText(a: string, b: string): boolean {
  const left = Buffer.from(a, 'utf8');
  const right = Buffer.from(b, 'utf8');
  if (left.length !== right.length) return false;
  try {
    return timingSafeEqual(left, right);
  } catch {
    return false;
  }
}

export function parseCookies(header: string | undefined): Record<string, string> {
  const result: Record<string, string> = {};
  if (!header) return result;
  for (const part of header.split(';')) {
    const index = part.indexOf('=');
    if (index <= 0) continue;
    const name = part.slice(0, index).trim();
    const rawValue = part.slice(index + 1).trim();
    if (!name) continue;
    try {
      result[name] = decodeURIComponent(rawValue);
    } catch {
      result[name] = rawValue;
    }
  }
  return result;
}

interface CookieOptions {
  maxAgeSeconds?: number;
  httpOnly?: boolean;
  secure?: boolean;
  sameSite?: 'Strict' | 'Lax';
  path?: string;
}

export function serializeCookie(name: string, value: string, options: CookieOptions): string {
  const parts = [`${name}=${encodeURIComponent(value)}`, `Path=${options.path ?? '/'}`];
  if (typeof options.maxAgeSeconds === 'number') {
    parts.push(`Max-Age=${Math.max(0, Math.floor(options.maxAgeSeconds))}`);
  }
  if (options.httpOnly) parts.push('HttpOnly');
  if (options.secure) parts.push('Secure');
  parts.push(`SameSite=${options.sameSite ?? 'Strict'}`);
  return parts.join('; ');
}

export function setSessionCookie(
  res: Response,
  config: AppConfig,
  token: string,
  maxAgeSeconds: number,
): void {
  res.append(
    'Set-Cookie',
    serializeCookie(config.sessionCookieName, token, {
      maxAgeSeconds,
      httpOnly: true,
      secure: config.secureCookies,
      sameSite: 'Strict',
    }),
  );
}

export function clearSessionCookie(res: Response, config: AppConfig): void {
  res.append(
    'Set-Cookie',
    serializeCookie(config.sessionCookieName, '', {
      maxAgeSeconds: 0,
      httpOnly: true,
      secure: config.secureCookies,
      sameSite: 'Strict',
    }),
  );
}

export function setCsrfCookie(res: Response, config: AppConfig, token: string): void {
  res.append(
    'Set-Cookie',
    serializeCookie(config.csrfCookieName, token, {
      maxAgeSeconds: 7 * DAY_SECONDS,
      httpOnly: false,
      secure: config.secureCookies,
      sameSite: 'Strict',
    }),
  );
}

export function clearCsrfCookie(res: Response, config: AppConfig): void {
  res.append(
    'Set-Cookie',
    serializeCookie(config.csrfCookieName, '', {
      maxAgeSeconds: 0,
      httpOnly: false,
      secure: config.secureCookies,
      sameSite: 'Strict',
    }),
  );
}

/**
 * Return the existing CSRF cookie value when well-formed, otherwise issue a
 * fresh one. The token is intentionally readable by same-origin JavaScript
 * (double-submit cookie pattern) while the session cookie stays HttpOnly.
 */
export function ensureCsrfToken(req: Request, res: Response, config: AppConfig): string {
  const cookies = parseCookies(req.headers.cookie);
  const existing = cookies[config.csrfCookieName];
  if (existing && existing.length >= 32 && existing.length <= 128) return existing;
  const token = randomToken(32);
  setCsrfCookie(res, config, token);
  return token;
}

export function rotateCsrfToken(res: Response, config: AppConfig): string {
  const token = randomToken(32);
  setCsrfCookie(res, config, token);
  return token;
}

const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS']);

/**
 * Double-submit CSRF protection for every state-changing request (including
 * login and logout). Also rejects requests browsers explicitly mark as
 * cross-site via Fetch Metadata.
 */
export function requireCsrf(req: Request, _res: Response, next: NextFunction): void {
  if (SAFE_METHODS.has(req.method.toUpperCase())) {
    next();
    return;
  }
  const config = req.app.locals.config as AppConfig;
  const fetchSite = req.headers['sec-fetch-site'];
  if (typeof fetchSite === 'string' && fetchSite.toLowerCase() === 'cross-site') {
    next(new HttpError(403, 'CSRF_FAILED', 'Cross-site request blocked.'));
    return;
  }
  const cookies = parseCookies(req.headers.cookie);
  const cookieToken = cookies[config.csrfCookieName];
  const headerValue = req.headers[config.csrfHeaderName];
  const headerToken = Array.isArray(headerValue) ? headerValue[0] : headerValue;
  if (!cookieToken || !headerToken || !safeEqualText(cookieToken, headerToken)) {
    next(
      new HttpError(
        403,
        'CSRF_FAILED',
        'Security token missing or invalid. Refresh the page and try again.',
      ),
    );
    return;
  }
  next();
}

export function getClientIp(req: Request): string {
  const ip = req.ip || req.socket.remoteAddress || 'unknown';
  return ip.replace(/^::ffff:/, '').slice(0, 64);
}

export function getUserAgent(req: Request): string {
  const raw = req.headers['user-agent'];
  const value = Array.isArray(raw) ? raw[0] : raw;
  return (value ?? 'unknown').slice(0, 255);
}

export interface RateLimitResult {
  allowed: boolean;
  limit: number;
  remaining: number;
  retryAfterSeconds: number;
}

/**
 * Small in-memory fixed-window limiter used as a first line of defence for
 * request floods. Account lockout itself is persisted in SQLite so it
 * survives restarts.
 */
export class FixedWindowRateLimiter {
  private readonly hits = new Map<string, { count: number; resetAt: number }>();
  private readonly windowMs: number;
  private readonly max: number;
  private readonly maxEntries: number;

  constructor(windowMs: number, max: number, maxEntries = 20_000) {
    this.windowMs = windowMs;
    this.max = max;
    this.maxEntries = maxEntries;
  }

  consume(key: string, now = Date.now()): RateLimitResult {
    if (this.hits.size > this.maxEntries) this.prune(now);
    const existing = this.hits.get(key);
    if (!existing || existing.resetAt <= now) {
      const resetAt = now + this.windowMs;
      this.hits.set(key, { count: 1, resetAt });
      return {
        allowed: true,
        limit: this.max,
        remaining: Math.max(0, this.max - 1),
        retryAfterSeconds: Math.ceil(this.windowMs / 1000),
      };
    }
    existing.count += 1;
    const retryAfterSeconds = Math.max(1, Math.ceil((existing.resetAt - now) / 1000));
    if (existing.count > this.max) {
      return { allowed: false, limit: this.max, remaining: 0, retryAfterSeconds };
    }
    return {
      allowed: true,
      limit: this.max,
      remaining: Math.max(0, this.max - existing.count),
      retryAfterSeconds,
    };
  }

  reset(key?: string): void {
    if (key === undefined) this.hits.clear();
    else this.hits.delete(key);
  }

  private prune(now: number): void {
    for (const [key, entry] of this.hits) {
      if (entry.resetAt <= now) this.hits.delete(key);
    }
    // Still oversized: drop the oldest insertions (Map preserves insertion order).
    while (this.hits.size > this.maxEntries) {
      const oldest = this.hits.keys().next().value;
      if (oldest === undefined) break;
      this.hits.delete(oldest);
    }
  }
}

export function applyRateLimitHeaders(res: Response, result: RateLimitResult): void {
  res.setHeader('RateLimit-Limit', String(result.limit));
  res.setHeader('RateLimit-Remaining', String(result.remaining));
  res.setHeader('RateLimit-Reset', String(result.retryAfterSeconds));
}
