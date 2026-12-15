// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { AuthProvider } from '../auth/AuthContext';
import { createLocalUser, listAdminUsers } from '../features/auth/adminService';
import { createFirstSuperAdmin, login as loginService } from '../features/auth/authService';
import { PERMISSIONS } from '../../shared/auth';
import { installDomStubs, resetLocalDb } from '../test-utils/localTestDb';
import { UsersPage } from './UsersPage';

async function seedSuperAdmin() {
  const result = await createFirstSuperAdmin({
    username: 'root',
    displayName: 'Root Admin',
    password: 'RootPass123',
  });
  return result.user;
}

function renderUsers() {
  return render(
    <AuthProvider>
      <UsersPage />
    </AuthProvider>,
  );
}

beforeEach(async () => {
  installDomStubs();
  window.localStorage.clear();
  await resetLocalDb();
});

afterEach(() => cleanup());

describe('UsersPage — local Super Admin', () => {
  it('lists users with roles and creation context from the local database', async () => {
    const sa = await seedSuperAdmin();
    await createLocalUser(sa.id, {
      username: 'jane',
      displayName: 'Jane Doe',
      role: 'USER',
      password: 'JanePass123',
    });
    renderUsers();
    expect(await screen.findByText('Jane Doe')).toBeTruthy();
    expect(document.body.textContent).toContain('@jane');
    expect(screen.getByText('Root Admin')).toBeTruthy();
  });

  it('creates a user through the dialog (forced password change on first login)', async () => {
    const sa = await seedSuperAdmin();
    renderUsers();
    fireEvent.click(await screen.findByRole('button', { name: /Create user/i }));
    fireEvent.change(screen.getByLabelText(/Username/i), { target: { value: 'karim' } });
    fireEvent.change(screen.getByLabelText(/Display name/i), { target: { value: 'Karim Rahman' } });
    // Temporary password field (headed by a span, identified by placeholder).
    const pw = screen.getByPlaceholderText(/Set or generate a temporary password/i);
    fireEvent.change(pw, { target: { value: 'KarimTemp123' } });
    // Toolbar and dialog submit share the "Create user" label — use the last.
    const createButtons = screen.getAllByRole('button', { name: /^Create user$/ });
    fireEvent.click(createButtons[createButtons.length - 1]!);

    await waitFor(() => expect(screen.queryByText(/Karim Rahman/)).toBeTruthy());
    const users = await listAdminUsers(sa.id, {});
    const created = users.find((u) => u.username === 'karim');
    expect(created).toBeTruthy();
    expect(created!.mustChangePassword).toBe(true);
  });

  it('shows a read-only directory for an ADMIN with users.view and no management controls', async () => {
    const sa = await seedSuperAdmin();
    const admin = await createLocalUser(sa.id, {
      username: 'boss',
      displayName: 'Boss Admin',
      role: 'ADMIN',
      password: 'BossPass123',
      permissions: [PERMISSIONS.USERS_VIEW],
    });
    // The created ADMIN must change the temporary password before use in the
    // real app; for this component test we log in at service level.
    await loginService({ username: 'boss', password: 'BossPass123', remember: false });
    expect(admin.role).toBe('ADMIN');
    renderUsers();
    expect(await screen.findByText(/read-only access to the user directory/i)).toBeTruthy();
    expect(screen.queryByRole('button', { name: /Create user/i })).toBeNull();
  });
});
