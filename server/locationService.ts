import { randomUUID } from 'node:crypto';
import {
  PERMISSIONS,
  canExportAll,
  canManageAllLocations,
  canViewAllLocations,
  hasPermission,
} from '../shared/auth.js';
import type { AuthenticatedContext } from './authService.js';
import type { AppDatabase } from './database.js';
import { HttpError, conflict, forbidden, notFound } from './errors.js';
import {
  countLocationsForUser,
  deleteLocationRow,
  findDuplicateLocationRow,
  findLocationById,
  insertAuditRow,
  insertLocationRow,
  listAllLocations,
  listLocationsForUser,
  toLocationDto,
  updateLocationRow,
  type LocationDto,
} from './repositories.js';
import {
  normalizeTitleKey,
  validateExportCount,
  validateFormat,
  validateLocationCreate,
  validateLocationUpdate,
  validateScope,
} from './validation.js';

export interface ActorMeta {
  ip: string;
  userAgent: string;
}

function isUniqueConstraintError(error: unknown): boolean {
  if (!(error instanceof Error)) return false;
  return /UNIQUE constraint failed/i.test(error.message);
}

export class LocationService {
  private readonly appDb: AppDatabase;

  constructor(appDb: AppDatabase) {
    this.appDb = appDb;
  }

  private get db() {
    return this.appDb.db;
  }

  private requireOwnAccess(user: AuthenticatedContext['user']): void {
    if (!hasPermission(user, PERMISSIONS.LOCATIONS_OWN) && user.role !== 'SUPER_ADMIN') {
      throw forbidden('Your account cannot manage locations.');
    }
  }

  /** List the caller's records, or every record only when explicitly authorized. */
  list(context: AuthenticatedContext, rawScope: unknown): LocationDto[] {
    const scope = validateScope(rawScope);
    if (scope === 'all') {
      if (!canViewAllLocations(context.user)) {
        throw forbidden('You are not authorized to view other users’ locations.');
      }
      return listAllLocations(this.db);
    }
    return listLocationsForUser(this.db, context.user.id);
  }

  create(context: AuthenticatedContext, body: unknown, meta: ActorMeta): LocationDto {
    this.requireOwnAccess(context.user);
    const input = validateLocationCreate(body);
    const now = Date.now();
    const titleKey = normalizeTitleKey(input.title);

    if (countLocationsForUser(this.db, context.user.id) >= this.appDb.config.maxLocationsPerUser) {
      throw conflict('You have reached the maximum number of saved locations. Delete some records first.');
    }

    const duplicate = findDuplicateLocationRow(this.db, {
      userId: context.user.id,
      titleKey,
      lat: input.lat,
      lng: input.lng,
    });
    if (duplicate) {
      throw conflict(
        `“${duplicate.title}” is already saved at these coordinates. Edit the existing record instead of saving a duplicate.`,
        { code: 'DUPLICATE_LOCATION' },
      );
    }

    const id = randomUUID();
    try {
      this.appDb.transaction(() => {
        insertLocationRow(this.db, {
          id,
          userId: context.user.id,
          title: input.title,
          titleKey,
          lat: input.lat,
          lng: input.lng,
          address: input.address,
          notes: input.notes,
          accuracyMeters: input.accuracyMeters,
          source: input.source,
          now,
        });
        insertAuditRow(this.db, {
          userId: context.user.id,
          username: context.user.username,
          action: 'location.created',
          targetType: 'location',
          targetId: id,
          detail: 'Location record created.',
          ip: meta.ip,
          userAgent: meta.userAgent,
          createdAt: now,
        });
      });
    } catch (error) {
      if (isUniqueConstraintError(error)) {
        throw conflict('A record with the same title and coordinates already exists.', {
          code: 'DUPLICATE_LOCATION',
        });
      }
      throw error;
    }
    const row = findLocationById(this.db, id);
    if (!row) throw new HttpError(500, 'INTERNAL_ERROR', 'Location could not be loaded after saving.');
    return toLocationDto(row, true);
  }

