import type { AuditEntry } from '../../shared/admin';
import { auditTone, describeAuditAction, formatRelativeTime, formatTimestamp, type AuditTone } from '../lib/adminFormat';

const TONE_DOT: Record<AuditTone, string> = {
  success: 'bg-emerald-500',
  danger: 'bg-rose-500',
  warning: 'bg-amber-500',
  info: 'bg-blue-500',
  neutral: 'bg-slate-400',
};

const TONE_BADGE: Record<AuditTone, string> = {
  success:
    'bg-emerald-50 text-emerald-700 ring-emerald-200 dark:bg-emerald-950/50 dark:text-emerald-300 dark:ring-emerald-900',
  danger:
    'bg-rose-50 text-rose-700 ring-rose-200 dark:bg-rose-950/50 dark:text-rose-300 dark:ring-rose-900',
  warning:
    'bg-amber-50 text-amber-700 ring-amber-200 dark:bg-amber-950/50 dark:text-amber-300 dark:ring-amber-900',
  info: 'bg-blue-50 text-blue-700 ring-blue-200 dark:bg-blue-950/50 dark:text-blue-300 dark:ring-blue-900',
  neutral:
    'bg-slate-100 text-slate-600 ring-slate-200 dark:bg-slate-800 dark:text-slate-300 dark:ring-slate-700',
};

interface ActivityListProps {
  entries: AuditEntry[];
  emptyMessage?: string;
  /** Hide the IP address column (e.g. on the dashboard summary). */
  hideIp?: boolean;
}

/** Shared audit-log timeline used by the dashboard and the activity page. */
export function ActivityList({ entries, emptyMessage = 'No activity recorded yet.', hideIp = false }: ActivityListProps) {
  if (entries.length === 0) {
    return (
      <p className="rounded-2xl border border-dashed border-slate-300 px-4 py-8 text-center text-xs font-medium text-slate-500 dark:border-slate-700 dark:text-slate-400">
        {emptyMessage}
      </p>
    );
  }

  return (
    <ul className="divide-y divide-slate-100 dark:divide-slate-800">
      {entries.map((entry) => {
        const tone = auditTone(entry.action);
        return (
          <li key={entry.id} className="flex items-start gap-3 py-3 first:pt-0 last:pb-0">
            <span className={`mt-1.5 h-2.5 w-2.5 shrink-0 rounded-full ${TONE_DOT[tone]}`} aria-hidden />
            <div className="min-w-0 flex-1">
              <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
                <span
                  className={`inline-flex items-center rounded-full px-2 py-0.5 text-[10px] font-bold uppercase tracking-wide ring-1 ${TONE_BADGE[tone]}`}
                >
                  {describeAuditAction(entry.action)}
                </span>
                {entry.username && (
                  <span className="text-xs font-semibold text-slate-700 dark:text-slate-200">
                    @{entry.username}
                  </span>
                )}
                <span
                  className="text-[11px] text-slate-400 dark:text-slate-500"
                  title={formatTimestamp(entry.createdAt)}
                >
                  {formatRelativeTime(entry.createdAt)}
                </span>
              </div>
              {entry.detail && (
                <p className="mt-1 break-words text-xs leading-relaxed text-slate-500 dark:text-slate-400">
                  {entry.detail}
                </p>
              )}
              <p className="mt-0.5 text-[10px] text-slate-400 dark:text-slate-500">
                {formatTimestamp(entry.createdAt)}
                {!hideIp && entry.ip ? ` · IP ${entry.ip}` : ''}
                {entry.targetType ? ` · ${entry.targetType}` : ''}
              </p>
            </div>
          </li>
        );
      })}
    </ul>
  );
}
