// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { SavedLocation } from '../types/location';
import { SavedLocationsPanel } from './SavedLocationsPanel';

const TS = new Date(2026, 11, 15, 14, 30, 5).getTime();

const records: SavedLocation[] = [
  {
    id: 'rec-1',
    title: 'Dhaka Office',
    lat: 23.810331,
    lng: 90.412531,
    address: 'Road 5, Dhanmondi, Dhaka',
    notes: 'Meet reception at gate 2',
    createdAt: TS,
    updatedAt: TS,
  },
  {
    id: 'rec-2',
    title: 'Chattogram Depot',
    lat: 22.3569,
    lng: 91.7832,
    address: 'Port Road, Chattogram',
    notes: 'বাংলা নোট: সকাল ৯টায় ডেলিভারি',
    createdAt: TS + 60_000,
    updatedAt: TS + 60_000,
  },
];

function baseProps() {
  return {
    open: true,
    records,
    isLoading: false,
    loadError: null,
    sort: 'newest' as const,
    onSortChange: vi.fn(),
    onClose: vi.fn(),
    onReopen: vi.fn(),
    onEdit: vi.fn(),
    onDelete: vi.fn(),
    onDownloadPdf: vi.fn(),
    onDownloadCsv: vi.fn(),
  };
}

afterEach(() => {
  cleanup();
});

describe('SavedLocationsPanel', () => {
  it('renders nothing while closed', () => {
    render(<SavedLocationsPanel {...baseProps()} open={false} />);
    expect(screen.queryByText('Saved locations')).toBeNull();
  });

  it('lists records with count badge, coordinates and notes', () => {
    render(<SavedLocationsPanel {...baseProps()} />);
    expect(screen.getByText('Dhaka Office')).toBeTruthy();
    expect(screen.getByText('Chattogram Depot')).toBeTruthy();
    expect(screen.getByText('23.810331, 90.412531')).toBeTruthy();
    expect(screen.getByText(/Meet reception at gate 2/)).toBeTruthy();
    expect(screen.getByText(/বাংলা নোট/)).toBeTruthy();
    expect(screen.getByLabelText('2 saved locations')).toBeTruthy();
  });

  it('searches by address and by Bangla notes text', () => {
    render(<SavedLocationsPanel {...baseProps()} />);
    const search = screen.getByLabelText(/Search saved locations/i);

    fireEvent.change(search, { target: { value: 'Port Road' } });
    expect(screen.queryByText('Dhaka Office')).toBeNull();
    expect(screen.getByText('Chattogram Depot')).toBeTruthy();

    fireEvent.change(search, { target: { value: 'বাংলা' } });
    expect(screen.queryByText('Dhaka Office')).toBeNull();
    expect(screen.getByText('Chattogram Depot')).toBeTruthy();
  });

  it('shows a friendly no-matches state with a clear-search action', () => {
    render(<SavedLocationsPanel {...baseProps()} />);
    fireEvent.change(screen.getByLabelText(/Search saved locations/i), {
      target: { value: 'zzzz-nothing' },
    });
    expect(screen.getByText(/No locations match/)).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: /Clear search/i }));
    expect(screen.getByText('Dhaka Office')).toBeTruthy();
  });

  it('fires sort, reopen, edit and delete callbacks', () => {
    const props = baseProps();
    render(<SavedLocationsPanel {...props} />);

    fireEvent.click(screen.getByRole('button', { name: /Oldest first/i }));
    expect(props.onSortChange).toHaveBeenCalledWith('oldest');

    fireEvent.click(screen.getByRole('button', { name: 'Open Dhaka Office on map' }));
    expect(props.onReopen).toHaveBeenCalledWith(expect.objectContaining({ id: 'rec-1' }));

    fireEvent.click(screen.getByRole('button', { name: /Edit Dhaka Office/i }));
    expect(props.onEdit).toHaveBeenCalledWith(expect.objectContaining({ id: 'rec-1' }));

    fireEvent.click(screen.getByRole('button', { name: /Delete Dhaka Office/i }));
    expect(props.onDelete).toHaveBeenCalledWith(expect.objectContaining({ id: 'rec-1' }));
  });

  it('shows the empty state and disables exports when there are no records', () => {
    render(<SavedLocationsPanel {...baseProps()} records={[]} />);
    expect(screen.getByText('No saved locations yet')).toBeTruthy();
    const pdfButton = screen.getByRole('button', { name: /Download PDF/i });
    const csvButton = screen.getByRole('button', { name: /Download CSV/i });
    expect((pdfButton as HTMLButtonElement).disabled).toBe(true);
    expect((csvButton as HTMLButtonElement).disabled).toBe(true);
  });

  it('enables PDF/CSV export buttons and fires their callbacks', () => {
    const props = baseProps();
    render(<SavedLocationsPanel {...props} />);
    fireEvent.click(screen.getByRole('button', { name: /Download PDF/i }));
    fireEvent.click(screen.getByRole('button', { name: /Download CSV/i }));
    expect(props.onDownloadPdf).toHaveBeenCalledTimes(1);
    expect(props.onDownloadCsv).toHaveBeenCalledTimes(1);
  });

  it('shows a loading state while notes load', () => {
    render(<SavedLocationsPanel {...baseProps()} records={[]} isLoading />);
    expect(screen.getByText(/Loading your saved locations/i)).toBeTruthy();
  });
});
