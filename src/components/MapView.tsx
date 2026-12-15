import { useEffect, useRef } from 'react';
import type { MapFocusRequest, SelectionSource } from '../types/location';

interface MapViewProps {
  /** Loaded `google` namespace (from useGoogleMaps). Only rendered when ready. */
  googleNs: typeof google;
  /** Current selection, used to position the marker (+ GPS accuracy circle). */
  selected: { lat: number; lng: number; accuracyMeters?: number } | null;
  /** Centre/zoom requests (e.g. from "My Current Location"). */
  focusRequest: MapFocusRequest | null;
  isDark: boolean;
  /** Called instantly on map click and when the marker drag ends. */
  onPick: (lat: number, lng: number, source: SelectionSource) => void;
}

/** Subtle dark map styling applied in dark mode (labels/roads tuned down). */
const DARK_MAP_STYLES: google.maps.MapTypeStyle[] = [
  { elementType: 'geometry', stylers: [{ color: '#0f172a' }] },
  { elementType: 'labels.icon', stylers: [{ visibility: 'off' }] },
  { elementType: 'labels.text.fill', stylers: [{ color: '#94a3b8' }] },
  { elementType: 'labels.text.stroke', stylers: [{ color: '#0f172a' }] },
  { featureType: 'administrative', elementType: 'geometry', stylers: [{ color: '#334155' }] },
  { featureType: 'poi', stylers: [{ visibility: 'off' }] },
  { featureType: 'road', elementType: 'geometry', stylers: [{ color: '#1e293b' }] },
  { featureType: 'road', elementType: 'geometry.stroke', stylers: [{ color: '#0f172a' }] },
  { featureType: 'road', elementType: 'labels.text.fill', stylers: [{ color: '#cbd5e1' }] },
  { featureType: 'transit', stylers: [{ visibility: 'off' }] },
  { featureType: 'water', elementType: 'geometry', stylers: [{ color: '#082f49' }] },
  { featureType: 'water', elementType: 'labels.text.fill', stylers: [{ color: '#7dd3fc' }] },
];

/**
 * Full-screen Google Map.
 *
 * - Clicking anywhere instantly reports the exact lat/lng via `onPick`.
 * - A draggable marker is placed on the picked point; finishing a drag
 *   reports the new coordinates the same way.
 * - `focusRequest` pans/zooms the map (used after geolocation resolves).
 */
