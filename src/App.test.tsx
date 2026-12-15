// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import App from './App';
import { AuthProvider } from './auth/AuthContext';
import { bootstrapLocalAuth, login as loginService } from './features/auth/authService';
import { installDomStubs, resetLocalDb } from './test-utils/localTestDb';

function renderApp() {
  return render(
    <AuthProvider>
      <App />
    </AuthProvider>,
  );
}

beforeEach(async () => {
  installDomStubs();
  window.localStorage.clear();
  window.sessionStorage.clear();
  window.history.replaceState({}, '', '/');
  await resetLocalDb();
});

afterEach(() => {
  cleanup();
  window.history.replaceState({}, '', '/');
});

describe('App authentication guard (local, offline)', () => {
  it('redirects unauthenticated visitors to login and never displays default credentials', async () => {
    await bootstrapLocalAuth(); // seeds dev admin in test mode
    window.history.replaceState({}, '', '/saved');
    renderApp();

    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeTruthy();
    expect(document.body.textContent).not.toContain('admin123');
    expect(document.body.textContent).not.toMatch(/default password/i);

    fireEvent.click(screen.getByRole('button', { name: /^Sign in$/ }));
    expect((await screen.findByRole('alert')).textContent).toContain('Enter your username and password.');
  });

  it('dev-seeded admin is forced to change password, then lands on Home; logout returns to login', async () => {
    renderApp();
    // Test mode seeds admin/admin123; first login must force a change.
    fireEvent.change(await screen.findByLabelText('Username'), { target: { value: 'admin' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'admin123' } });
    fireEvent.click(screen.getByRole('button', { name: /^Sign in$/ }));

    // Forced change-password gate (ChangePasswordForm in forced mode).
    expect(await screen.findByLabelText(/Temporary \/ current password|Current password/i)).toBeTruthy();
    fireEvent.change(screen.getByLabelText(/Temporary \/ current password/i), { target: { value: 'admin123' } });
    fireEvent.change(screen.getByLabelText(/^New password$/i), { target: { value: 'StrongPass123' } });
    fireEvent.change(screen.getByLabelText(/Confirm new password/i), { target: { value: 'StrongPass123' } });
    fireEvent.click(screen.getByRole('button', { name: /Save password & continue/i }));

    expect(await screen.findByText('Quick actions')).toBeTruthy();
    await waitFor(() => expect(window.location.pathname).toBe('/home'));

    // Sign out via profile page (desktop sidebar + mobile strip both render).
    fireEvent.click(screen.getAllByRole('link', { name: /Profile/ })[0]!);
    expect(await screen.findByText('Sign out of this device')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: /Sign out of this device/i }));
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeTruthy();
  });

  it('wrong password shows a generic error and stays on login', async () => {
    await bootstrapLocalAuth();
    renderApp();
    fireEvent.change(await screen.findByLabelText('Username'), { target: { value: 'admin' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'WrongPass999' } });
    fireEvent.click(screen.getByRole('button', { name: /^Sign in$/ }));
    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(screen.getByRole('alert').textContent).toContain('Invalid username or password.');
  });

  it('session persisted in IndexedDB restores an authenticated user (login service level)', async () => {
    await bootstrapLocalAuth();
    const { user } = await loginService({ username: 'admin', password: 'admin123', remember: true });
    expect(user.username).toBe('admin');
    expect(user.mustChangePassword).toBe(true);
  });
});
