/**
 * Compatibility shim. The app no longer talks to an HTTP API — all data
 * access is local (Dexie) via feature services. Existing UI components
 * still import the error helpers from here; they now re-export the local
 * service errors from core/security/errors. No fetch/CSRF/session-cookie
 * logic remains because there is no server or cross-origin surface.
 */
export { ApiError, describeError, isApiError } from '../core/security/errors';
