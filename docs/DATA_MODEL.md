# Data Model — Plusweb Location v3.3.0

## On-device database

Room/SQLite file `oneclick-location-finder.db`, **schema version 3**
(v3.3.0). Single entity (table `customers`). Room is the single source of
truth for lists, counts, map markers, exports and backups.

**Migration v1 → v2 (`MIGRATION_1_2`, v3.2.4):**
`ALTER TABLE customers ADD COLUMN phone TEXT NOT NULL DEFAULT ''` —
existing rows survive untouched and read back with `phone = ""`.

**Migration v2 → v3 (`MIGRATION_2_3`, v3.3.0):**
four explicit statements add `customerCode`, `floorFlat`, `boxInfo`, and
`photoPath`, each `TEXT NOT NULL DEFAULT ''`. Existing rows, coordinates,
phone numbers, drafts, and timestamps survive unchanged.
`fallbackToDestructiveMigration` is never used.

| Column | Type | Notes |
|---|---|---|
| `id` | TEXT PK | UUID, generated at draft creation |
| `name` | TEXT | Customer name; `""` while draft |
| `latitude` | REAL | Validated −90…90; (0,0) never stored |
| `longitude` | REAL | Validated −180…180 |
| `accuracyMeters` | REAL NULL | GPS accuracy radius; NULL if provider gave none |
| `gpsSource` | TEXT | e.g. `fused_gps`, `fused_network`, `gps`, `network`, `backup` |
| `address` | TEXT | Optional; `""` if never resolved (v3 never blocks saving on lookup) |
| `notes` | TEXT | Optional, ≤10 000 chars |
| `category` | TEXT | Optional label (Shop/Office/…), ≤60 chars |
| `isDraft` | INTEGER | 1 from capture until named; 0 after |
| `createdAt` | INTEGER | Epoch ms of fix/save |
| `updatedAt` | INTEGER | Epoch ms of last edit |
| `phone` | TEXT NOT NULL DEFAULT `''` | Optional phone; ≤32 chars, digits/`+`/`-`/spaces/parens; `""` when absent |
| `customerCode` | TEXT NOT NULL DEFAULT `''` | Optional Customer / PPPoE ID; ≤64 chars |
| `floorFlat` | TEXT NOT NULL DEFAULT `''` | Optional Floor / Flat / Landmark; ≤120 chars |
| `boxInfo` | TEXT NOT NULL DEFAULT `''` | Optional TJ Box / Splitter / Pole; ≤200 chars |
| `photoPath` | TEXT NOT NULL DEFAULT `''` | Optional app-private WebP path under `filesDir/customer_photos/`; device-local and not included in backup JSON |

Indexes: `createdAt`, `name`.

## Record lifecycle

```
GPS fix accepted ──► DRAFT (isDraft=1, name="")
                          │  dismiss sheet / crash / restart → stays DRAFT
                          ▼ name saved
                       NAMED ──edit details/identity/photo (coords unchanged)──► NAMED
                          │
                          └── explicit confirmed delete ──► (row removed)
```

Rules enforced in `CustomerRepository` + `Validation`:

- Draft insert is the first write after a fix — before any naming UI.
- Name required to complete a draft; ≤120 chars, whitespace-collapsed.
- Coordinates immutable after capture (edits never move a customer).
- Deletes are single-record, user-confirmed; nothing auto-expires.

## Queries (DAO)

- `observeAllNewestFirst/OldestFirst`, `observeDrafts`
- `observeSearchNewest/OldestFirst(query, from, to)` — SQL `LIKE` over
  name/phone/customerCode/floorFlat/boxInfo/notes/category/address/coordinates
  + date range (Saved screen)
- `observeTotalCount`, `observeCountSince(dayStart)`, `countInRange`
- `getInRange` (export, chronological), `getAllOnce` (backup/duplicates),
  `getAllPhotoPaths` (v3.3.7: the keep-set for the startup orphan-photo sweep)
- Writes: `insert`, `insertAll`, `completeDraft`, `updateDetails`,
  `updateAddress`, `updatePhotoPath`, `deleteById`

## Duplicate rule (code-first since v3.3.1, separator-insensitive since v3.3.7)

A duplicate = same coordinates at 6-decimal display precision **and** the
same PPPoE / Customer ID (`customerCode`) under
`Validation.normaliseCustomerCode` — trimmed, case-insensitive, and with
whitespace/hyphens/underscores stripped (`PNCM-059` = `pncm 059` =
`PNCM059`). Legacy records without `customerCode` fall back to the name
(ignoring case/extra whitespace). Same place under a different ID/name is
allowed. Manual save warns via a confirmation dialog; backup import skips
duplicates (same id, or same identity key) and never overwrites.

## Backup formats

**v3 (native):**
```json
 {"app":"plusnet-map-location","version":3,"exportedAt":<ms>,
 "encrypted":false,"locations":[{"id","name","latitude","longitude",
 "accuracyMeters","gpsSource","address","notes","category","isDraft",
 "createdAt","updatedAt","phone","customerCode","floorFlat","boxInfo"}]}
```
Encrypted variant: `"encrypted":true,"cipher":{"salt","iv","ciphertext"}`
(Base64; payload is `{"locations":[…]}`). Crypto: PBKDF2-HMAC-SHA256
(210 000 iterations, 16-byte salt) → AES-256-GCM (12-byte IV). The `phone`
key (v3.2.4+) and the three ISP identity keys (v3.3.0+) are optional on
import: older backups import with empty values (100% backward-compatible).
Photos remain device-local and are not embedded in backup JSON.

**Legacy v1 (web app, read support):**
`{app, version:1, data:{users:[…], locations:[{id,title,lat,lng,address,
notes,accuracyMeters,source,category,createdAt,updatedAt}]}}` — `users`
(including password hashes) are ignored; field aliases map to v3 fields.
Encrypted legacy backups use the same PBKDF2/AES-GCM construction over
`{users,locations}` and decrypt identically.

**Migration v2 → v3:** IndexedDB (WebView storage) cannot be read by the
native app. Bridge: create a backup in the old app (Export → Backup),
install v3.0.0, Settings → Import backup → choose the file, confirm the
preview. Verified counts are shown before anything is written.

## Preferences (not records)

`SharedPreferences "app_prefs"`: `language` (`en` default / `bn`),
`theme_mode` (`SYSTEM`/`LIGHT`/`DARK`), persisted map camera and map layer
(`map_layer_mode`: `STREET`/`SATELLITE`/`RASTER_STREET`/`DARK`). No customer
data lives here.

`SharedPreferences "update_prefs"` (v3.2.0 updater): last *validated*
public `version.json` payload + its fetch timestamp (offline gate
fallback) and the skipped optional versionCode. The manifest is public
release metadata — no customer data is stored or sent by the updater.

## Future schema changes

Bump `@Database(version)`, add an explicit `Migration` that transforms rows
in place, and test the upgrade path. Destructive fallback is prohibited.
