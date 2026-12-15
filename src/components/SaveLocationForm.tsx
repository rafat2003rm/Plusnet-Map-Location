import { useState } from 'react';
import { formatCoordinate, formatCoordinatePair } from '../lib/format';
import type { SaveLocationDraft } from '../lib/savedLocations';
import type { SelectedLocation } from '../types/location';
import { BookmarkIcon, CheckIcon, SpinnerIcon } from './icons';

export interface SaveLocationOutcome {
  ok: boolean;
  message?: string;
}

interface SaveLocationFormProps {
  selected: SelectedLocation;
  /** Persist the draft for the currently selected point. */
  onSave: (draft: SaveLocationDraft) => Promise<SaveLocationOutcome>;
  isSaving?: boolean;
}

/** Suggested title for a pick: first address segment, else its coordinates. */
export function suggestTitle(selected: SelectedLocation): string {
  if (selected.address && selected.address.trim()) {
    const firstSegment = selected.address.split(',')[0]?.trim();
    if (firstSegment) return firstSegment.slice(0, 120);
    return selected.address.trim().slice(0, 120);
  }
  return `Location at ${formatCoordinatePair(selected.lat, selected.lng)}`;
}

/**
 * "Save this location" form shown under the selected point's details:
 * an editable title (prefilled from the resolved address), free-form notes,
 * and a Save button. Saving is paused while the address is still resolving
 * so the stored address is never a half-loaded blank by accident.
 *
 * Parent keys this form by `selected.updatedAt` so each new pick starts
 * with a fresh suggestion.
 */
export function SaveLocationForm({ selected, onSave, isSaving = false }: SaveLocationFormProps) {
  const [title, setTitle] = useState(() => suggestTitle(selected));
  const [notes, setNotes] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [justSaved, setJustSaved] = useState(false);

  const addressResolving = selected.addressStatus === 'loading';
  const titleValid = title.trim().length > 0;
  // Title emptiness is validated on submit (with an inline message); the
  // button is only disabled while resolving/saving.
  const canSave = !addressResolving && !isSaving;

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!titleValid) {
      setError('Please give this location a title.');
      return;
    }
    setError(null);
    const outcome = await onSave({ title: title.trim(), notes });
    if (outcome.ok) {
      setNotes('');
      setJustSaved(true);
      window.setTimeout(() => setJustSaved(false), 2500);
    } else {
      setError(outcome.message ?? 'Could not save this location. Please try again.');
    }
  };

  const inputClass =
    'w-full rounded-xl border border-slate-300 bg-white px-3 py-2.5 text-sm font-medium text-slate-900 shadow-sm transition placeholder:font-normal placeholder:text-slate-400 focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 dark:border-slate-600 dark:bg-slate-800 dark:text-white dark:placeholder:text-slate-500';

  return (
    <form
      onSubmit={(event) => void handleSubmit(event)}
      className="mt-5 border-t border-slate-200/80 pt-4 dark:border-slate-700/60"
      aria-label="Save this location with notes"
    >
      <h3 className="flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-slate-400 dark:text-slate-500">
        <BookmarkIcon className="h-4 w-4 text-blue-500" />
        Save with notes
      </h3>

      <label htmlFor="save-title" className="mt-3 block text-xs font-semibold text-slate-600 dark:text-slate-300">
        Location name
      </label>
      <input
        id="save-title"
        type="text"
        value={title}
        onChange={(event) => {
          setTitle(event.target.value);
          setJustSaved(false);
        }}
        maxLength={120}
        placeholder="e.g. Office, Home, Customer site"
        className={`${inputClass} mt-1`}
        aria-invalid={!titleValid && error !== null}
      />

      <label htmlFor="save-notes" className="mt-3 block text-xs font-semibold text-slate-600 dark:text-slate-300">
        Notes <span className="font-normal text-slate-400">(optional)</span>
      </label>
      <textarea
        id="save-notes"
        value={notes}
        onChange={(event) => setNotes(event.target.value)}
        rows={3}
        maxLength={10_000}
        placeholder="Add visit notes, contact person, landmarks…"
        className={`${inputClass} mt-1 resize-y`}
      />

      <button
        type="submit"
        disabled={!canSave}
        aria-busy={isSaving}
        className={`mt-3 inline-flex w-full items-center justify-center gap-2 rounded-xl px-4 py-2.5 text-sm font-semibold text-white shadow-md transition focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-60 dark:focus-visible:ring-offset-slate-900 ${
          justSaved
            ? 'bg-emerald-600 shadow-emerald-600/25'
            : 'bg-slate-900 shadow-slate-900/20 hover:bg-slate-800 dark:bg-white dark:text-slate-900 dark:hover:bg-slate-200'
        }`}
      >
        {isSaving ? (
          <SpinnerIcon className="h-[18px] w-[18px] animate-spin" />
        ) : justSaved ? (
          <CheckIcon className="h-5 w-5" />
        ) : (
          <BookmarkIcon className="h-5 w-5" />
        )}
        {isSaving ? 'Saving…' : justSaved ? 'Saved!' : 'Save Location'}
      </button>

      {addressResolving && (
        <p className="mt-2 text-[11px] text-slate-400 dark:text-slate-500" role="status">
          Waiting for the address lookup so the saved record is complete…
        </p>
      )}
      {error && (
        <p className="mt-2 text-xs font-medium leading-relaxed text-rose-600 dark:text-rose-400" role="alert">
          {error}
        </p>
      )}
      <p className="mt-2 text-[11px] text-slate-400 dark:text-slate-500">
        Point: <span className="font-mono">{formatCoordinate(selected.lat)}, {formatCoordinate(selected.lng)}</span>
      </p>
    </form>
  );
}
