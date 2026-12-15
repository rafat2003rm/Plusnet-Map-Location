/**
 * Password hashing for the local (on-device) account system.
 *
 * Primary: PBKDF2-HMAC-SHA256 via Web Crypto (210,000 iterations, 128-bit
 * random salt, 256-bit derived key) — stored as
 * `pbkdf2-sha256$<iterations>$<salt-b64>$<hash-b64>`.
 * Fallback (environments without crypto.subtle, e.g. some test runners):
 * bcryptjs with a `bcrypt$` prefix. Verification understands both formats,
 * so a database created under either path stays usable.
 *
 * Plaintext passwords are never stored or logged.
 */
// bcryptjs is loaded dynamically (fallback environments only) so it never
// enters the main bundle on devices with Web Crypto.
async function loadBcrypt(): Promise<typeof import('bcryptjs').default> {
  return (await import('bcryptjs')).default;
}

const PBKDF2_ITERATIONS = 210_000;
const KEY_LENGTH_BITS = 256;

function bytesToBase64(bytes: Uint8Array): string {
  let binary = '';
  const chunk = 0x8000;
  for (let i = 0; i < bytes.length; i += chunk) {
    binary += String.fromCharCode(...bytes.subarray(i, i + chunk));
  }
  return btoa(binary);
}

function base64ToBytes(value: string) {
  const binary = atob(value);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

function subtleCrypto(): SubtleCrypto | null {
  const cryptoObject = typeof globalThis !== 'undefined' ? globalThis.crypto : undefined;
  return cryptoObject && typeof cryptoObject.subtle !== 'undefined' ? cryptoObject.subtle : null;
}

export function randomId(): string {
  const cryptoObject = typeof globalThis !== 'undefined' ? globalThis.crypto : undefined;
  if (cryptoObject && typeof cryptoObject.randomUUID === 'function') return cryptoObject.randomUUID();
  if (cryptoObject && typeof cryptoObject.getRandomValues === 'function') {
    const bytes = cryptoObject.getRandomValues(new Uint8Array(16));
    return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
  }
  return `id-${Date.now().toString(36)}-${Math.random().toString(16).slice(2)}`;
}

export async function hashPassword(password: string): Promise<string> {
  const subtle = subtleCrypto();
  if (subtle && typeof globalThis.crypto?.getRandomValues === 'function') {
    const salt = globalThis.crypto.getRandomValues(new Uint8Array(16));
    const keyMaterial = await subtle.importKey('raw', new TextEncoder().encode(password), 'PBKDF2', false, ['deriveBits']);
    const derived = await subtle.deriveBits(
      // Pass the typed-array view, not `.buffer`: in multi-realm hosts
      // (jsdom tests) a foreign-realm ArrayBuffer fails Web Crypto's
      // internal instanceof check, while views are accepted everywhere.
      { name: 'PBKDF2', hash: 'SHA-256', salt, iterations: PBKDF2_ITERATIONS },
      keyMaterial,
      KEY_LENGTH_BITS,
    );
    return `pbkdf2-sha256$${PBKDF2_ITERATIONS}$${bytesToBase64(salt)}$${bytesToBase64(new Uint8Array(derived))}`;
  }
  const bcrypt = await loadBcrypt();
  const hash = await bcrypt.hash(password, 12);
  return `bcrypt$${hash}`;
}

function timingSafeEqual(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i += 1) diff |= a[i]! ^ b[i]!;
  return diff === 0;
}

export async function verifyPassword(password: string, stored: string): Promise<boolean> {
  try {
    if (stored.startsWith('pbkdf2-sha256$')) {
      const subtle = subtleCrypto();
      if (!subtle) return false;
      const [, iterRaw, saltB64, hashB64] = stored.split('$');
      const iterations = Number.parseInt(iterRaw ?? '', 10);
      if (!Number.isFinite(iterations) || iterations <= 0) return false;
      const salt = base64ToBytes(saltB64 ?? '');
      const expected = base64ToBytes(hashB64 ?? '');
      const keyMaterial = await subtle.importKey('raw', new TextEncoder().encode(password), 'PBKDF2', false, ['deriveBits']);
      const derived = await subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt, iterations }, keyMaterial, KEY_LENGTH_BITS);
      return timingSafeEqual(new Uint8Array(derived), expected);
    }
    if (stored.startsWith('bcrypt$')) {
      const bcrypt = await loadBcrypt();
      return await bcrypt.compare(password, stored.slice('bcrypt$'.length));
    }
    // Legacy bare bcrypt hash (defensive; our own writes always prefix).
    if (stored.startsWith('$2')) {
      const bcrypt = await loadBcrypt();
      return await bcrypt.compare(password, stored);
    }
    return false;
  } catch {
    return false;
  }
}
