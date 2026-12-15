// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { SavedLocation } from '../types/location';
import { ConfirmDialog } from './ConfirmDialog';
import { EditLocationModal } from './EditLocationModal';

const TS = new Date(2026, 11, 15, 14, 30, 5).getTime();

const record: SavedLocation = {
  id: 'rec-dialog-1',
  title: 'Dhaka Office',
  lat: 23.810331,
  lng: 90.412531,
  address: 'Road 5, Dhaka',
  notes: 'Gate 2',
  createdAt: TS,
  updatedAt: TS,
};

afterEach(() => {
  cleanup();
});

describe('ConfirmDialog', () => {
  it('renders nothing when closed', () => {
    render(
      <ConfirmDialog open={false} title="Delete?" message="Sure?" confirmLabel="Delete" onConfirm={vi.fn()} onCancel={vi.fn()} />,
    );
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('fires confirm and cancel callbacks', () => {
    const onConfirm = vi.fn();
    const onCancel = vi.fn();
    render(
      <ConfirmDialog
        open
        title="Delete saved location?"
        message="This cannot be undone."
        confirmLabel="Delete"
        onConfirm={onConfirm}
        onCancel={onCancel}
      />,
    );
    expect(screen.getByText('Delete saved location?')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: /^Delete$/i }));
    expect(onConfirm).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: /^Cancel$/i }));
    expect(onCancel).toHaveBeenCalledTimes(1);
  });

  it('cancels on Escape', () => {
    const onCancel = vi.fn();
    render(
      <ConfirmDialog open title="Delete?" message="Sure?" confirmLabel="Delete" onConfirm={vi.fn()} onCancel={onCancel} />,
    );
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onCancel).toHaveBeenCalledTimes(1);
  });
});

describe('EditLocationModal', () => {
  it('saves edited title/address/notes and closes on success', async () => {
    const onSave = vi.fn(async () => ({ ok: true }));
    const onClose = vi.fn();
    render(<EditLocationModal record={record} onClose={onClose} onSave={onSave} />);

    fireEvent.change(screen.getByLabelText(/Location name/i), { target: { value: 'HQ Dhaka' } });
    fireEvent.change(screen.getByLabelText(/Full address/i), { target: { value: 'Road 7, Dhaka' } });
    fireEvent.change(screen.getByLabelText(/^Notes$/i), { target: { value: 'বাংলা নোট' } });
    fireEvent.click(screen.getByRole('button', { name: /Save changes/i }));

    await waitFor(() =>
      expect(onSave).toHaveBeenCalledWith(record.id, {
        title: 'HQ Dhaka',
        address: 'Road 7, Dhaka',
        notes: 'বাংলা নোট',
        favorite: false,
        category: '',
        tags: [],
      }),
    );
    await waitFor(() => expect(onClose).toHaveBeenCalledTimes(1));
    // Coordinates stay visible and read-only in the dialog.
    expect(screen.getByText('23.810331, 90.412531')).toBeTruthy();
  });

  it('keeps the dialog open and shows the error when saving fails', async () => {
    const onSave = vi.fn(async () => ({ ok: false, message: 'Duplicate title at these coordinates.' }));
    const onClose = vi.fn();
    render(<EditLocationModal record={record} onClose={onClose} onSave={onSave} />);
    fireEvent.click(screen.getByRole('button', { name: /Save changes/i }));
    expect(await screen.findByText(/Duplicate title at these coordinates/i)).toBeTruthy();
    expect(onClose).not.toHaveBeenCalled();
  });
});
