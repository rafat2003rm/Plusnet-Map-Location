// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { PublicUser } from '../../shared/auth';
import { AuthProvider } from '../auth/AuthContext';
import { setStoredCsrfToken } from '../auth/api';
import { UsersPage } from './UsersPage';
import { clearCsrfState, installFetchMock } from '../test-utils/apiMock';
import { makeAdminUser, makeSession, makeUser } from '../test-utils/fixtures';

const CSRF = 'users-test-csrf-token-1234567890';

const superAdmin = makeUser({
  id: 'root-1',
  username: 'root',
  displayName: 'Root Admin',
  role: 'SUPER_ADMIN',
  email: 'root@example.com',
});

const bob = makeAdminUser({
  id: 'u-bob',
  username: 'bob',
  displayName: 'Bob Builder',
  email: 'bob@example.com',
  role: 'USER',
});

const carol = makeAdminUser({
  id: 'u-carol',
  username: 'carol',
  displayName: 'Caroline Admin',
  email: 'carol@example.com',
  role: 'ADMIN',
  assignedPermissions: ['dashboard.view', 'users.view'],
  isActive: false,
  locationCount: 3,
});

function meReply(user: PublicUser) {
  return { status: 200, body: { user, session: makeSession() } };
}

function renderUsers() {
  return render(
    <AuthProvider>
      <UsersPage />
    </AuthProvider>,
  );
}

beforeEach(() => {
  document.cookie = `ocl_csrf=${CSRF}; path=/`;
  setStoredCsrfToken(null);
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  clearCsrfState();
  setStoredCsrfToken(null);
});

