import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  loginAsAdmin,
  provisionUser,
  startTestServer,
  type ProvisionedUser,
  type TestClient,
  type TestServer,
} from './helpers.js';

let server: TestServer;
let admin: TestClient;
let alice: ProvisionedUser;
let bob: ProvisionedUser;

const DHAKA = { lat: 23.810331, lng: 90.412531 };

function locationBody(overrides: Record<string, unknown> = {}) {
  return {
    title: 'Dhaka Office',
    lat: DHAKA.lat,
    lng: DHAKA.lng,
    address: 'Road 5, Dhanmondi, Dhaka',
    notes: 'Ring the bell at gate 2',
    ...overrides,
  };
}

beforeEach(async () => {
  server = await startTestServer();
  admin = await loginAsAdmin(server);
  alice = await provisionUser(admin, { username: 'alice', finalPassword: 'Al1ceStr0ngPass!' });
  bob = await provisionUser(admin, { username: 'bob', finalPassword: 'B0bStr0ngPass!' });
});

afterEach(async () => {
  await server.close();
});

describe('location ownership and data isolation', () => {
  it('keeps each user’s saved locations private and blocks IDOR attempts', async () => {
    const created = await alice.client.post('/api/locations', locationBody());
    expect(created.status).toBe(201);
    const id = created.body.location.id as string;
    expect(created.body.location.userId).toBe(alice.id);
    expect(created.body.location).toMatchObject({
      title: 'Dhaka Office',
      lat: DHAKA.lat,
      lng: DHAKA.lng,
      address: 'Road 5, Dhanmondi, Dhaka',
      notes: 'Ring the bell at gate 2',
      ownerUsername: 'alice',
    });

    const aliceList = await alice.client.get('/api/locations');
    expect(aliceList.status).toBe(200);
    expect(aliceList.body.locations).toHaveLength(1);

    const bobList = await bob.client.get('/api/locations');
    expect(bobList.status).toBe(200);
    expect(bobList.body.locations).toEqual([]);

    const bobAll = await bob.client.get('/api/locations?scope=all');
    expect(bobAll.status).toBe(403);
    expect(bobAll.body.error.code).toBe('FORBIDDEN');

    // Bob cannot read, edit or delete Alice's record by ID.
    const bobPatch = await bob.client.patch(`/api/locations/${id}`, { title: 'Stolen', notes: 'pwned' });
    expect(bobPatch.status).toBe(404);
    const bobDelete = await bob.client.delete(`/api/locations/${id}`);
    expect(bobDelete.status).toBe(404);

    // Nothing changed for Alice.
    const aliceAfter = await alice.client.get('/api/locations');
    expect(aliceAfter.body.locations[0].title).toBe('Dhaka Office');
    expect(aliceAfter.body.locations[0].notes).toBe('Ring the bell at gate 2');

    // A client-supplied owner field cannot redirect the record to another user.
    const spoof = await bob.client.post('/api/locations', {
      ...locationBody({ title: 'Bob Office' }),
      userId: alice.id,
      ownerId: alice.id,
    });
    expect(spoof.status).toBe(201);
    expect(spoof.body.location.userId).toBe(bob.id);

    expect((await alice.client.get('/api/locations')).body.locations).toHaveLength(1);
    expect((await bob.client.get('/api/locations')).body.locations).toHaveLength(1);

    const adminAll = await admin.get('/api/locations?scope=all');
    expect(adminAll.status).toBe(200);
    expect(adminAll.body.locations).toHaveLength(2);
    expect(adminAll.body.locations.map((loc: any) => loc.ownerUsername).sort()).toEqual(['alice', 'bob']);
  });

  it('authorizes cross-user read, export and management strictly by permission', async () => {
    const created = await alice.client.post('/api/locations', locationBody());
    const aliceLocationId = created.body.location.id as string;

    // An ADMIN with only read permissions can view all records, but cannot manage them.
    const viewer = await provisionUser(admin, {
      username: 'viewer.admin',
      role: 'ADMIN',
      permissions: ['dashboard.view', 'users.view', 'locations.view_all'],
      finalPassword: 'V1ewerStr0ngPass!',
    });
    expect(viewer.user.permissions).toEqual(
      expect.arrayContaining(['locations.own', 'exports.own', 'locations.view_all', 'users.view']),
    );
    expect(viewer.user.permissions).not.toContain('users.manage');

    const viewerAll = await viewer.client.get('/api/locations?scope=all');
    expect(viewerAll.status).toBe(200);
    expect(viewerAll.body.locations).toHaveLength(1);
    expect(viewerAll.body.locations[0].ownerUsername).toBe('alice');

    const viewerMine = await viewer.client.get('/api/locations?scope=mine');
    expect(viewerMine.status).toBe(200);
    expect(viewerMine.body.locations).toEqual([]);

    const viewerPatch = await viewer.client.patch(`/api/locations/${aliceLocationId}`, { title: 'Changed' });
    expect(viewerPatch.status).toBe(404);
    const viewerDelete = await viewer.client.delete(`/api/locations/${aliceLocationId}`);
    expect(viewerDelete.status).toBe(404);

    // Exporting all data requires both locations.view_all and exports.all.
    const viewerExportAll = await viewer.client.post('/api/locations/exports', {
      format: 'csv',
      count: 1,
      scope: 'all',
    });
    expect(viewerExportAll.status).toBe(403);
    const viewerExportOwn = await viewer.client.post('/api/locations/exports', {
      format: 'csv',
      count: 0,
      scope: 'mine',
    });
    expect(viewerExportOwn.status).toBe(204);

    const exporter = await provisionUser(admin, {
      username: 'export.admin',
      role: 'ADMIN',
      permissions: ['exports.all'],
      finalPassword: 'Expl0rterStr0ng1!',
    });
    // exports.all without locations.view_all must not grant a cross-user export.
    const incomplete = await exporter.client.post('/api/locations/exports', {
      format: 'pdf',
      count: 1,
      scope: 'all',
    });
    expect(incomplete.status).toBe(403);

    // Super Admin can manage any user's record (explicit manage_all permission).
    const adminPatch = await admin.patch(`/api/locations/${aliceLocationId}`, {
      title: 'Dhaka Head Office',
      notes: 'Updated by administrator',
    });
    expect(adminPatch.status).toBe(200);
    expect(adminPatch.body.location.title).toBe('Dhaka Head Office');
    expect(adminPatch.body.location.userId).toBe(alice.id);

    const adminDelete = await admin.delete(`/api/locations/${aliceLocationId}`);
    expect(adminDelete.status).toBe(204);
    expect((await alice.client.get('/api/locations')).body.locations).toHaveLength(0);

    // Regular users can export only their own records.
    await alice.client.post('/api/locations', locationBody());
    expect(
      (
        await alice.client.post('/api/locations/exports', {
          format: 'pdf',
          count: 1,
          scope: 'mine',
        })
      ).status,
    ).toBe(204);
    expect(
      (
        await alice.client.post('/api/locations/exports', {
          format: 'pdf',
          count: 1,
          scope: 'all',
        })
      ).status,
    ).toBe(403);
    expect(
      (
        await bob.client.post('/api/locations/exports', {
          format: 'csv',
          count: 0,
          scope: 'all',
        })
      ).status,
    ).toBe(403);

    const exportAudits = server.instance.appDb.db
      .prepare("SELECT detail FROM audit_logs WHERE action = 'locations.exported'")
      .all() as Array<{ detail: string }>;
    expect(exportAudits.length).toBe(2);
    expect(exportAudits.some((row) => row.detail.includes('scope: mine'))).toBe(true);
  });

  it('returns validation errors for malformed data and handles invalid scopes/exports', async () => {
    const cases: Array<Record<string, unknown>> = [
      { ...locationBody(), lat: 91 },
      { ...locationBody(), lng: -181 },
      { ...locationBody(), lat: '23.8' },
      { ...locationBody(), lat: Number.POSITIVE_INFINITY },
      { ...locationBody(), title: '   ' },
      { ...locationBody(), title: 'x'.repeat(121) },
      { ...locationBody(), notes: 'n'.repeat(10_001) },
      { ...locationBody(), accuracyMeters: -5 },
      { ...locationBody(), source: 'evil-source' },
    ];
    for (const body of cases) {
      const response = await alice.client.post('/api/locations', body);
      expect(response.status, JSON.stringify(body).slice(0, 80)).toBe(400);
      expect(['VALIDATION_ERROR', 'INTERNAL_ERROR']).toContain(response.body.error.code);
      expect(response.body.error.code).toBe('VALIDATION_ERROR');
    }

    // Invalid JSON shape.
    const arrayBody = await alice.client.post('/api/locations', [locationBody()]);
    expect(arrayBody.status).toBe(400);

    // Unknown IDs hide behind 404; validation runs for records the caller owns.
    const emptyPatchMissing = await alice.client.patch('/api/locations/does-not-exist', {});
    expect(emptyPatchMissing.status).toBe(404);
    const existing = await alice.client.post('/api/locations', locationBody());
    const emptyPatch = await alice.client.patch(`/api/locations/${existing.body.location.id}`, {});
    expect(emptyPatch.status).toBe(400);

    expect((await alice.client.get('/api/locations?scope=everything')).status).toBe(400);
    expect(
      (
        await alice.client.post('/api/locations/exports', {
          format: 'exe',
          count: 1,
          scope: 'mine',
        })
      ).status,
    ).toBe(400);
    expect(
      (
        await alice.client.post('/api/locations/exports', {
          format: 'csv',
          count: -1,
          scope: 'mine',
        })
      ).status,
    ).toBe(400);
  });

  it('prevents duplicate title+coordinates per user while allowing other users and other points', async () => {
    const first = await alice.client.post('/api/locations', locationBody({ title: 'Office' }));
    expect(first.status).toBe(201);

    const duplicate = await alice.client.post('/api/locations', locationBody({ title: '  office  ' }));
    expect(duplicate.status).toBe(409);
    expect(duplicate.body.error.code).toBe('CONFLICT');
    expect(duplicate.body.error.details).toMatchObject({ code: 'DUPLICATE_LOCATION' });

    // Same title at different coordinates is fine.
    const otherPoint = await alice.client.post(
      '/api/locations',
      locationBody({ lat: 22.3569, lng: 91.7832 }),
    );
    expect(otherPoint.status).toBe(201);

    // Another user may reuse the same title and coordinates.
    const bobSame = await bob.client.post('/api/locations', locationBody({ title: 'Office' }));
    expect(bobSame.status).toBe(201);

    // Editing into a duplicate at the same point is rejected, leaving the record intact.
    const warehouse = await alice.client.post(
      '/api/locations',
      locationBody({ title: 'Warehouse', notes: 'Keep me' }),
    );
    expect(warehouse.status).toBe(201);
    const clash = await alice.client.patch(`/api/locations/${warehouse.body.location.id}`, {
      title: 'OFFICE',
    });
    expect(clash.status).toBe(409);
    const list = await alice.client.get('/api/locations');
    const unchanged = list.body.locations.find((loc: any) => loc.id === warehouse.body.location.id);
    expect(unchanged.title).toBe('Warehouse');
    expect(unchanged.notes).toBe('Keep me');

    const okEdit = await alice.client.patch(`/api/locations/${warehouse.body.location.id}`, {
      title: 'Central Warehouse',
      notes: 'Dock 3',
    });
    expect(okEdit.status).toBe(200);
    expect(okEdit.body.location).toMatchObject({ title: 'Central Warehouse', notes: 'Dock 3' });
  });

  it('stores hostile text inertly and resists SQL injection strings', async () => {
    const xssTitle = '<img src=x onerror=alert(1)>';
    const xssNotes = '<script>alert("xss")</script>\n<img src=x onerror=alert(2)>';
    const xss = await alice.client.post(
      '/api/locations',
      locationBody({ title: xssTitle, notes: xssNotes }),
    );
    expect(xss.status).toBe(201);
    expect(xss.body.location.title).toBe('<img src=x onerror=alert(1)>');
    expect(xss.body.location.notes).toBe(xssNotes);
    expect(xss.headers.get('content-type')).toMatch(/^application\/json/);
    // Returned as JSON data only; never rendered as HTML by the API.
    expect(xss.headers.get('content-security-policy')).not.toContain('unsafe-eval');

    const injection = await server.client().login("' OR '1'='1", "' OR '1'='1' --");
    expect(injection.status).toBe(401);

    const idorId = encodeURIComponent("' OR 1=1 --");
    expect((await bob.client.patch(`/api/locations/${idorId}`, { title: 'x' })).status).toBe(404);
    expect((await bob.client.delete(`/api/locations/${idorId}`)).status).toBe(404);

    // Injection payload in an UPDATE title is just data and cannot affect other rows.
    const updated = await alice.client.patch(`/api/locations/${xss.body.location.id}`, {
      title: "Robert'); DROP TABLE locations;--",
    });
    expect(updated.status).toBe(200);
    expect(updated.body.location.title).toBe("Robert'); DROP TABLE locations;--");
    expect((await bob.client.get('/api/locations')).body.locations).toHaveLength(0);
    expect((await alice.client.get('/api/locations')).body.locations).toHaveLength(1);
  });

  it('enforces the per-user saved-location quota', async () => {
    await server.close();
    server = await startTestServer({ maxLocationsPerUser: 2 });
    admin = await loginAsAdmin(server);
    const user = await provisionUser(admin, { username: 'quota.user' });
    expect((await user.client.post('/api/locations', locationBody({ title: 'One' }))).status).toBe(201);
    expect((await user.client.post('/api/locations', locationBody({ title: 'Two' }))).status).toBe(201);
    const third = await user.client.post('/api/locations', locationBody({ title: 'Three' }));
    expect(third.status).toBe(409);
    expect(third.body.error.message).toMatch(/maximum number/i);
  });
});
