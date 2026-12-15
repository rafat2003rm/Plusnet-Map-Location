// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Header } from './Header';

afterEach(() => {
  cleanup();
});

describe('Header', () => {
  const baseProps = {
    isDark: false,
    onToggleTheme: vi.fn(),
    mapStatus: 'ready' as const,
  };

  it('shows GPS status and accuracy when ready', () => {
    render(<Header {...baseProps} gpsStatus="ready" gpsAccuracyMeters={18} />);
    expect(screen.getByLabelText(/GPS status: GPS ready/i)).toBeTruthy();
    expect(screen.getByText('±18 m')).toBeTruthy();
  });

  it('shows GPS unavailable and locating states', () => {
    const { rerender } = render(<Header {...baseProps} gpsStatus="error" />);
    expect(screen.getByLabelText(/GPS status: GPS unavailable/i)).toBeTruthy();
    rerender(<Header {...baseProps} gpsStatus="locating" />);
    expect(screen.getByLabelText(/GPS status: GPS locating/i)).toBeTruthy();
  });

  it('shows the saved count badge and toggles the panel', () => {
    const onToggleSavedPanel = vi.fn();
    render(
      <Header
        {...baseProps}
        savedCount={7}
        savedPanelOpen={false}
        onToggleSavedPanel={onToggleSavedPanel}
      />,
    );
    const button = screen.getByRole('button', { name: /Saved locations \(7\)/i });
    expect(button.getAttribute('aria-pressed')).toBe('false');
    fireEvent.click(button);
    expect(onToggleSavedPanel).toHaveBeenCalledTimes(1);
    expect(screen.getByText('7')).toBeTruthy();
  });

  it('disables PDF/CSV export when nothing is saved and enables them with records', () => {
    const onDownloadPdf = vi.fn();
    const onDownloadCsv = vi.fn();
    const { rerender } = render(
      <Header {...baseProps} savedCount={0} onDownloadPdf={onDownloadPdf} onDownloadCsv={onDownloadCsv} />,
    );
    expect((screen.getByRole('button', { name: /PDF/i }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: /CSV/i }) as HTMLButtonElement).disabled).toBe(true);

    rerender(
      <Header {...baseProps} savedCount={2} onDownloadPdf={onDownloadPdf} onDownloadCsv={onDownloadCsv} />,
    );
    fireEvent.click(screen.getByRole('button', { name: /PDF/i }));
    fireEvent.click(screen.getByRole('button', { name: /CSV/i }));
    expect(onDownloadPdf).toHaveBeenCalledTimes(1);
    expect(onDownloadCsv).toHaveBeenCalledTimes(1);
  });

  it('toggles the theme', () => {
    const onToggleTheme = vi.fn();
    render(<Header {...baseProps} onToggleTheme={onToggleTheme} />);
    fireEvent.click(screen.getByRole('button', { name: /Switch to dark theme/i }));
    expect(onToggleTheme).toHaveBeenCalledTimes(1);
  });
});
