import type { PublicUser } from './auth.js';

export interface AdminUser extends PublicUser {
  locationCount: number;
}

export interface AuditEntry {
  id: string;
  userId: string | null;
  username: string | null;
  action: string;
  targetType: string | null;
  targetId: string | null;
  detail: string | null;
  ip: string | null;
  createdAt: number;
}

export interface ActivityResponse {
  entries: AuditEntry[];
}

export interface SecurityAlert {
  id: string;
  severity: 'info' | 'warning' | 'critical';
  title: string;
  detail: string;
  at: number;
}

export interface DashboardStats {
  totalUsers: number;
  activeUsers: number;
  disabledUsers: number;
  totalSavedLocations: number;
  superAdmins: number;
  admins: number;
  regularUsers: number;
  pendingPasswordChanges: number;
  activeSessions: number;
}

export interface SystemHealth {
  status: 'healthy' | 'degraded';
  database: string;
  checkedAt: number;
  uptimeSeconds: number;
  nodeVersion: string;
  environment: string;
  memoryUsageMb: number;
}

export interface DashboardData {
  generatedAt: number;
  stats: DashboardStats;
  recentActivity: AuditEntry[];
  loginActivity: AuditEntry[];
  securityAlerts: SecurityAlert[];
  systemHealth: SystemHealth;
}
