/** How the current selection was produced. */
export type SelectionSource = 'click' | 'drag' | 'geolocation' | 'history' | 'saved';

/** A point picked by the user (map click, marker drag, or device GPS). */
export interface SelectedLocation {
  lat: number;
  lng: number;
  /** Full formatted address from the Geocoding API, once resolved. */
  address: string | null;
  /** True while the reverse-geocode request for this point is in flight. */
  addressStatus: 'idle' | 'loading' | 'resolved' | 'unavailable' | 'no-results';
  source: SelectionSource;
  /** GPS accuracy radius in metres (only for geolocation picks). */
  accuracyMeters?: number;
  updatedAt: number;
}

/** A lightweight entry kept in the "Recent locations" history. */
export interface LocationHistoryEntry {
  lat: number;
  lng: number;
  address: string | null;
  source: SelectionSource;
  pickedAt: number;
}

/** A request to centre the map on a point (used by "My Current Location"). */
export interface MapFocusRequest {
  lat: number;
  lng: number;
  /** Monotonic counter so re-selecting the same point still re-centres. */
  nonce: number;
  zoom: number;
}

/**
 * A user-saved location with notes — the persistent record managed by the
 * location notes system. Coordinates are always real picks (map click,
 * marker drag, or a GPS fix); a record is never fabricated.
 */
export interface SavedLocation {
  /** Unique record ID (UUID when available). */
  id: string;
  /** Owning account ID — every locally stored record has an owner. */
  userId?: string;
  /** Username / display name of the owner (present when listed cross-user). */
  ownerUsername?: string;
  ownerDisplayName?: string;
  /** User-given location title/name. */
  title: string;
  lat: number;
  lng: number;
  /** Full address from reverse geocoding; '' when no address was resolved. */
  address: string;
  /** Free-form user notes (may be empty, may be multi-line / Bangla). */
  notes: string;
  /** GPS accuracy radius in metres, when the point came from GPS. */
  accuracyMeters?: number;
  /** How the point was originally picked. */
  source?: SelectionSource;
  /** Starred/favourite flag (default false). */
  favorite?: boolean;
  /** Optional free-form category label, e.g. "Office". */
  category?: string;
  /** Optional tags (user-entered labels). */
  tags?: string[];
  /** Creation time (epoch ms). */
  createdAt: number;
  /** Last-edit time (epoch ms). */
  updatedAt: number;
}

/** Sort order for saved-location lists. */
export type SavedLocationSort = 'newest' | 'oldest';

/** Live GPS fix status shown in the header status pill. */
export type GpsStatus = 'idle' | 'locating' | 'ready' | 'error';
