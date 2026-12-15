import fs from 'node:fs';
import path from 'node:path';
import express, {
  type Express,
  type NextFunction,
  type Request,
  type Response,
} from 'express';
import helmet from 'helmet';
import type { AppConfig } from './config.js';
import { loadConfig } from './config.js';
import {
  initializeDatabase,
  type AppDatabase,
  type SeedResult,
} from './database.js';
import { AdminService } from './adminService.js';
import { AuthService, sessionInfo, type AuthenticatedContext } from './authService.js';
import { HttpError, badRequest, notFound, tooManyRequests, unauthorized } from './errors.js';
import { LocationService, type ActorMeta } from './locationService.js';
import {
  FixedWindowRateLimiter,
  applyRateLimitHeaders,
  clearCsrfCookie,
  clearSessionCookie,
  ensureCsrfToken,
  getClientIp,
  getUserAgent,
  parseCookies,
  requireCsrf,
  rotateCsrfToken,
  setSessionCookie,
} from './security.js';
import {
  deleteExpiredSessions,
  cleanupLoginAttempts,
} from './repositories.js';
import { validateScope } from './validation.js';

export interface CreateAppOptions {
  config?: AppConfig;
  /** Reuse an existing database handle (useful in tests). */
  appDb?: AppDatabase;
}

export interface AppInstance {
  app: Express;
  config: AppConfig;
  appDb: AppDatabase;
  seed: SeedResult;
  close(): void;
}

declare module 'express-serve-static-core' {
  interface Locals {
    auth?: AuthenticatedContext;
  }
}

function resolveAuth(config: AppConfig, authService: AuthService) {
  return (req: Request, res: Response, next: NextFunction): void => {
    const cookies = parseCookies(req.headers.cookie);
    const rawToken = authService.getTokenFromCookie(cookies[config.sessionCookieName]);
    if (rawToken) {
      const context = authService.authenticate(rawToken);
      if (context) res.locals.auth = context;
    }
    next();
  };
}

function requireAuth(_req: Request, res: Response, next: NextFunction): void {
  if (!res.locals.auth) {
    next(unauthorized('Your session has expired or you are not signed in.'));
    return;
  }
  next();
}

function requirePasswordCurrent(_req: Request, res: Response, next: NextFunction): void {
  const auth = res.locals.auth;
  if (!auth) {
    next(unauthorized('Your session has expired or you are not signed in.'));
    return;
  }
  if (auth.user.mustChangePassword) {
    next(
      new HttpError(
        403,
        'PASSWORD_CHANGE_REQUIRED',
        'Change your temporary password before using the application.',
      ),
    );
    return;
  }
  next();
}

function actorMeta(req: Request): ActorMeta {
  return { ip: getClientIp(req), userAgent: getUserAgent(req) };
}

function originGuard(config: AppConfig) {
  const allowed = new Set(config.allowedOrigins);
  return (req: Request, _res: Response, next: NextFunction): void => {
    if (allowed.size === 0 || ['GET', 'HEAD', 'OPTIONS'].includes(req.method.toUpperCase())) {
      next();
      return;
    }
    const origin = req.headers.origin;
    if (origin && !allowed.has(origin)) {
      next(new HttpError(403, 'ORIGIN_NOT_ALLOWED', 'Request origin is not allowed.'));
      return;
    }
    next();
  };
}

function buildHelmetOptions(config: AppConfig) {
  return {
    contentSecurityPolicy: {
      useDefaults: false,
      directives: {
        'default-src': ["'self'"],
        'script-src': ["'self'", 'https://maps.googleapis.com', 'https://maps.gstatic.com'],
        'style-src': ["'self'", "'unsafe-inline'", 'https://fonts.googleapis.com'],
        'font-src': ["'self'", 'https://fonts.gstatic.com', 'data:'],
        'img-src': [
          "'self'",
          'data:',
          'blob:',
          'https://maps.gstatic.com',
          'https://maps.googleapis.com',
          'https://*.googleapis.com',
          'https://*.gstatic.com',
          'https://*.google.com',
          'https://*.ggpht.com',
        ],
        'connect-src': ["'self'", 'https://maps.googleapis.com', 'https://maps.gstatic.com'],
        'worker-src': ["'self'", 'blob:'],
        'frame-src': ["'self'", 'https://www.google.com'],
        'object-src': ["'none'"],
        'base-uri': ["'self'"],
        'form-action': ["'self'"],
        'frame-ancestors': ["'none'"],
        ...(config.isProduction ? { 'upgrade-insecure-requests': [] } : {}),
      },
    },
    strictTransportSecurity: config.enableHsts
      ? { maxAge: 31_536_000, includeSubDomains: true }
      : false,
    crossOriginEmbedderPolicy: false,
    crossOriginResourcePolicy: { policy: 'same-origin' as const },
    referrerPolicy: { policy: 'strict-origin-when-cross-origin' as const },
    frameguard: { action: 'deny' as const },
  };
}

