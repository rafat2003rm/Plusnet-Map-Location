import { useCallback, useEffect, useState } from 'react';
import type { DashboardData, SecurityAlert } from '../../shared/admin';
import { ActivityList } from '../components/ActivityList';
import {
  ActivityIcon,
  AlertIcon,
  BookmarkIcon,
  ClockIcon,
  RefreshIcon,
  ServerIcon,
  ShieldIcon,
  SpinnerIcon,
  UsersIcon,
} from '../components/icons';
import { describeError } from '../auth/api';
import { useAuth } from '../auth/AuthContext';
import { getDashboardData } from '../features/auth/adminService';
import { formatRelativeTime, formatTimestamp, formatUptime, pluralize } from '../lib/adminFormat';

const cardClass =
  'rounded-2xl border border-slate-200/80 bg-white p-5 shadow-sm dark:border-slate-800 dark:bg-slate-900';

const ALERT_STYLES: Record<SecurityAlert['severity'], { wrap: string; icon: string; label: string }> = {
  critical: {
    wrap: 'border-rose-200 bg-rose-50/70 dark:border-rose-900/60 dark:bg-rose-950/30',
    icon: 'bg-rose-100 text-rose-600 dark:bg-rose-950/70 dark:text-rose-300',
    label: 'Critical',
  },
  warning: {
    wrap: 'border-amber-200 bg-amber-50/70 dark:border-amber-900/60 dark:bg-amber-950/30',
    icon: 'bg-amber-100 text-amber-600 dark:bg-amber-950/70 dark:text-amber-300',
    label: 'Attention',
  },
  info: {
    wrap: 'border-slate-200 bg-slate-50/70 dark:border-slate-800 dark:bg-slate-800/40',
    icon: 'bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-300',
    label: 'Info',
  },
};

function StatCard({
  label,
  value,
  detail,
  icon,
  accent,
}: {
  label: string;
  value: string | number;
  detail: string;
  icon: React.ReactNode;
  accent: string;
}) {
  return (
    <div className={cardClass}>
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0">
          <p className="text-xs font-semibold uppercase tracking-wide text-slate-500 dark:text-slate-400">
            {label}
          </p>
          <p className="mt-2 text-3xl font-bold tracking-tight text-slate-900 dark:text-white">
            {typeof value === 'number' ? value.toLocaleString() : value}
          </p>
        </div>
        <span className={`flex h-10 w-10 shrink-0 items-center justify-center rounded-xl ${accent}`}>{icon}</span>
      </div>
      <p className="mt-2 text-xs leading-relaxed text-slate-500 dark:text-slate-400">{detail}</p>
    </div>
  );
}

/**
 * Admin dashboard: aggregate user/location metrics, recent activity, login
 * activity, security alerts and system health. The API never returns password
 * hashes, sessions or secrets; this view renders only aggregate/summary data.
 */
