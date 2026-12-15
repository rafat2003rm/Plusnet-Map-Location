import { getDb, type StoredAuditEntry } from '../database/db';
import { randomId } from '../security/passwordCrypto';

/** Append an audit entry. Auditing is best-effort: it must never block the user action. */
export async function logAudit(entry: Omit<StoredAuditEntry, 'id' | 'createdAt'> & { createdAt?: number }): Promise<void> {
  try {
    await getDb().audit.add({
      id: randomId(),
      userId: entry.userId,
      username: entry.username,
      action: entry.action,
      targetType: entry.targetType,
      targetId: entry.targetId,
      detail: entry.detail,
      createdAt: entry.createdAt ?? Date.now(),
    });
  } catch {
    /* best-effort */
  }
}