/**
 * Build the complete API + (in non-test environments) static SPA server.
 * Returns handles so tests and the entry point can close sockets and the DB.
 */
export async function createApp(options: CreateAppOptions = {}): Promise<AppInstance> {
  const config = options.config ?? loadConfig();
  const appDb =
    options.appDb ??
    (await initializeDatabase(config)) as AppDatabase & { seed?: SeedResult };
  const seed: SeedResult =
    (appDb as AppDatabase & { seed?: SeedResult }).seed ?? { seeded: false };

  const authService = new AuthService(appDb);
  const locationService = new LocationService(appDb);
  const adminService = new AdminService(appDb);

  const apiLimiter = new FixedWindowRateLimiter(
    config.apiRateLimitWindowMs,
    config.apiRateLimitMax,
  );
  const loginIpLimiter = new FixedWindowRateLimiter(
    config.loginIpWindowMs,
    config.loginIpMaxAttempts,
  );

  const app = express();
  app.disable('x-powered-by');
  app.set('trust proxy', config.trustProxy);
  app.locals.config = config;
  app.locals.appDb = appDb;
  app.locals.authService = authService;
  app.locals.locationService = locationService;
  app.locals.adminService = adminService;

  app.use(helmet(buildHelmetOptions(config)));
  app.use((_req, res, next) => {
    res.setHeader('Permissions-Policy', 'geolocation=(self), camera=(), microphone=(), payment=()');
    res.setHeader('Cross-Origin-Opener-Policy', 'same-origin');
    next();
  });

  // ── API middleware ────────────────────────────────────────────────────────
  app.use('/api', (req, res, next) => {
    res.setHeader('Cache-Control', 'no-store');
    const result = apiLimiter.consume(getClientIp(req));
    applyRateLimitHeaders(res, result);
    if (!result.allowed) {
      res.setHeader('Retry-After', String(result.retryAfterSeconds));
      next(tooManyRequests('Too many requests. Please slow down and try again shortly.'));
      return;
    }
    next();
  });
  app.use('/api', originGuard(config));
  app.use('/api', requireCsrf);
  app.use('/api', express.json({ limit: config.maxJsonBody, strict: true }));
  app.use('/api', resolveAuth(config, authService));

  // ── Public endpoints ──────────────────────────────────────────────────────
  app.get('/api/health', (_req, res) => {
    let dbOk = false;
    try {
      dbOk = true;
      appDb.db.prepare('SELECT 1').get();
    } catch {
      dbOk = false;
    }
    res.status(dbOk ? 200 : 503).json({ status: dbOk ? 'ok' : 'degraded', time: Date.now() });
  });

  app.get('/api/auth/csrf', (req, res) => {
    const csrfToken = ensureCsrfToken(req, res, config);
    res.json({ csrfToken });
  });

  app.post('/api/auth/login', async (req, res) => {
    const ip = getClientIp(req);
    const ipLimit = loginIpLimiter.consume(ip);
    applyRateLimitHeaders(res, ipLimit);
    if (!ipLimit.allowed) {
      res.setHeader('Retry-After', String(ipLimit.retryAfterSeconds));
      throw tooManyRequests('Too many sign-in attempts from this network. Please wait and try again.', {
        retryAfterSeconds: ipLimit.retryAfterSeconds,
      });
    }
    if (req.body === undefined || req.body === null || typeof req.body !== 'object' || Array.isArray(req.body)) {
      throw badRequest('Enter your username and password.');
    }
    const body = req.body as Record<string, unknown>;
    const result = await authService.login({
      username: body.username,
      password: body.password,
      remember: body.remember,
      ip,
      userAgent: getUserAgent(req),
    });
    setSessionCookie(res, config, result.token, result.timing.maxAgeSeconds);
    const csrfToken = rotateCsrfToken(res, config);
    res.json({
      user: result.user,
      session: { ...sessionInfo(result.timing), csrfToken },
    });
  });

  app.post('/api/auth/logout', (req, res) => {
    const auth = res.locals.auth;
    if (auth) {
      authService.logout(auth, getClientIp(req), getUserAgent(req));
    }
    clearSessionCookie(res, config);
    clearCsrfCookie(res, config);
    res.status(204).end();
  });

  app.get('/api/auth/me', requireAuth, (req, res) => {
    const auth = res.locals.auth!;
    const csrfToken = ensureCsrfToken(req, res, config);
    res.json({
      user: auth.user,
      session: {
        remember: auth.session.remember === 1,
        expiresAt: auth.session.expires_at,
        idleExpiresAt: auth.session.idle_expires_at,
        csrfToken,
      },
    });
  });

  app.post('/api/auth/change-password', requireAuth, async (req, res) => {
    const auth = res.locals.auth!;
    if (req.body === undefined || req.body === null || typeof req.body !== 'object' || Array.isArray(req.body)) {
      throw badRequest('Enter your current and new password.');
    }
    const body = req.body as Record<string, unknown>;
    if (typeof body.currentPassword !== 'string' || typeof body.newPassword !== 'string') {
      throw badRequest('Enter your current and new password.');
    }
    const result = await authService.changePassword(
      auth,
      body.currentPassword,
      body.newPassword,
      getClientIp(req),
      getUserAgent(req),
    );
    setSessionCookie(res, config, result.token, result.timing.maxAgeSeconds);
    const csrfToken = rotateCsrfToken(res, config);
    res.json({
      user: result.user,
      session: { ...sessionInfo(result.timing), csrfToken },
    });
  });

  // ── Location endpoints (ownership enforced in the service) ────────────────
  const locations = express.Router();
  locations.use(requireAuth, requirePasswordCurrent);

  locations.get('/', (req, res) => {
    const scope = validateScope(req.query.scope);
    res.json({ locations: locationService.list(res.locals.auth!, scope) });
  });

  locations.post('/', (req, res) => {
    const created = locationService.create(res.locals.auth!, req.body, actorMeta(req));
    res.status(201).json({ location: created });
  });

  locations.post('/exports', (req, res) => {
    const body = req.body as Record<string, unknown> | undefined;
    locationService.recordExport(res.locals.auth!, body, actorMeta(req));
    res.status(204).end();
  });

  locations.patch('/:id', (req, res) => {
    const updated = locationService.update(
      res.locals.auth!,
      String(req.params.id),
      req.body,
      actorMeta(req),
    );
    res.json({ location: updated });
  });

  locations.delete('/:id', (req, res) => {
    locationService.remove(res.locals.auth!, String(req.params.id), actorMeta(req));
    res.status(204).end();
  });

  app.use('/api/locations', locations);

  // ── Admin endpoints (authorization enforced in the service) ───────────────
  const admin = express.Router();
  admin.use(requireAuth, requirePasswordCurrent);

  admin.get('/dashboard', (_req, res) => {
    res.json(adminService.getDashboard(res.locals.auth!));
  });

  admin.get('/users', (req, res) => {
    res.json({ users: adminService.listUsers(res.locals.auth!, req.query as Record<string, unknown>) });
  });

  admin.post('/users', async (req, res) => {
    const user = await adminService.createUser(res.locals.auth!, req.body, actorMeta(req));
    res.status(201).json({ user });
  });

  admin.patch('/users/:id', (req, res) => {
    const user = adminService.updateUser(
      res.locals.auth!,
      String(req.params.id),
      req.body,
      actorMeta(req),
    );
    res.json({ user });
  });

  admin.post('/users/:id/reset-password', async (req, res) => {
    await adminService.resetPassword(
      res.locals.auth!,
      String(req.params.id),
      req.body,
      actorMeta(req),
    );
    res.status(204).end();
  });

  admin.post('/users/:id/status', (req, res) => {
    const user = adminService.setUserStatus(
      res.locals.auth!,
      String(req.params.id),
      req.body,
      actorMeta(req),
    );
    res.json({ user });
  });

  admin.delete('/users/:id', (req, res) => {
    adminService.deleteUser(res.locals.auth!, String(req.params.id), actorMeta(req));
    res.status(204).end();
  });

  admin.get('/activity', (req, res) => {
    const query = req.query as Record<string, unknown>;
    const entries = adminService.listActivity(res.locals.auth!, query);
    res.json({ entries });
  });

  app.use('/api/admin', admin);

  // Unknown API routes always return JSON, never the SPA shell.
  app.use('/api', (_req, _res, next) => {
    next(notFound('API endpoint not found.'));
  });

  // ── Static SPA (production build or local preview via the Node server) ────
  if (config.nodeEnv !== 'test') {
    const indexFile = path.join(config.staticDir, 'index.html');
    if (fs.existsSync(indexFile)) {
      app.use(
        express.static(config.staticDir, {
          index: false,
          fallthrough: true,
          setHeaders(res, filePath) {
            const normalised = filePath.replace(/\\/g, '/');
            if (normalised.includes('/assets/')) {
              res.setHeader('Cache-Control', 'public, max-age=31536000, immutable');
            } else {
              res.setHeader('Cache-Control', 'no-cache');
            }
          },
        }),
      );
      app.get(/^(?!\/api(?:\/|$)).*/, (req, res, next) => {
        if (path.extname(req.path)) {
          next();
          return;
        }
        res.setHeader('Cache-Control', 'no-store');
        res.sendFile(indexFile);
      });
    }
  }

  app.use((_req, res) => {
    res.status(404).type('text/plain').send('Not found');
  });

  // ── Central error handler: safe JSON, no stack traces or secrets ──────────
  app.use((error: unknown, _req: Request, res: Response, next: NextFunction) => {
    if (res.headersSent) {
      next(error);
      return;
    }
    if (error instanceof HttpError) {
      const retryAfter =
        error.details && typeof error.details === 'object' && 'retryAfterSeconds' in error.details
          ? Number((error.details as { retryAfterSeconds?: unknown }).retryAfterSeconds)
          : undefined;
      if (error.status === 429 && retryAfter && Number.isFinite(retryAfter)) {
        res.setHeader('Retry-After', String(Math.ceil(retryAfter)));
      }
      res.status(error.status).json({
        error: {
          code: error.code,
          message: error.message,
          ...(error.details !== undefined ? { details: error.details } : {}),
        },
      });
      return;
    }
    const candidate = error as { status?: number; type?: string; code?: string } | null;
    if (candidate && candidate.type === 'entity.too.large') {
      res.status(413).json({
        error: { code: 'PAYLOAD_TOO_LARGE', message: 'Request body is too large.' },
      });
      return;
    }
    if (
      candidate &&
      candidate.status === 400 &&
      (candidate.type === 'entity.parse.failed' || error instanceof SyntaxError)
    ) {
      res.status(400).json({
        error: { code: 'VALIDATION_ERROR', message: 'Request body must be valid JSON.' },
      });
      return;
    }
    if (candidate && candidate.status === 415) {
      res.status(415).json({
        error: { code: 'UNSUPPORTED_MEDIA_TYPE', message: 'Unsupported request content type.' },
      });
      return;
    }
    if (candidate && typeof candidate.code === 'string' && candidate.code.startsWith('SQLITE_')) {
      res.status(500).json({
        error: { code: 'INTERNAL_ERROR', message: 'A server error occurred. Please try again.' },
      });
      return;
    }
    console.error(
      `[server] Unhandled error: ${error instanceof Error ? error.name : 'UnknownError'}`,
    );
    res.status(500).json({
      error: { code: 'INTERNAL_ERROR', message: 'A server error occurred. Please try again.' },
    });
  });

  // Periodic cleanup (unref'd so it never keeps short-lived processes alive).
  const cleanupTimer = setInterval(() => {
    try {
      const now = Date.now();
      deleteExpiredSessions(appDb.db, now);
      cleanupLoginAttempts(appDb.db, now - 24 * 60 * 60 * 1000);
    } catch {
      /* best effort */
    }
  }, 60 * 60 * 1000);
  cleanupTimer.unref?.();

  return {
    app,
    config,
    appDb,
    seed,
    close() {
      clearInterval(cleanupTimer);
      if (!options.appDb) {
        const closable = appDb as AppDatabase & { close?: () => void };
        closable.close?.();
      }
    },
  };
}
