import bcrypt from 'bcryptjs';
import type { AppDatabase } from './database.js';
import type { AppConfig } from './config.js';
import { HttpError, badRequest, unauthorized } from './errors.js';
import {
  clearLoginAttempt,
  deleteExpiredSessions,
  deleteSessionRow,
  deleteSessionsForUser,
  findSessionById,
  findUserById,
  findUserByUsername,
  getLoginAttempt,
  insertAuditRow,
  insertSession,
  saveLoginAttempt,
  toPublicUser,
  touchLastLogin,
  touchSessionRow,
  updateUserPasswordRow,
  type SessionRow,
  type UserRow,
} from './repositories.js';
import { randomToken, sha256Hex } from './security.js';
import {
  assertPasswordPolicy,
  validateLoginPassword,
  validateLoginUsername,
  validateBoolean,
} from './validation.js';
import type { PublicUser } from '../shared/auth.js';

export interface SessionTiming {
  remember: boolean;
  expiresAt: number;
  idleExpiresAt: number;
  maxAgeSeconds: number;
}

export interface AuthenticatedContext {
  user: PublicUser;
  userRow: UserRow;
  session: SessionRow;
  /** True when this session was created with "remember me". */
  remember: boolean;
}

export interface LoginResult {
  user: PublicUser;
  token: string;
  timing: SessionTiming;
}

export interface LoginInput {
  username: unknown;
  password: unknown;
  remember: unknown;
  ip: string;
  userAgent: string;
}

function loginAttemptKey(ip: string, username: string): string {
  return `${ip}|${username.trim().toLowerCase()}`;
}

export class AuthService {
  private readonly appDb: AppDatabase;
  private readonly config: AppConfig;
  private dummyHashPromise: Promise<string> | null = null;

  constructor(appDb: AppDatabase) {
    this.appDb = appDb;
    this.config = appDb.config;
  }

  private get db() {
    return this.appDb.db;
  }

  private getDummyHash(): Promise<string> {
    if (!this.dummyHashPromise) {
      // A real bcrypt hash with the same cost keeps timing similar for
      // unknown usernames and existing accounts.
      this.dummyHashPromise = bcrypt.hash(randomToken(24), this.config.bcryptRounds);
    }
    return this.dummyHashPromise;
  }

  hashPassword(password: string): Promise<string> {
    return bcrypt.hash(password, this.config.bcryptRounds);
  }

  private timingFor(remember: boolean, now: number): SessionTiming {
    const absoluteMs = remember ? this.config.rememberAbsoluteMs : this.config.sessionAbsoluteMs;
    const idleMs = remember ? this.config.rememberIdleMs : this.config.sessionIdleMs;
    const expiresAt = now + absoluteMs;
    const idleExpiresAt = Math.min(now + idleMs, expiresAt);
    return {
      remember,
      expiresAt,
      idleExpiresAt,
      maxAgeSeconds: Math.max(1, Math.floor(absoluteMs / 1000)),
    };
  }

  private createSession(
    userId: string,
    remember: boolean,
    ip: string,
    userAgent: string,
    now: number,
  ): { token: string; sessionId: string; timing: SessionTiming } {
    const token = randomToken(32);
    const sessionId = sha256Hex(token);
    const timing = this.timingFor(remember, now);
    insertSession(this.db, {
      id: sessionId,
      userId,
      createdAt: now,
      lastSeenAt: now,
      expiresAt: timing.expiresAt,
      idleExpiresAt: timing.idleExpiresAt,
      remember,
      ip,
      userAgent,
    });
    return { token, sessionId, timing };
  }

