import { AlertIcon, CheckIcon, XIcon } from './icons';

export interface Toast {
  id: number;
  kind: 'success' | 'error';
  message: string;
}

interface ToastsProps {
  toasts: Toast[];
  onDismiss: (id: number) => void;
}

/**
 * Transient bottom-left notifications (copy confirmations, geolocation
 * errors, geocoding failures). Auto-dismissed by the owner (App).
 */
export function Toasts({ toasts, onDismiss }: ToastsProps) {
  if (toasts.length === 0) return null;

  return (
    <div
      className="pointer-events-none fixed inset-x-3 top-[4.5rem] z-40 flex flex-col items-stretch gap-2 sm:inset-x-auto sm:left-4 sm:top-auto sm:bottom-4 sm:w-80"
      aria-live="polite"
    >
      {toasts.map((toast) => (
        <div
          key={toast.id}
          role={toast.kind === 'error' ? 'alert' : 'status'}
          className={`animate-fade-up pointer-events-auto flex items-start gap-2.5 rounded-2xl border p-3.5 text-sm shadow-panel backdrop-blur-xl ${
            toast.kind === 'success'
              ? 'border-emerald-200 bg-emerald-50/95 text-emerald-900 dark:border-emerald-900/70 dark:bg-emerald-950/90 dark:text-emerald-100'
              : 'border-rose-200 bg-rose-50/95 text-rose-900 dark:border-rose-900/70 dark:bg-rose-950/90 dark:text-rose-100'
          }`}
        >
          {toast.kind === 'success' ? (
            <CheckIcon className="mt-0.5 h-5 w-5 shrink-0 text-emerald-600 dark:text-emerald-400" />
          ) : (
            <AlertIcon className="mt-0.5 h-5 w-5 shrink-0 text-rose-500 dark:text-rose-400" />
          )}
          <p className="min-w-0 flex-1 leading-snug">{toast.message}</p>
          <button
            type="button"
            onClick={() => onDismiss(toast.id)}
            aria-label="Dismiss notification"
            className="shrink-0 rounded-full p-0.5 opacity-70 transition hover:opacity-100 focus:outline-none focus-visible:ring-2 focus-visible:ring-current"
          >
            <XIcon className="h-4 w-4" />
          </button>
        </div>
      ))}
    </div>
  );
}
