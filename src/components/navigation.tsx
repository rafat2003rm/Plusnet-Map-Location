import type { ComponentType, SVGProps } from 'react';
import {
  PERMISSIONS,
  type Permission,
  type Role,
} from '../../shared/auth';
import {
  ActivityIcon,
  BookmarkIcon,
  DashboardIcon,
  DownloadIcon,
  HomeIcon,
  ListIcon,
  MapIcon,
  UserIcon,
  UsersIcon,
} from './icons';

export interface NavItem {
  href: string;
  label: string;
  description: string;
  icon: ComponentType<SVGProps<SVGSVGElement>>;
}

/**
 * Primary mobile navigation (spec order): Home, Map, Saved Locations, Notes,
 * Export & Backup, Profile & Settings — plus permission-gated admin entries
 * (Dashboard, User Management for Super Admin, Activity).
 */
export function getNavItems(can: (permission: Permission) => boolean): NavItem[] {
  const items: NavItem[] = [
    { href: '/home', label: 'Home', description: 'Overview and quick actions', icon: HomeIcon },
    { href: '/', label: 'Map', description: 'Pick points, save notes and export', icon: MapIcon },
    { href: '/saved', label: 'Saved', description: 'Your saved locations', icon: BookmarkIcon },
    { href: '/notes', label: 'Notes', description: 'Location notes and history', icon: ListIcon },
    { href: '/export', label: 'Export & Backup', description: 'PDF, CSV, backup and restore', icon: DownloadIcon },
  ];
  if (can(PERMISSIONS.DASHBOARD_VIEW)) {
    items.push({ href: '/dashboard', label: 'Dashboard', description: 'Users, activity and device health', icon: DashboardIcon });
  }
  if (can(PERMISSIONS.USERS_VIEW)) {
    items.push({ href: '/users', label: 'Users', description: 'Accounts, roles and permissions', icon: UsersIcon });
  }
  if (can(PERMISSIONS.AUDIT_VIEW)) {
    items.push({ href: '/activity', label: 'Activity', description: 'Audit log, sign-ins and security events', icon: ActivityIcon });
  }
  items.push({ href: '/profile', label: 'Profile', description: 'Settings, account and password', icon: UserIcon });
  return items;
}

export function isNavActive(path: string, href: string): boolean {
  if (href === '/') return path === '/';
  return path === href || path.startsWith(`${href}/`);
}

export function roleBadgeClass(role: Role): string {
  switch (role) {
    case 'SUPER_ADMIN':
      return 'bg-violet-100 text-violet-700 ring-violet-200 dark:bg-violet-950/60 dark:text-violet-300 dark:ring-violet-900';
    case 'ADMIN':
      return 'bg-blue-100 text-blue-700 ring-blue-200 dark:bg-blue-950/60 dark:text-blue-300 dark:ring-blue-900';
    default:
      return 'bg-slate-100 text-slate-600 ring-slate-200 dark:bg-slate-800 dark:text-slate-300 dark:ring-slate-700';
  }
}