  /**
   * Authenticate a username/password pair with persisted lockout.
   * Error messages never reveal whether a username exists.
   */
  async login(input: LoginInput): Promise<LoginResult> {
    const usernameInput = validateLoginUsername(input.username);
    const password = validateLoginPassword(input.password);
    const remember = input.remember === undefined ? false : validateBoolean(input.remember, 'Remember me');
    const { ip, userAgent } = input;
    const now = Date.now();
    const key = loginAttemptKey(ip, usernameInput);

    const existingAttempt = getLoginAttempt(this.db, key);
    if (existingAttempt?.locked_until && existingAttempt.locked_until > now) {
      const retryAfterSeconds = Math.max(1, Math.ceil((existingAttempt.locked_until - now) / 1000));
      insertAuditRow(this.db, {
        username: usernameInput.slice(0, 64),
        action: 'auth.login.locked',
        detail: 'Login rejected while account/IP lockout is active.',
        ip,
        userAgent,
        createdAt: now,
      });
      throw new HttpError(
        429,
        'LOGIN_LOCKED',
        'Too many failed login attempts. Please wait and try again.',
        { retryAfterSeconds },
      );
    }

    const userRow = findUserByUsername(this.db, usernameInput);
    let passwordMatches = false;
    if (userRow) {
      passwordMatches = await bcrypt.compare(password, userRow.password_hash);
    } else {
      // Equalise timing for unknown usernames.
      const dummy = await this.getDummyHash();
      await bcrypt.compare(password, dummy);
    }

    if (!userRow || !passwordMatches || userRow.is_active !== 1) {
      const windowActive =
        existingAttempt && now - existingAttempt.window_started_at <= this.config.loginWindowMs;
      const attempts = (windowActive ? existingAttempt.attempts : 0) + 1;
      const windowStartedAt = windowActive ? existingAttempt.window_started_at : now;
      const locked = attempts >= this.config.loginMaxAttempts;
      saveLoginAttempt(this.db, {
        key,
        attempts,
        window_started_at: windowStartedAt,
        locked_until: locked ? now + this.config.loginLockMs : null,
        updated_at: now,
      });
      insertAuditRow(this.db, {
        userId: userRow?.id ?? null,
        username: usernameInput.slice(0, 64),
        action: 'auth.login.failed',
        detail: userRow && passwordMatches && userRow.is_active !== 1
          ? 'Login refused: account is disabled.'
          : `Invalid credentials (attempt ${attempts} of ${this.config.loginMaxAttempts}).`,
        ip,
        userAgent,
        createdAt: now,
      });
      if (locked) {
        insertAuditRow(this.db, {
          userId: userRow?.id ?? null,
          username: usernameInput.slice(0, 64),
          action: 'auth.login.lockout',
          detail: `Temporarily locked for ${Math.round(this.config.loginLockMs / 60_000)} minutes after repeated failures.`,
          ip,
          userAgent,
          createdAt: now,
        });
        throw new HttpError(
          429,
          'LOGIN_LOCKED',
          'Too many failed login attempts. Please wait and try again.',
          { retryAfterSeconds: Math.ceil(this.config.loginLockMs / 1000) },
        );
      }
      throw unauthorized('Invalid username or password.');
    }

    // Success: clear the failure counter, prune stale sessions and create one.
    clearLoginAttempt(this.db, key);
    deleteExpiredSessions(this.db, now);
    const created = this.createSession(userRow.id, remember, ip, userAgent, now);
    touchLastLogin(this.db, userRow.id, ip, now);
    insertAuditRow(this.db, {
      userId: userRow.id,
      username: userRow.username,
      action: 'auth.login.success',
      targetType: 'user',
      targetId: userRow.id,
      detail: remember ? 'Signed in with a remembered session.' : 'Signed in.',
      ip,
      userAgent,
      createdAt: now,
    });
    const fresh = findUserById(this.db, userRow.id) ?? userRow;
    return { user: toPublicUser(fresh), token: created.token, timing: created.timing };
  }