export function MapView({ googleNs, selected, focusRequest, isDark, onPick }: MapViewProps) {
  const containerRef = useRef<HTMLDivElement>(null);
  const mapRef = useRef<google.maps.Map | null>(null);
  const markerRef = useRef<google.maps.Marker | null>(null);
  const accuracyCircleRef = useRef<google.maps.Circle | null>(null);
  const onPickRef = useRef(onPick);
  onPickRef.current = onPick;
  const lastFocusNonceRef = useRef<number>(-1);

  // Initialise the map + marker + listeners exactly once per mount.
  useEffect(() => {
    const container = containerRef.current;
    if (!container || mapRef.current) return;

    const map = new googleNs.maps.Map(container, {
      // Neutral world view. This is only the initial viewport — it is NOT
      // presented as a selected location and no coordinates are derived
      // from it.
      center: { lat: 20, lng: 0 },
      zoom: 2,
      minZoom: 2,
      maxZoom: 21,
      mapTypeId: googleNs.maps.MapTypeId.ROADMAP,
      streetViewControl: false,
      mapTypeControl: true,
      mapTypeControlOptions: { style: googleNs.maps.MapTypeControlStyle.HORIZONTAL_BAR },
      fullscreenControl: true,
      rotateControl: false,
      clickableIcons: false,
    });
    mapRef.current = map;

    const marker = new googleNs.maps.Marker({
      map,
      draggable: true,
      title: 'Selected location — drag to adjust',
      visible: false,
      icon: {
        url:
          'data:image/svg+xml;charset=UTF-8,' +
          encodeURIComponent(
            '<svg xmlns="http://www.w3.org/2000/svg" width="40" height="52" viewBox="0 0 40 52">' +
              '<path d="M20 50S3 30.6 3 19a17 17 0 1 1 34 0C37 30.6 20 50 20 50Z" fill="#2563eb" stroke="#ffffff" stroke-width="3"/>' +
              '<circle cx="20" cy="19" r="7.5" fill="#ffffff"/></svg>',
          ),
        scaledSize: new googleNs.maps.Size(40, 52),
        anchor: new googleNs.maps.Point(20, 50),
      },
    });
    markerRef.current = marker;

    const clickListener = map.addListener('click', (event: google.maps.MapMouseEvent) => {
      const latLng = event.latLng;
      if (!latLng) return;
      onPickRef.current(latLng.lat(), latLng.lng(), 'click');
    });

    const dragEndListener = marker.addListener('dragend', () => {
      const position = marker.getPosition();
      if (!position) return;
      onPickRef.current(position.lat(), position.lng(), 'drag');
    });

    return () => {
      clickListener.remove();
      dragEndListener.remove();
      accuracyCircleRef.current?.setMap(null);
      accuracyCircleRef.current = null;
      markerRef.current = null;
      mapRef.current = null;
    };
    // Initialise once; googleNs identity is stable after load.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [googleNs]);

  // Keep the marker (and GPS accuracy circle, when the pick came from GPS)
  // glued to the current selection. Clicks set it instantly; drags already
  // have it in place, so setting the same position is a no-op.
  useEffect(() => {
    const marker = markerRef.current;
    if (!marker) return;
    if (!selected) {
      marker.setVisible(false);
      accuracyCircleRef.current?.setVisible(false);
      return;
    }
    marker.setPosition({ lat: selected.lat, lng: selected.lng });
    marker.setVisible(true);

    const accuracy = selected.accuracyMeters;
    const hasAccuracy =
      typeof accuracy === 'number' && Number.isFinite(accuracy) && accuracy > 0;
    const CircleCtor = googleNs.maps.Circle;
    if (hasAccuracy && typeof CircleCtor === 'function') {
      if (!accuracyCircleRef.current) {
        accuracyCircleRef.current = new CircleCtor({
          map: mapRef.current ?? undefined,
          center: { lat: selected.lat, lng: selected.lng },
          radius: Math.max(accuracy, 5),
          strokeColor: '#2563eb',
          strokeOpacity: 0.7,
          strokeWeight: 1.5,
          fillColor: '#2563eb',
          fillOpacity: 0.12,
          clickable: false,
        });
      } else {
        accuracyCircleRef.current.setCenter({ lat: selected.lat, lng: selected.lng });
        accuracyCircleRef.current.setRadius(Math.max(accuracy, 5));
        accuracyCircleRef.current.setVisible(true);
      }
    } else {
      accuracyCircleRef.current?.setVisible(false);
    }
  }, [selected, googleNs]);

  // Pan/zoom when a focus request arrives (e.g. "My Current Location").
  useEffect(() => {
    const map = mapRef.current;
    if (!map || !focusRequest) return;
    if (focusRequest.nonce === lastFocusNonceRef.current) return;
    lastFocusNonceRef.current = focusRequest.nonce;
    map.panTo({ lat: focusRequest.lat, lng: focusRequest.lng });
    if ((map.getZoom() ?? 0) < focusRequest.zoom) {
      map.setZoom(focusRequest.zoom);
    }
  }, [focusRequest]);

  // Restyle the basemap when the app theme changes.
  useEffect(() => {
    const map = mapRef.current;
    if (!map) return;
    map.setOptions({ styles: isDark ? DARK_MAP_STYLES : [] });
  }, [isDark]);

  return (
    <div
      ref={containerRef}
      className="absolute inset-0 h-full w-full"
      role="application"
      aria-label="Interactive map. Click anywhere to get the exact latitude, longitude and address of that point."
    />
  );
}