export function DashboardPage() {
  const { user } = useAuth();
  const [data, setData] = useState<DashboardData | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [isRefreshing, setIsRefreshing] = useState(false);

  const load = useCallback(async (mode: 'initial' | 'refresh') => {
    if (mode === 'initial') setIsLoading(true);
    else setIsRefreshing(true);
    setError(null);
    try {
      if (!user) throw new Error('You must be signed in to view the dashboard.');
      const result = await getDashboardData(user.id);
      setData(result);
    } catch (caught) {
      setError(describeError(caught, 'The dashboard could not be loaded.'));
    } finally {
      setIsLoading(false);
      setIsRefreshing(false);
    }
  }, [user]);

  useEffect(() => {
    void load('initial');
  }, [load]);

  if (isLoading && !data) {
    return (
      <div className="flex flex-col items-center justify-center gap-3 rounded-2xl border border-dashed border-slate-300 py-20 text-sm font-medium text-slate-500 dark:border-slate-700 dark:text-slate-400" role="status">
        <SpinnerIcon className="h-8 w-8 animate-spin text-blue-500" />
        Loading dashboard…
      </div>
    );
  }

  if (error && !data) {
    return (
      <div role="alert" className="flex flex-col items-center gap-4 rounded-2xl border border-rose-200 bg-rose-50 p-8 text-center dark:border-rose-900/60 dark:bg-rose-950/30">
        <AlertIcon className="h-8 w-8 text-rose-500" />
        <div>
          <p className="text-sm font-bold text-rose-800 dark:text-rose-200">Unable to load the dashboard</p>
          <p className="mt-1 text-xs text-rose-600 dark:text-rose-300">{error}</p>
        </div>
        <button
          type="button"
          onClick={() => void load('initial')}
          className="inline-flex items-center gap-2 rounded-xl bg-rose-600 px-4 py-2 text-xs font-semibold text-white shadow-sm transition hover:bg-rose-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-500"
        >
          <RefreshIcon className="h-4 w-4" />
          Try again
        </button>
      </div>
    );
  }

  if (!data) return null;

  const { stats, systemHealth, securityAlerts, recentActivity, loginActivity } = data;
  const healthy = systemHealth.status === 'healthy';

  return (
    <div className="space-y-6">
      {/* Header row with refresh */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="text-xs text-slate-500 dark:text-slate-400">
          Updated {formatTimestamp(data.generatedAt)} · data refreshes on demand
        </p>
        <button
          type="button"
          onClick={() => void load('refresh')}
          disabled={isRefreshing}
          aria-busy={isRefreshing}
          className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs font-semibold text-slate-600 shadow-sm transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:opacity-60 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-300 dark:hover:bg-slate-800"
        >
          {isRefreshing ? (
            <SpinnerIcon className="h-4 w-4 animate-spin" />
          ) : (
            <RefreshIcon className="h-4 w-4" />
          )}
          {isRefreshing ? 'Refreshing…' : 'Refresh'}
        </button>
      </div>

      {error && (
        <div role="alert" className="rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-xs font-medium text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/30 dark:text-rose-300">
          {error}
        </div>
      )}

      {/* Stat cards */}
      <section aria-label="Key metrics" className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <StatCard
          label="Total users"
          value={stats.totalUsers}
          detail={`${pluralize(stats.superAdmins, 'Super Admin')} · ${pluralize(stats.admins, 'Admin')} · ${pluralize(stats.regularUsers, 'User')}`}
          icon={<UsersIcon className="h-5 w-5" />}
          accent="bg-blue-50 text-blue-600 dark:bg-blue-950/60 dark:text-blue-300"
        />
        <StatCard
          label="Active users"
          value={stats.activeUsers}
          detail={`${pluralize(stats.disabledUsers, 'disabled account')} · ${pluralize(stats.pendingPasswordChanges, 'pending password change')}`}
          icon={<ShieldIcon className="h-5 w-5" />}
          accent="bg-emerald-50 text-emerald-600 dark:bg-emerald-950/60 dark:text-emerald-300"
        />
        <StatCard
          label="Total saved locations"
          value={stats.totalSavedLocations}
          detail="Location records and notes stored across all accounts"
          icon={<BookmarkIcon className="h-5 w-5" />}
          accent="bg-violet-50 text-violet-600 dark:bg-violet-950/60 dark:text-violet-300"
        />
        <StatCard
          label="Active sessions"
          value={stats.activeSessions}
          detail="Unexpired sessions across all signed-in accounts"
          icon={<ActivityIcon className="h-5 w-5" />}
          accent="bg-cyan-50 text-cyan-600 dark:bg-cyan-950/60 dark:text-cyan-300"
        />
      </section>

      <div className="grid gap-6 xl:grid-cols-2">
        {/* Security alerts */}
        <section className={cardClass} aria-labelledby="security-alerts-heading">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-amber-50 text-amber-600 dark:bg-amber-950/60 dark:text-amber-300">
              <AlertIcon className="h-[18px] w-[18px]" />
            </span>
            <div>
              <h2 id="security-alerts-heading" className="text-sm font-bold text-slate-900 dark:text-white">
                Security alerts
              </h2>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                {securityAlerts.length === 0
                  ? 'No security alerts at the moment.'
                  : `${pluralize(securityAlerts.length, 'alert')} need attention`}
              </p>
            </div>
          </div>
          <div className="mt-4 space-y-2.5">
            {securityAlerts.length === 0 ? (
              <p className="rounded-2xl border border-dashed border-slate-300 px-4 py-6 text-center text-xs font-medium text-slate-500 dark:border-slate-700 dark:text-slate-400">
                No failed sign-ins, locked accounts or pending password changes in the recent window.
              </p>
            ) : (
              securityAlerts.map((alert) => {
                const style = ALERT_STYLES[alert.severity] ?? ALERT_STYLES.info;
                return (
                  <div key={alert.id} className={`flex items-start gap-3 rounded-2xl border p-3.5 ${style.wrap}`}>
                    <span className={`flex h-8 w-8 shrink-0 items-center justify-center rounded-lg ${style.icon}`}>
                      <AlertIcon className="h-4 w-4" />
                    </span>
                    <div className="min-w-0">
                      <p className="text-xs font-bold text-slate-800 dark:text-slate-100">
                        {alert.title}
                        <span className="ml-2 rounded-full bg-white/70 px-1.5 py-0.5 text-[9px] font-bold uppercase tracking-wide text-slate-500 ring-1 ring-slate-200 dark:bg-slate-900/60 dark:text-slate-300 dark:ring-slate-700">
                          {style.label}
                        </span>
                      </p>
                      <p className="mt-0.5 break-words text-xs leading-relaxed text-slate-600 dark:text-slate-300">
                        {alert.detail}
                      </p>
                      <p className="mt-1 text-[10px] text-slate-400 dark:text-slate-500">
                        {formatTimestamp(alert.at)} · {formatRelativeTime(alert.at)}
                      </p>
                    </div>
                  </div>
                );
              })
            )}
          </div>
        </section>

        {/* System health */}
        <section className={cardClass} aria-labelledby="system-health-heading">
          <div className="flex items-center justify-between gap-3">
            <div className="flex items-center gap-2.5">
              <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-300">
                <ServerIcon className="h-[18px] w-[18px]" />
              </span>
              <div>
                <h2 id="system-health-heading" className="text-sm font-bold text-slate-900 dark:text-white">
                  System health
                </h2>
                <p className="text-xs text-slate-500 dark:text-slate-400">On-device database status (no server)</p>
              </div>
            </div>
            <span
              className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-[11px] font-bold uppercase tracking-wide ring-1 ${
                healthy
                  ? 'bg-emerald-50 text-emerald-700 ring-emerald-200 dark:bg-emerald-950/50 dark:text-emerald-300 dark:ring-emerald-900'
                  : 'bg-rose-50 text-rose-700 ring-rose-200 dark:bg-rose-950/50 dark:text-rose-300 dark:ring-rose-900'
              }`}
            >
              <span className={`h-2 w-2 rounded-full ${healthy ? 'bg-emerald-500' : 'bg-rose-500'}`} />
              {healthy ? 'Healthy' : 'Degraded'}
            </span>
          </div>

          <dl className="mt-4 grid gap-3 sm:grid-cols-2">
            <div className="rounded-2xl border border-slate-200/80 bg-slate-50/70 px-3.5 py-3 dark:border-slate-800 dark:bg-slate-800/40">
              <dt className="text-[11px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">Database</dt>
              <dd className="mt-1 text-sm font-bold text-slate-800 dark:text-slate-100">{systemHealth.database}</dd>
            </div>
            <div className="rounded-2xl border border-slate-200/80 bg-slate-50/70 px-3.5 py-3 dark:border-slate-800 dark:bg-slate-800/40">
              <dt className="text-[11px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">Uptime</dt>
              <dd className="mt-1 flex items-center gap-1.5 text-sm font-bold text-slate-800 dark:text-slate-100">
                <ClockIcon className="h-4 w-4 text-slate-400" />
                {formatUptime(systemHealth.uptimeSeconds)}
              </dd>
            </div>
            <div className="rounded-2xl border border-slate-200/80 bg-slate-50/70 px-3.5 py-3 dark:border-slate-800 dark:bg-slate-800/40">
              <dt className="text-[11px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">Runtime</dt>
              <dd className="mt-1 break-words text-sm font-bold text-slate-800 dark:text-slate-100">
                {systemHealth.nodeVersion}
              </dd>
              <dd className="text-[11px] text-slate-500 dark:text-slate-400">
                {systemHealth.environment} · {systemHealth.memoryUsageMb} MB memory
              </dd>
            </div>
            <div className="rounded-2xl border border-slate-200/80 bg-slate-50/70 px-3.5 py-3 dark:border-slate-800 dark:bg-slate-800/40">
              <dt className="text-[11px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">Checked</dt>
              <dd className="mt-1 text-sm font-bold text-slate-800 dark:text-slate-100">
                {formatRelativeTime(systemHealth.checkedAt)}
              </dd>
              <dd className="text-[11px] text-slate-500 dark:text-slate-400">
                {formatTimestamp(systemHealth.checkedAt)}
              </dd>
            </div>
          </dl>
        </section>
      </div>

      <div className="grid gap-6 xl:grid-cols-2">
        <section className={cardClass} aria-labelledby="recent-activity-heading">
          <h2 id="recent-activity-heading" className="text-sm font-bold text-slate-900 dark:text-white">
            Recent activity
          </h2>
          <p className="mb-4 text-xs text-slate-500 dark:text-slate-400">
            Latest audited actions across accounts and location records.
          </p>
          <ActivityList entries={recentActivity} emptyMessage="No recent activity." hideIp />
        </section>

        <section className={cardClass} aria-labelledby="login-activity-heading">
          <h2 id="login-activity-heading" className="text-sm font-bold text-slate-900 dark:text-white">
            Login activity
          </h2>
          <p className="mb-4 text-xs text-slate-500 dark:text-slate-400">
            Successful and failed sign-in attempts. Passwords are never logged.
          </p>
          <ActivityList entries={loginActivity} emptyMessage="No sign-in attempts recorded yet." />
        </section>
      </div>
    </div>
  );
}
