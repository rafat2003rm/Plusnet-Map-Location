// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { SelectedLocation } from '../types/location';
import { LocationPanel } from './LocationPanel';

const baseProps = {
  isLocating: false,
  history: [],
  onLocate: vi.fn(),
  onSelectHistory: vi.fn(),
  onClearHistory: vi.fn(),
  notify: vi.fn(),
};

const resolved: SelectedLocation = {
  lat: 40.741061,
  lng: -73.989699,
  address: '350 5th Ave, New York, NY 10118, USA',
  addressStatus: 'resolved',
  source: 'click',
  updatedAt: 1,
};

afterEach(() => {
  cleanup();
});

describe('LocationPanel', () => {
  it('shows the empty-state guidance (no fabricated coordinates) before any pick', () => {
    render(<LocationPanel {...baseProps} selected={null} />);
    expect(screen.getByText(/instantly reveal its exact latitude/i)).toBeTruthy();
    expect(screen.getByRole('button', { name: /My Current Location/i })).toBeTruthy();
    expect(screen.queryByRole('button', { name: /Copy Coordinates/i })).toBeNull();
  });

  it('displays latitude/longitude with 6 decimal places and the full address', () => {
    render(<LocationPanel {...baseProps} selected={resolved} />);
    expect(screen.getByText('40.741061')).toBeTruthy();
    expect(screen.getByText('-73.989699')).toBeTruthy();
    expect(screen.getByText('350 5th Ave, New York, NY 10118, USA')).toBeTruthy();
  });

  it('shows a loading indicator while the address resolves', () => {
    const loading: SelectedLocation = { ...resolved, address: null, addressStatus: 'loading' };
    render(<LocationPanel {...baseProps} selected={loading} />);
    expect(screen.getByText(/Looking up address/i)).toBeTruthy();
    // Coordinates are already visible during the lookup.
    expect(screen.getByText('40.741061')).toBeTruthy();
  });

  it('copies "lat, lng" to the clipboard with one click', async () => {
    const writeText = vi.fn(async () => undefined);
    Object.assign(navigator, { clipboard: { writeText } });
    const notify = vi.fn();
    render(<LocationPanel {...baseProps} notify={notify} selected={resolved} />);

    fireEvent.click(screen.getByRole('button', { name: /Copy Coordinates/i }));

    await waitFor(() => expect(writeText).toHaveBeenCalledWith('40.741061, -73.989699'));
    expect(notify).toHaveBeenCalledWith(expect.stringContaining('40.741061, -73.989699'), 'success');
  });

  it('links to the exact point in Google Maps', () => {
    render(<LocationPanel {...baseProps} selected={resolved} />);
    const link = screen.getByRole('link', { name: /Open in Google Maps/i });
    expect(link.getAttribute('href')).toBe(
      'https://www.google.com/maps/search/?api=1&query=40.741061%2C-73.989699',
    );
    expect(link.getAttribute('target')).toBe('_blank');
  });

  it('triggers geolocation from the My Current Location button', () => {
    const onLocate = vi.fn();
    render(<LocationPanel {...baseProps} onLocate={onLocate} selected={null} />);
    fireEvent.click(screen.getByRole('button', { name: /My Current Location/i }));
    expect(onLocate).toHaveBeenCalledTimes(1);
  });
});