  /**
   * Resolve a raw session token to an authenticated context. Sessions are
   * stored hashed; expired, idle and deactivated-account sessions are deleted.
   */
  authenticate(
    rawToken: string | undefined,
    options: { touch?: boolean } = {},
  ): AuthenticatedContext | null {
    if (!rawToken) return null;
    const sessionId = sha256Hex(rawToken);
    const session = findSessionById(this.db, sessionId);
    if (!session) return null;
    const now = Date.now();
    if (session.expires_at <= now || session.idle_expires_at <= now) {
      deleteSessionRow(this.db, sessionId);
      return null;
    }
    const userRow = findUserById(this.db, session.user_id);
    if (!userRow || userRow.is_active !== 1) {
      deleteSessionRow(this.db, sessionId);
      return null;
    }
    if (options.touch !== false && now - session.last_seen_at >= this.config.sessionTouchIntervalMs) {
      const idleMs = session.remember === 1 ? this.config.rememberIdleMs : this.config.sessionIdleMs;
      const newIdle = Math.min(now + idleMs, session.expires_at);
      touchSessionRow(this.db, sessionId, now, newIdle);
      session.last_seen_at = now;
      session.idle_expires_at = newIdle;
    }
    return {
      user: toPublicUser(userRow),
      userRow,
      session,
      remember: session.remember === 1,
    };
  }

  getTokenFromCookie(cookieValue: string | undefined): string | undefined {
    return cookieValue && cookieValue.length >= 20 ? cookieValue : undefined;
  }

  logout(context: AuthenticatedContext, ip: string, userAgent: string): void {
    deleteSessionRow(this.db, context.session.id);
    insertAuditRow(this.db, {
      userId: context.user.id,
      username: context.user.username,
      action: 'auth.logout',
      targetType: 'user',
      targetId: context.user.id,
      detail: 'Signed out.',
      ip,
      userAgent,
    });
  }

  /**
   * Change the current user's password. The current session and all other
   * sessions are revoked, then a fresh session is issued (session rotation).
   */
  async changePassword(
    context: AuthenticatedContext,
    currentPasswordInput: unknown,
    newPasswordInput: unknown,
    ip: string,
    userAgent: string,
  ): Promise<LoginResult> {
    if (typeof currentPasswordInput !== 'string' || currentPasswordInput.length === 0) {
      throw badRequest('Enter your current password.');
    }
    const freshRow = findUserById(this.db, context.user.id);
    if (!freshRow) throw unauthorized();
    const matches = await bcrypt.compare(currentPasswordInput, freshRow.password_hash);
    if (!matches) {
      insertAuditRow(this.db, {
        userId: freshRow.id,
        username: freshRow.username,
        action: 'auth.password_change_failed',
        targetType: 'user',
        targetId: freshRow.id,
        detail: 'Current password was incorrect.',
        ip,
        userAgent,
      });
      throw new HttpError(400, 'INVALID_CURRENT_PASSWORD', 'Your current password is incorrect.');
    }
    const newPassword = assertPasswordPolicy(newPasswordInput, {
      username: freshRow.username,
      currentPassword: currentPasswordInput,
    });
    const newHash = await this.hashPassword(newPassword);
    const now = Date.now();
    const remember = context.remember;
    this.appDb.transaction(() => {
      updateUserPasswordRow(this.db, freshRow.id, newHash, false, now);
      deleteSessionsForUser(this.db, freshRow.id);
    });
    const created = this.createSession(freshRow.id, remember, ip, userAgent, now);
    insertAuditRow(this.db, {
      userId: freshRow.id,
      username: freshRow.username,
      action: 'auth.password_changed',
      targetType: 'user',
      targetId: freshRow.id,
      detail: 'Password changed; all previous sessions were revoked.',
      ip,
      userAgent,
      createdAt: now,
    });
    const updated = findUserById(this.db, freshRow.id) ?? freshRow;
    return { user: toPublicUser(updated), token: created.token, timing: created.timing };
  }
}

export function sessionInfo(timing: SessionTiming) {
  return {
    remember: timing.remember,
    expiresAt: timing.expiresAt,
    idleExpiresAt: timing.idleExpiresAt,
  };
}
