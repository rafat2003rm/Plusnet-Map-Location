// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { SelectedLocation } from '../types/location';
import { LocationPanel } from './LocationPanel';
import { SaveLocationForm, suggestTitle } from './SaveLocationForm';

const resolved: SelectedLocation = {
  lat: 40.741061,
  lng: -73.989699,
  address: '350 5th Ave, New York, NY 10118, USA',
  addressStatus: 'resolved',
  source: 'click',
  updatedAt: 42,
};

afterEach(() => {
  cleanup();
});

describe('suggestTitle', () => {
  it('uses the first address segment, falling back to coordinates', () => {
    expect(suggestTitle(resolved)).toBe('350 5th Ave');
    expect(
      suggestTitle({ ...resolved, address: null, addressStatus: 'no-results' }),
    ).toBe('Location at 40.741061, -73.989699');
  });
});

describe('SaveLocationForm', () => {
  it('saves title + notes for the selected point', async () => {
    const onSave = vi.fn(async () => ({ ok: true }));
    render(<SaveLocationForm selected={resolved} onSave={onSave} />);

    fireEvent.change(screen.getByLabelText(/Location name/i), {
      target: { value: 'Empire State Visit' },
    });
    fireEvent.change(screen.getByLabelText(/Notes \(optional\)/i), {
      target: { value: 'Visited at noon' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Save Location/i }));

    await waitFor(() =>
      expect(onSave).toHaveBeenCalledWith({ title: 'Empire State Visit', notes: 'Visited at noon' }),
    );
    expect(await screen.findByRole('button', { name: /Saved!/i })).toBeTruthy();
  });

  it('shows the returned error (e.g. duplicate) inline', async () => {
    const onSave = vi.fn(async () => ({ ok: false, message: 'Already saved at these coordinates.' }));
    render(<SaveLocationForm selected={resolved} onSave={onSave} />);
    fireEvent.click(screen.getByRole('button', { name: /Save Location/i }));
    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(screen.getByText(/Already saved at these coordinates/i)).toBeTruthy();
  });

  it('disables saving while the address is still resolving', () => {
    const loading: SelectedLocation = { ...resolved, address: null, addressStatus: 'loading' };
    render(<SaveLocationForm selected={loading} onSave={vi.fn(async () => ({ ok: true }))} />);
    expect((screen.getByRole('button', { name: /Save Location/i }) as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByText(/Waiting for the address lookup/i)).toBeTruthy();
  });

  it('requires a non-empty title', async () => {
    const onSave = vi.fn(async () => ({ ok: true }));
    render(<SaveLocationForm selected={resolved} onSave={onSave} />);
    fireEvent.change(screen.getByLabelText(/Location name/i), { target: { value: '   ' } });
    fireEvent.click(screen.getByRole('button', { name: /Save Location/i }));
    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(onSave).not.toHaveBeenCalled();
  });
});

describe('LocationPanel save integration', () => {
  it('renders the save form for a selected point and forwards the draft', async () => {
    const onSaveLocation = vi.fn(async () => ({ ok: true }));
    render(
      <LocationPanel
        selected={resolved}
        isLocating={false}
        history={[]}
        onLocate={vi.fn()}
        onSelectHistory={vi.fn()}
        onClearHistory={vi.fn()}
        notify={vi.fn()}
        onSaveLocation={onSaveLocation}
      />,
    );
    fireEvent.change(screen.getByLabelText(/Notes \(optional\)/i), { target: { value: 'Panel note' } });
    fireEvent.click(screen.getByRole('button', { name: /Save Location/i }));
    await waitFor(() =>
      expect(onSaveLocation).toHaveBeenCalledWith({ title: '350 5th Ave', notes: 'Panel note' }),
    );
  });

  it('hides the save form when no save handler is provided', () => {
    render(
      <LocationPanel
        selected={resolved}
        isLocating={false}
        history={[]}
        onLocate={vi.fn()}
        onSelectHistory={vi.fn()}
        onClearHistory={vi.fn()}
        notify={vi.fn()}
      />,
    );
    expect(screen.queryByRole('button', { name: /^Save Location$/i })).toBeNull();
  });
});
