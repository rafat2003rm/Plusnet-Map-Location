import { useState, type ReactNode, type RefObject } from 'react';
import { EyeIcon, EyeOffIcon } from './icons';

interface PasswordInputProps {
  id: string;
  value: string;
  onChange: (value: string) => void;
  label?: ReactNode;
  autoComplete?: string;
  placeholder?: string;
  disabled?: boolean;
  required?: boolean;
  autoFocus?: boolean;
  hint?: ReactNode;
  error?: boolean;
  inputRef?: RefObject<HTMLInputElement | null>;
}

/**
 * Password text box with an accessible show/hide toggle. The toggle is a real
 * button with `aria-pressed` and never submits the surrounding form.
 */
export function PasswordInput({
  id,
  value,
  onChange,
  label,
  autoComplete = 'current-password',
  placeholder,
  disabled = false,
  required = false,
  autoFocus = false,
  hint,
  error = false,
  inputRef,
}: PasswordInputProps) {
  const [visible, setVisible] = useState(false);

  return (
    <div>
      {label && (
        <label htmlFor={id} className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
          {label}
        </label>
      )}
      <div className={label ? 'relative mt-1' : 'relative'}>
        <input
          ref={inputRef}
          id={id}
          type={visible ? 'text' : 'password'}
          value={value}
          onChange={(event) => onChange(event.target.value)}
          autoComplete={autoComplete}
          placeholder={placeholder}
          disabled={disabled}
          required={required}
          autoFocus={autoFocus}
          aria-invalid={error || undefined}
          className={`w-full rounded-xl border bg-white px-3 py-2.5 pr-11 text-sm font-medium text-slate-900 shadow-sm transition placeholder:font-normal placeholder:text-slate-400 focus:outline-none focus:ring-2 dark:bg-slate-800 dark:text-white dark:placeholder:text-slate-500 ${
            error
              ? 'border-rose-400 focus:border-rose-500 focus:ring-rose-500/30 dark:border-rose-700'
              : 'border-slate-300 focus:border-blue-500 focus:ring-blue-500/40 dark:border-slate-600'
          } disabled:cursor-not-allowed disabled:opacity-60`}
        />
        <button
          type="button"
          onClick={() => setVisible((current) => !current)}
          aria-label={visible ? 'Hide password' : 'Show password'}
          aria-pressed={visible}
          title={visible ? 'Hide password' : 'Show password'}
          className="absolute inset-y-0 right-0 flex w-10 items-center justify-center rounded-r-xl text-slate-400 transition hover:text-slate-700 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:hover:text-slate-200"
        >
          {visible ? <EyeOffIcon className="h-[18px] w-[18px]" /> : <EyeIcon className="h-[18px] w-[18px]" />}
        </button>
      </div>
      {hint && <div className="mt-1 text-[11px] leading-relaxed text-slate-500 dark:text-slate-400">{hint}</div>}
    </div>
  );
}