  update(context: AuthenticatedContext, id: string, body: unknown, meta: ActorMeta): LocationDto {
    const existing = findLocationById(this.db, id);
    if (!existing) throw notFound('Location not found.');
    const isOwner = existing.user_id === context.user.id;
    if (!isOwner && !canManageAllLocations(context.user)) {
      // Do not reveal that another user's record exists.
      throw notFound('Location not found.');
    }
    const patch = validateLocationUpdate(body);
    const title = patch.title ?? existing.title;
    const address = patch.address ?? existing.address;
    const notes = patch.notes ?? existing.notes;
    const titleKey = normalizeTitleKey(title);
    const duplicate = findDuplicateLocationRow(this.db, {
      userId: existing.user_id,
      titleKey,
      lat: existing.lat,
      lng: existing.lng,
      excludeId: existing.id,
    });
    if (duplicate) {
      throw conflict(
        `Another record called “${duplicate.title}” already exists at these coordinates.`,
        { code: 'DUPLICATE_LOCATION' },
      );
    }
    const now = Date.now();
    try {
      this.appDb.transaction(() => {
        updateLocationRow(this.db, existing.id, { title, titleKey, address, notes, updatedAt: now });
        insertAuditRow(this.db, {
          userId: context.user.id,
          username: context.user.username,
          action: 'location.updated',
          targetType: 'location',
          targetId: existing.id,
          detail: isOwner ? 'Location record updated.' : `Location record updated on behalf of user ${existing.user_id}.`,
          ip: meta.ip,
          userAgent: meta.userAgent,
          createdAt: now,
        });
      });
    } catch (error) {
      if (isUniqueConstraintError(error)) {
        throw conflict('Another record with the same title and coordinates already exists.', {
          code: 'DUPLICATE_LOCATION',
        });
      }
      throw error;
    }
    const row = findLocationById(this.db, existing.id);
    if (!row) throw notFound('Location not found.');
    return toLocationDto(row, true);
  }

  remove(context: AuthenticatedContext, id: string, meta: ActorMeta): void {
    const existing = findLocationById(this.db, id);
    if (!existing) throw notFound('Location not found.');
    const isOwner = existing.user_id === context.user.id;
    if (!isOwner && !canManageAllLocations(context.user)) {
      throw notFound('Location not found.');
    }
    this.appDb.transaction(() => {
      deleteLocationRow(this.db, existing.id);
      insertAuditRow(this.db, {
        userId: context.user.id,
        username: context.user.username,
        action: 'location.deleted',
        targetType: 'location',
        targetId: existing.id,
        detail: isOwner ? 'Location record deleted.' : `Location record deleted on behalf of user ${existing.user_id}.`,
        ip: meta.ip,
        userAgent: meta.userAgent,
        createdAt: Date.now(),
      });
    });
  }

  recordExport(context: AuthenticatedContext, body: unknown, meta: ActorMeta): void {
    if (typeof body !== 'object' || body === null || Array.isArray(body)) {
      throw new HttpError(400, 'VALIDATION_ERROR', 'Request body must be a JSON object.');
    }
    const record = body as Record<string, unknown>;
    const format = validateFormat(record.format);
    const count = validateExportCount(record.count);
    const scope = validateScope(record.scope);
    if (scope === 'all') {
      if (!canViewAllLocations(context.user) || !canExportAll(context.user)) {
        throw forbidden('You are not authorized to export other users’ locations.');
      }
    }
    insertAuditRow(this.db, {
      userId: context.user.id,
      username: context.user.username,
      action: 'locations.exported',
      targetType: 'export',
      detail: `Exported ${count} record(s) as ${format.toUpperCase()} (scope: ${scope}).`,
      ip: meta.ip,
      userAgent: meta.userAgent,
      createdAt: Date.now(),
    });
  }
}
