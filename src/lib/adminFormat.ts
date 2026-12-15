import {
  PERMISSION_DEFINITIONS,
  ROLE_LABELS,
  type Permission,
  type Role,
} from '../../shared/auth';
import { formatDisplayDateTime } from './format';

export { ROLE_LABELS };

export function formatTimestamp(timestamp: number | null | undefined): string {
  if (!timestamp || !Number.isFinite(timestamp)) return '—';
  return formatDisplayDateTime(timestamp);
}

export function formatRelativeTime(timestamp: number | null | undefined, now = Date.now()): string {
  if (!timestamp || !Number.isFinite(timestamp)) return '—';
  const diff = now - timestamp;
  const future = diff < 0;
  const abs = Math.abs(diff);
  const suffix = future ? 'from now' : 'ago';
  if (abs < 45_000) return future ? 'in a moment' : 'just now';
  const minutes = Math.round(abs / 60_000);
  if (minutes < 60) return `${minutes}m ${suffix}`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return `${hours}h ${suffix}`;
  const days = Math.round(hours / 24);
  if (days < 7) return `${days}d ${suffix}`;
  return formatTimestamp(timestamp);
}

export function formatUptime(totalSeconds: number): string {
  if (!Number.isFinite(totalSeconds) || totalSeconds < 0) return '—';
  const seconds = Math.floor(totalSeconds);
  const days = Math.floor(seconds / 86_400);
  const hours = Math.floor((seconds % 86_400) / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  if (days > 0) return `${days}d ${hours}h ${minutes}m`;
  if (hours > 0) return `${hours}h ${minutes}m`;
  if (minutes > 0) return `${minutes}m ${seconds % 60}s`;
  return `${seconds}s`;
}

export function initialsFor(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return '?';
  const letters =
    parts.length === 1
      ? parts[0].slice(0, 2)
      : `${parts[0][0] ?? ''}${parts[parts.length - 1][0] ?? ''}`;
  return letters.toUpperCase();
}

export function roleLabel(role: Role | string): string {
  return ROLE_LABELS[role as Role] ?? role;
}

export function permissionLabel(permission: Permission | string): string {
  return PERMISSION_DEFINITIONS.find((definition) => definition.key === permission)?.label ?? permission;
}

const ACTION_LABELS: Record<string, string> = {
  'system.admin_seeded': 'Initial administrator created',
  'auth.login.success': 'Signed in',
  'auth.login.failed': 'Failed sign-in',
  'auth.login.locked': 'Sign-in blocked (temporarily locked)',
  'auth.login.lockout': 'Account temporarily locked',
  'auth.logout': 'Signed out',
  'auth.password_changed': 'Password changed',
  'auth.password_change_failed': 'Password change failed',
  'admin.user_created': 'User created',
  'admin.user_updated': 'User updated',
  'admin.user_activated': 'User activated',
  'admin.user_deactivated': 'User deactivated',
  'admin.user_deleted': 'User deleted',
  'admin.password_reset': 'Password reset',
  'location.created': 'Location saved',
  'location.updated': 'Location updated',
  'location.deleted': 'Location deleted',
  'locations.exported': 'Locations exported',
};

export function describeAuditAction(action: string): string {
  if (ACTION_LABELS[action]) return ACTION_LABELS[action];
  const words = action.replace(/[._]/g, ' ').trim();
  return words ? words.charAt(0).toUpperCase() + words.slice(1) : 'Activity';
}

export type AuditTone = 'success' | 'danger' | 'warning' | 'info' | 'neutral';

export function auditTone(action: string): AuditTone {
  if (
    action === 'auth.login.failed' ||
    action === 'auth.password_change_failed' ||
    action === 'auth.login.lockout' ||
    action === 'auth.login.locked' ||
    action === 'admin.user_deleted' ||
    action === 'location.deleted' ||
    action === 'admin.user_deactivated'
  ) {
    return 'danger';
  }
  if (action === 'auth.logout' || action === 'admin.password_reset') return 'warning';
  if (
    action === 'auth.login.success' ||
    action === 'admin.user_created' ||
    action === 'auth.password_changed' ||
    action === 'location.created' ||
    action === 'admin.user_activated'
  ) {
    return 'success';
  }
  if (action.startsWith('location') || action.startsWith('locations')) return 'info';
  return 'neutral';
}

export function pluralize(count: number, singular: string, plural = `${singular}s`): string {
  return `${count.toLocaleString()} ${count === 1 ? singular : plural}`;
}