describe('UsersPage — Super Admin', () => {
  it('lists users with roles, status, dates, last sign-in and location counts', async () => {
    installFetchMock(({ url }) => {
      if (url === '/api/auth/me') return meReply(superAdmin);
      if (url === '/api/admin/users') {
        return {
          status: 200,
          body: {
            users: [
              { ...superAdmin, locationCount: 0 },
              { ...bob, lastLoginAt: Date.now() - 120_000, lastLoginIp: '203.0.113.10', mustChangePassword: true },
              carol,
            ],
          },
        };
      }
      return undefined;
    });

    renderUsers();
    expect(await screen.findByText('Bob Builder')).toBeTruthy();
    expect(screen.getByText('Caroline Admin')).toBeTruthy();
    expect(screen.getByText('3 users')).toBeTruthy();
    expect(screen.getByText(/@bob · bob@example\.com/)).toBeTruthy();
    expect(screen.getByText('Password change pending')).toBeTruthy();
    expect(within(screen.getByRole('list')).getByText('Disabled')).toBeTruthy();
    expect(screen.getByText('3 locations')).toBeTruthy();
    expect(screen.getByText(/IP 203\.0\.113\.10/)).toBeTruthy();
    expect(screen.getAllByText('Never signed in')).toHaveLength(2);
    // Carol is an ADMIN: assigned permissions are summarised; Super Admin powers are not shown.
    expect(screen.getByText('View dashboard')).toBeTruthy();
    expect(screen.getByText('View user directory')).toBeTruthy();
    expect(screen.getByText('All permissions')).toBeTruthy();
    // Self-protection controls are disabled for the signed-in Super Admin.
    expect((screen.getByRole('button', { name: 'Reset password for root' }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: 'Deactivate root' }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: 'Delete root' }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: 'Edit root' }) as HTMLButtonElement).disabled).toBe(false);
  });

  it('creates an ADMIN with selected assignable permissions and a generated temporary password', async () => {
    let users = [{ ...superAdmin, locationCount: 0 }, { ...bob, locationCount: 0 }];
    const mock = installFetchMock(({ url, method, body }) => {
      if (url === '/api/auth/me') return meReply(superAdmin);
      if (url.startsWith('/api/admin/users') && method === 'GET') {
        return { status: 200, body: { users } };
      }
      if (url === '/api/admin/users' && method === 'POST') {
        const created = makeAdminUser({
          id: 'u-new',
          username: 'new.user',
          displayName: 'New User',
          email: 'new@example.com',
          role: 'ADMIN',
          assignedPermissions: ['dashboard.view', 'exports.all'],
          mustChangePassword: true,
        });
        users = [...users, created];
        void body;
        return { status: 201, body: { user: created } };
      }
      return undefined;
    });

    renderUsers();
    await screen.findByText('Bob Builder');

    fireEvent.click(screen.getByRole('button', { name: 'Create user' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByRole('heading', { name: 'Create user' })).toBeTruthy();

    fireEvent.change(within(dialog).getByLabelText('Username'), { target: { value: 'new.user' } });
    fireEvent.change(within(dialog).getByLabelText('Display name'), { target: { value: 'New User' } });
    fireEvent.change(within(dialog).getByLabelText(/Email/), { target: { value: 'new@example.com' } });
    fireEvent.change(within(dialog).getByLabelText('Role'), { target: { value: 'ADMIN' } });

    // Only the five ADMIN-assignable permissions are offered.
    const checkboxes = within(dialog).getAllByRole('checkbox') as HTMLInputElement[];
    expect(checkboxes).toHaveLength(5);
    const checkboxNames = checkboxes.map((box) => box.closest('label')?.textContent ?? '');
    expect(checkboxNames.some((name) => /Manage users|Manage roles|Manage all locations/i.test(name))).toBe(false);
    expect(checkboxNames.some((name) => /system configuration/i.test(name))).toBe(false);

    const dashboard = within(dialog).getByLabelText(/View dashboard/) as HTMLInputElement;
    const usersView = within(dialog).getByLabelText(/View user directory/) as HTMLInputElement;
    const exportsAll = within(dialog).getByLabelText(/Export all locations/) as HTMLInputElement;
    expect(dashboard.checked).toBe(true);
    expect(usersView.checked).toBe(true);
    expect(exportsAll.checked).toBe(false);

    fireEvent.click(usersView);
    fireEvent.click(exportsAll);

    fireEvent.click(within(dialog).getByRole('button', { name: /Generate/i }));
    const passwordInput = within(dialog).getByPlaceholderText(
      'Set or generate a temporary password',
    ) as HTMLInputElement;
    expect(passwordInput.value.length).toBeGreaterThanOrEqual(12);
    expect(passwordInput.value).toMatch(/[A-Za-z]/);
    expect(passwordInput.value).toMatch(/[0-9]/);

    fireEvent.click(within(dialog).getByRole('button', { name: 'Create user' }));

    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    const postCall = mock.calls.find((call) => call.method === 'POST' && call.url === '/api/admin/users');
    expect(postCall?.headers['x-csrf-token']).toBe(CSRF);
    expect(postCall?.body).toEqual({
      username: 'new.user',
      displayName: 'New User',
      email: 'new@example.com',
      role: 'ADMIN',
      password: passwordInput.value,
      permissions: ['dashboard.view', 'exports.all'],
    });

    expect((await screen.findByRole('status')).textContent).toContain('Created @new.user');
    expect(await screen.findByText('New User')).toBeTruthy();
  });

  it('edits username, display name, role and permissions and surfaces server errors', async () => {
    let users = [{ ...superAdmin, locationCount: 0 }, { ...bob, locationCount: 0 }];
    const mock = installFetchMock(({ url, method, body }) => {
      if (url === '/api/auth/me') return meReply(superAdmin);
      if (url.startsWith('/api/admin/users') && method === 'GET') {
        return { status: 200, body: { users } };
      }
      if (url === '/api/admin/users/u-bob' && method === 'PATCH') {
        const payload = body as { username: string; displayName: string; permissions: string[] };
        if (payload.username === 'taken') {
          return {
            status: 409,
            body: { error: { code: 'CONFLICT', message: 'That username is already taken.' } },
          };
        }
        const updated = {
          ...bob,
          username: payload.username,
          displayName: payload.displayName,
          role: 'ADMIN' as const,
          assignedPermissions: payload.permissions as never,
          permissions: ['locations.own', ...payload.permissions] as never,
        };
        users = [users[0], updated];
        return { status: 200, body: { user: updated } };
      }
      return undefined;
    });

    renderUsers();
    await screen.findByText('Bob Builder');

    fireEvent.click(screen.getByRole('button', { name: 'Edit bob' }));
    let dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByRole('heading', { name: 'Edit user — @bob' })).toBeTruthy();

    fireEvent.change(within(dialog).getByLabelText('Username'), { target: { value: 'taken' } });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Save changes' }));
    expect((await within(dialog).findByRole('alert')).textContent).toContain(
      'That username is already taken.',
    );
    expect(screen.getByRole('dialog')).toBeTruthy();

    fireEvent.change(within(dialog).getByLabelText('Username'), { target: { value: 'robert' } });
    fireEvent.change(within(dialog).getByLabelText('Display name'), {
      target: { value: 'Robert Builder' },
    });
    fireEvent.change(within(dialog).getByLabelText('Role'), { target: { value: 'ADMIN' } });
    fireEvent.click(within(dialog).getByLabelText(/View all locations/));
    fireEvent.click(within(dialog).getByRole('button', { name: 'Save changes' }));

    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    const patchCall = mock.calls.find(
      (call) => call.method === 'PATCH' && (call.body as { username: string }).username === 'robert',
    );
    expect(patchCall?.url).toBe('/api/admin/users/u-bob');
    expect(patchCall?.body).toEqual({
      username: 'robert',
      displayName: 'Robert Builder',
      email: 'bob@example.com',
      role: 'ADMIN',
      permissions: ['dashboard.view', 'users.view', 'locations.view_all'],
    });
    expect((await screen.findByRole('status')).textContent).toContain('Saved changes to @robert.');
    expect(await screen.findByText('Robert Builder')).toBeTruthy();
    expect(screen.getByText(/@robert · bob@example\.com/)).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Edit robert' })).toBeTruthy();

    // Re-open and switch the role back to USER: permissions are omitted/hidden and cleared.
    fireEvent.click(screen.getByRole('button', { name: 'Edit robert' }));
    dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByLabelText('Role'), { target: { value: 'USER' } });
    expect(within(dialog).queryByRole('checkbox')).toBeNull();
    fireEvent.click(within(dialog).getByRole('button', { name: 'Save changes' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    const secondPatch = mock.calls.filter((call) => call.method === 'PATCH')[2];
    expect((secondPatch?.body as { permissions: string[] }).permissions).toEqual([]);
  });

  it('resets a password, deactivates/activates accounts and deletes users after confirmation', async () => {
    const mock = installFetchMock(({ url, method, body }) => {
      if (url === '/api/auth/me') return meReply(superAdmin);
      if (url.startsWith('/api/admin/users') && method === 'GET') {
        return { status: 200, body: { users: [{ ...superAdmin, locationCount: 0 }, { ...bob, locationCount: 0 }, carol] } };
      }
      if (url === '/api/admin/users/u-bob/reset-password' && method === 'POST') {
        void body;
        return { status: 204 };
      }
      if (url === '/api/admin/users/u-bob/status' && method === 'POST') {
        const nextActive = (body as { isActive: boolean }).isActive;
        return { status: 200, body: { user: { ...bob, isActive: nextActive, mustChangePassword: !nextActive ? bob.mustChangePassword : !nextActive } } };
      }
      if (url === '/api/admin/users/u-carol/status' && method === 'POST') {
        return { status: 200, body: { user: { ...carol, isActive: true } } };
      }
      if (url === '/api/admin/users/u-bob' && method === 'DELETE') return { status: 204 };
      return undefined;
    });

    renderUsers();
    await screen.findByText('Bob Builder');

    // Reset password
    fireEvent.click(screen.getByRole('button', { name: 'Reset password for bob' }));
    let dialog = await screen.findByRole('dialog');
    fireEvent.click(within(dialog).getByRole('button', { name: /Generate/i }));
    const resetInput = within(dialog).getByPlaceholderText(
      'Set or generate a temporary password',
    ) as HTMLInputElement;
    const generated = resetInput.value;
    expect(generated.length).toBeGreaterThanOrEqual(12);
    fireEvent.click(within(dialog).getByRole('button', { name: 'Reset password' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    const resetCall = mock.calls.find((call) => call.url === '/api/admin/users/u-bob/reset-password');
    expect(resetCall?.body).toEqual({ newPassword: generated });
    expect(resetCall?.headers['x-csrf-token']).toBe(CSRF);
    expect((await screen.findByRole('status')).textContent).toContain(
      'Password reset for @bob. Their sessions were revoked',
    );

    // Deactivate bob (confirmation required)
    fireEvent.click(screen.getByRole('button', { name: 'Deactivate bob' }));
    dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByRole('heading', { name: 'Deactivate account?' })).toBeTruthy();
    fireEvent.click(within(dialog).getByRole('button', { name: 'Deactivate' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    const deactivateCall = mock.calls.find((call) => call.url === '/api/admin/users/u-bob/status');
    expect(deactivateCall?.body).toEqual({ isActive: false });
    expect((await screen.findByRole('status')).textContent).toContain(
      'Deactivated @bob and revoked all of their sessions.',
    );
    expect(await screen.findByRole('button', { name: 'Activate bob' })).toBeTruthy();

    // Activate carol
    fireEvent.click(screen.getByRole('button', { name: 'Activate carol' }));
    dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByRole('heading', { name: 'Activate account?' })).toBeTruthy();
    fireEvent.click(within(dialog).getByRole('button', { name: 'Activate' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    expect((await screen.findByRole('status')).textContent).toContain('Activated @carol.');
    expect(await screen.findByRole('button', { name: 'Deactivate carol' })).toBeTruthy();

    // Delete bob (confirmation required)
    fireEvent.click(screen.getByRole('button', { name: 'Delete bob' }));
    dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByRole('heading', { name: 'Delete user permanently?' })).toBeTruthy();
    expect(dialog.textContent).toContain('@bob (Bob Builder)');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Delete user' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    const deleteCall = mock.calls.find((call) => call.url === '/api/admin/users/u-bob' && call.method === 'DELETE');
    expect(deleteCall?.headers['x-csrf-token']).toBe(CSRF);
    expect((await screen.findByRole('status')).textContent).toContain(
      'Deleted @bob and all of their saved locations.',
    );
    await waitFor(() => expect(screen.queryByText('Bob Builder')).toBeNull());
    expect(screen.queryByRole('button', { name: 'Delete bob' })).toBeNull();
  });

  it('sends server-side search and filters, and reports creation errors without closing the dialog', async () => {
    const mock = installFetchMock(({ url, method }) => {
      if (url === '/api/auth/me') return meReply(superAdmin);
      if (url.startsWith('/api/admin/users') && method === 'GET') {
        return { status: 200, body: { users: [{ ...bob, locationCount: 0 }] } };
      }
      if (url === '/api/admin/users' && method === 'POST') {
        return {
          status: 409,
          body: { error: { code: 'CONFLICT', message: 'That username is already taken.' } },
        };
      }
      return undefined;
    });

    renderUsers();
    await screen.findByText('Bob Builder');
    const userCalls = () => mock.calls.filter((call) => call.url.startsWith('/api/admin/users') && call.method === 'GET').map((call) => call.url);
    expect(userCalls()).toEqual(['/api/admin/users']);

    fireEvent.change(screen.getByLabelText('Role'), { target: { value: 'ADMIN' } });
    await waitFor(() => expect(userCalls()).toContain('/api/admin/users?role=ADMIN'));

    fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'disabled' } });
    await waitFor(() => expect(userCalls()).toContain('/api/admin/users?role=ADMIN&status=disabled'));

    fireEvent.change(screen.getByLabelText('Search users'), { target: { value: '  ali  ' } });
    fireEvent.click(screen.getByRole('button', { name: 'Apply' }));
    await waitFor(() => expect(userCalls()).toContain('/api/admin/users?search=ali&role=ADMIN&status=disabled'));
    expect(screen.getByText('Filters active.')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Clear filters' }));
    await waitFor(() => expect(userCalls().filter((url) => url === '/api/admin/users').length).toBeGreaterThanOrEqual(2));
    expect(screen.queryByText('Filters active.')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Create user' }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(within(dialog).getByLabelText('Username'), { target: { value: 'bob' } });
    fireEvent.change(within(dialog).getByLabelText('Display name'), { target: { value: 'Another Bob' } });
    fireEvent.change(within(dialog).getByPlaceholderText('Set or generate a temporary password'), {
      target: { value: 'StrongPass123' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Create user' }));

    expect((await within(dialog).findByRole('alert')).textContent).toContain(
      'That username is already taken.',
    );
    expect(screen.getByRole('dialog')).toBeTruthy();
    const postCall = mock.calls.find((call) => call.method === 'POST' && call.url === '/api/admin/users');
    expect(postCall?.body).toEqual({
      username: 'bob',
      displayName: 'Another Bob',
      email: '',
      role: 'USER',
      password: 'StrongPass123',
    });
  });

  it('shows a read-only directory for an ADMIN with users.view and no management controls', async () => {
    const viewer = makeUser({
      id: 'admin-viewer',
      username: 'viewer',
      displayName: 'Viewer Admin',
      role: 'ADMIN',
      assignedPermissions: ['users.view'],
      permissions: ['locations.own', 'exports.own', 'profile.manage', 'users.view'],
    });
    const mock = installFetchMock(({ url }) => {
      if (url === '/api/auth/me') return meReply(viewer);
      if (url.startsWith('/api/admin/users')) {
        return { status: 200, body: { users: [{ ...superAdmin, locationCount: 0 }, { ...bob, locationCount: 0 }] } };
      }
      return undefined;
    });

    renderUsers();
    expect(await screen.findByText('Bob Builder')).toBeTruthy();
    expect(screen.getByText(/You have read-only access to the user directory/i)).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Create user' })).toBeNull();
    expect(screen.queryByRole('button', { name: /^Edit / })).toBeNull();
    expect(screen.queryByRole('button', { name: /^Reset password for / })).toBeNull();
    expect(screen.queryByRole('button', { name: /^Deactivate / })).toBeNull();
    expect(screen.queryByRole('button', { name: /^Activate / })).toBeNull();
    expect(screen.queryByRole('button', { name: /^Delete / })).toBeNull();
    expect(screen.getByText('Root Admin')).toBeTruthy();
    expect(mock.calls.some((call) => call.method !== 'GET')).toBe(false);
  });
});
