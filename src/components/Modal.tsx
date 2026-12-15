import { useEffect, type ReactNode } from 'react';

interface ModalProps {
  titleId: string;
  /** Accessible label for the backdrop dismiss button. */
  closeLabel?: string;
  onClose: () => void;
  isBusy?: boolean;
  maxWidthClass?: string;
  children: ReactNode;
}

/**
 * Accessible modal dialog used by the admin user-management forms. Closes on
 * Escape or backdrop click unless a submission is in progress.
 */
export function Modal({
  titleId,
  closeLabel = 'Close dialog',
  onClose,
  isBusy = false,
  maxWidthClass = 'max-w-lg',
  children,
}: ModalProps) {
  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !isBusy) onClose();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [isBusy, onClose]);

  return (
    <div
      className="fixed inset-0 z-50 flex items-end justify-center p-0 sm:items-center sm:p-4"
      role="dialog"
      aria-modal="true"
      aria-labelledby={titleId}
    >
      <button
        type="button"
        aria-label={closeLabel}
        onClick={() => !isBusy && onClose()}
        className="absolute inset-0 cursor-default bg-slate-950/50 backdrop-blur-[2px]"
      />
      <div
        className={`animate-fade-up relative flex max-h-[92svh] w-full ${maxWidthClass} flex-col overflow-y-auto rounded-t-3xl border border-slate-200 bg-white shadow-panel dark:border-slate-700 dark:bg-slate-900 sm:rounded-3xl`}
      >
        {children}
      </div>
    </div>
  );
}
