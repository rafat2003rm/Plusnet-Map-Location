// @vitest-environment jsdom
import { cleanup, render } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { MapView } from './MapView';

/**
 * Minimal `google.maps` test double. This exists ONLY so the click/drag
 * wiring can be unit-tested without a live API key — the shipped app
 * always loads the real Google Maps JavaScript API and never fabricates
 * location data.
 */
class FakeSize {
  constructor(
    public width: number,
    public height: number,
  ) {}
}
class FakePoint {
  constructor(
    public x: number,
    public y: number,
  ) {}
}

interface FakeListener {
  event: string;
  handler: (arg?: unknown) => void;
  remove: () => void;
}

class FakeMap {
  static lastInstance: FakeMap | null = null;
  listeners: FakeListener[] = [];
  options: Record<string, unknown>;
  centerCalls: unknown[] = [];
  panTo = vi.fn((latLng: unknown) => {
    this.centerCalls.push(latLng);
  });
  setZoom = vi.fn();
  getZoom = vi.fn(() => 3);
  setOptions = vi.fn();

  constructor(
    public container: HTMLElement,
    options: Record<string, unknown>,
  ) {
    this.options = options;
    FakeMap.lastInstance = this;
  }

  addListener(event: string, handler: (arg?: unknown) => void): FakeListener {
    const listener: FakeListener = { event, handler, remove: vi.fn() };
    this.listeners.push(listener);
    return listener;
  }

  fireClick(lat: number, lng: number) {
    const listener = this.listeners.find((l) => l.event === 'click');
    listener?.handler({ latLng: { lat: () => lat, lng: () => lng } });
  }

  fireClickWithoutLatLng() {
    const listener = this.listeners.find((l) => l.event === 'click');
    listener?.handler({ latLng: null });
  }
}

class FakeMarker {
  static lastInstance: FakeMarker | null = null;
  listeners: FakeListener[] = [];
  position: { lat: number; lng: number } | null = null;
  visible: boolean | undefined;
  setPosition = vi.fn((pos: { lat: number; lng: number }) => {
    this.position = pos;
  });
  setVisible = vi.fn((visible: boolean) => {
    this.visible = visible;
  });
  getPosition = vi.fn(() => (this.position ? { lat: () => this.position!.lat, lng: () => this.position!.lng } : null));

  constructor(public options: Record<string, unknown>) {
    FakeMarker.lastInstance = this;
  }

  addListener(event: string, handler: (arg?: unknown) => void): FakeListener {
    const listener: FakeListener = { event, handler, remove: vi.fn() };
    this.listeners.push(listener);
    return listener;
  }

  fireDragEnd() {
    const listener = this.listeners.find((l) => l.event === 'dragend');
    listener?.handler(undefined);
  }
}

function makeFakeGoogle(): typeof google {
  return {
    maps: {
      Map: FakeMap,
      Marker: FakeMarker,
      Size: FakeSize,
      Point: FakePoint,
      MapTypeId: { ROADMAP: 'roadmap' },
      MapTypeControlStyle: { HORIZONTAL_BAR: 'HORIZONTAL_BAR' },
    },
  } as unknown as typeof google;
}

afterEach(() => {
  cleanup();
  FakeMap.lastInstance = null;
  FakeMarker.lastInstance = null;
});

describe('MapView (mocked google.maps)', () => {
  it('creates a full-screen map and a draggable, initially hidden marker', () => {
    const onPick = vi.fn();
    render(<MapView googleNs={makeFakeGoogle()} selected={null} focusRequest={null} isDark={false} onPick={onPick} />);

    const map = FakeMap.lastInstance;
    const marker = FakeMarker.lastInstance;
    expect(map).not.toBeNull();
    expect(map?.container).toBeTruthy();
    expect(map?.options).toMatchObject({ zoom: 2, mapTypeId: 'roadmap' });
    expect(marker?.options).toMatchObject({ draggable: true, visible: false });
  });

  it('reports exact coordinates instantly on map click (no extra button)', () => {
    const onPick = vi.fn();
    render(<MapView googleNs={makeFakeGoogle()} selected={null} focusRequest={null} isDark={false} onPick={onPick} />);

    FakeMap.lastInstance?.fireClick(40.741061, -73.989699);
    expect(onPick).toHaveBeenCalledTimes(1);
    expect(onPick).toHaveBeenCalledWith(40.741061, -73.989699, 'click');
  });

  it('ignores clicks that carry no latLng', () => {
    const onPick = vi.fn();
    render(<MapView googleNs={makeFakeGoogle()} selected={null} focusRequest={null} isDark={false} onPick={onPick} />);

    FakeMap.lastInstance?.fireClickWithoutLatLng();
    expect(onPick).not.toHaveBeenCalled();
  });

  it('positions and shows the marker at the selected point', () => {
    const onPick = vi.fn();
    const googleNs = makeFakeGoogle();
    const { rerender } = render(
      <MapView googleNs={googleNs} selected={null} focusRequest={null} isDark={false} onPick={onPick} />,
    );
    rerender(
      <MapView
        googleNs={googleNs}
        selected={{ lat: 51.507351, lng: -0.127758 }}
        focusRequest={null}
        isDark={false}
        onPick={onPick}
      />,
    );

    const marker = FakeMarker.lastInstance;
    expect(marker?.setPosition).toHaveBeenCalledWith({ lat: 51.507351, lng: -0.127758 });
    expect(marker?.setVisible).toHaveBeenCalledWith(true);
  });

  it('reports new coordinates when the marker drag ends', () => {
    const onPick = vi.fn();
    const googleNs = makeFakeGoogle();
    const { rerender } = render(
      <MapView
        googleNs={googleNs}
        selected={{ lat: 40.741061, lng: -73.989699 }}
        focusRequest={null}
        isDark={false}
        onPick={onPick}
      />,
    );
    expect(FakeMarker.lastInstance?.position).toEqual({ lat: 40.741061, lng: -73.989699 });

    // Simulate the user dragging the pin to a new point.
    const marker = FakeMarker.lastInstance!;
    marker.position = { lat: 40.742001, lng: -73.988101 };
    marker.fireDragEnd();

    expect(onPick).toHaveBeenCalledWith(40.742001, -73.988101, 'drag');
    void rerender;
  });

  it('pans and zooms when a focus request arrives (My Current Location)', () => {
    const onPick = vi.fn();
    const googleNs = makeFakeGoogle();
    const { rerender } = render(
      <MapView googleNs={googleNs} selected={null} focusRequest={null} isDark={false} onPick={onPick} />,
    );
    rerender(
      <MapView
        googleNs={googleNs}
        selected={null}
        focusRequest={{ lat: 35.6762, lng: 139.6503, nonce: 1, zoom: 16 }}
        isDark={false}
        onPick={onPick}
      />,
    );

    const map = FakeMap.lastInstance!;
    expect(map.panTo).toHaveBeenCalledWith({ lat: 35.6762, lng: 139.6503 });
    expect(map.setZoom).toHaveBeenCalledWith(16);
  });
});
