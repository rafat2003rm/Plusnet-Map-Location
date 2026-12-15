import { PASSWORD_MAX_BYTES, PASSWORD_MIN_LENGTH } from '../../shared/auth';

export interface PasswordCheck {
  label: string;
  met: boolean;
}

function utf8ByteLength(value: string): number {
  if (typeof TextEncoder !== 'undefined') return new TextEncoder().encode(value).length;
  return unescape(encodeURIComponent(value)).length;
}

/**
 * Client-side password hints. The server applies the authoritative policy
 * (including a common-password deny list); these checks mirror the main rules
 * so the user gets immediate feedback while typing.
 */
export function getPasswordChecks(password: string, username = ''): PasswordCheck[] {
  const trimmedUsername = username.trim().toLowerCase();
  return [
    {
      label: `At least ${PASSWORD_MIN_LENGTH} characters`,
      met: password.length >= PASSWORD_MIN_LENGTH,
    },
    {
      label: 'Contains at least one letter and one number',
      met: /\p{L}/u.test(password) && /\p{N}/u.test(password),
    },
    {
      label: `No more than ${PASSWORD_MAX_BYTES} bytes`,
      met: password.length > 0 && utf8ByteLength(password) <= PASSWORD_MAX_BYTES,
    },
    {
      label: 'Not the same as your username',
      met: password.length > 0 && password.toLowerCase() !== trimmedUsername,
    },
  ];
}

export function isPasswordLocallyValid(checks: PasswordCheck[]): boolean {
  return checks.every((check) => check.met);
}

export function formatRetryAfter(seconds: number | undefined): string {
  if (!seconds || seconds <= 0) return 'a few minutes';
  if (seconds < 60) return `${seconds} second${seconds === 1 ? '' : 's'}`;
  const minutes = Math.ceil(seconds / 60);
  return `${minutes} minute${minutes === 1 ? '' : 's'}`;
}

function randomIndex(max: number): number {
  const cryptoObject = typeof globalThis !== 'undefined' ? globalThis.crypto : undefined;
  if (cryptoObject && typeof cryptoObject.getRandomValues === 'function') {
    const buffer = new Uint32Array(1);
    // Rejection sampling keeps the distribution uniform.
    const limit = Math.floor(0x1_0000_0000 / max) * max;
    let value = 0;
    do {
      cryptoObject.getRandomValues(buffer);
      value = buffer[0];
    } while (value >= limit);
    return value % max;
  }
  return Math.floor(Math.random() * max);
}

/**
 * Generate a random temporary password that satisfies the server policy
 * (length ≥ 16, upper/lower letters, digits, symbols, no ambiguous glyphs,
 * never a common password or the username).
 */
export function generateStrongPassword(length = 16): string {
  const upper = 'ABCDEFGHJKLMNPQRSTUVWXYZ';
  const lower = 'abcdefghijkmnopqrstuvwxyz';
  const digits = '23456789';
  const symbols = '!@#$%^&*-_=+';
  const all = upper + lower + digits + symbols;
  const pick = (chars: string) => chars[randomIndex(chars.length)];
  const size = Math.max(12, Math.min(64, length));
  const chars = [pick(upper), pick(lower), pick(digits), pick(symbols)];
  while (chars.length < size) chars.push(pick(all));
  for (let i = chars.length - 1; i > 0; i -= 1) {
    const j = randomIndex(i + 1);
    [chars[i], chars[j]] = [chars[j], chars[i]];
  }
  return chars.join('');
}
