/**
 * Local service errors. The shape intentionally mirrors the old HTTP API
 * errors ({status, code, message, retryAfterSeconds}) so existing UI error
 * handling (LoginPage, ChangePasswordForm, describeError callers) keeps
 * working while all enforcement now happens in local services.
 */
export class LocalError extends Error {
  readonly status: number;
  readonly code: string;
  readonly retryAfterSeconds?: number;
  constructor(message: string, opts: { status?: number; code?: string; retryAfterSeconds?: number } = {}) {
    super(message);
    this.name = 'LocalError';
    this.status = opts.status ?? 400;
    this.code = opts.code ?? 'ERROR';
    if (opts.retryAfterSeconds !== undefined) this.retryAfterSeconds = opts.retryAfterSeconds;
  }
}

/** Back-compat alias: UI code historically imported `ApiError` from auth/api. */
export const ApiError = LocalError;
export type ApiError = LocalError;

export function isApiError(error: unknown): error is LocalError {
  return error instanceof LocalError;
}

export function describeError(error: unknown, fallback: string): string {
  if (error instanceof Error && error.message) return error.message;
  return fallback;
}

export function validationError(message: string): LocalError {
  return new LocalError(message, { status: 400, code: 'VALIDATION_ERROR' });
}
export function forbidden(message = 'You do not have permission to perform this action.'): LocalError {
  return new LocalError(message, { status: 403, code: 'FORBIDDEN' });
}
export function notFound(message = 'The requested record was not found.'): LocalError {
  return new LocalError(message, { status: 404, code: 'NOT_FOUND' });
}
export function conflict(message: string): LocalError {
  return new LocalError(message, { status: 409, code: 'CONFLICT' });
}
