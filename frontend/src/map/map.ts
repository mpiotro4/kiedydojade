import * as L from 'leaflet';
import 'leaflet/dist/leaflet.css';
import './smoothWheelZoom.js';
import './map.css';
import { getJson } from '../shared/api';
import type { Basemap } from '../shared/types';

declare module 'leaflet' {
  interface MapOptions { smoothWheelZoom?: boolean | 'center'; smoothSensitivity?: number }
}

/** how long the map's credits are shown before they fold into the "i" */
const CREDITS_MS = 5000;

/**
 * The basemap's credits (OpenStreetMap, CARTO) are required by their terms, but may fold away once seen (OSMF's
 * attribution guidelines): shown for a few seconds or until the map is dragged, then an "i" that brings them back.
 */
function foldAttribution(map: L.Map) {
  map.attributionControl.setPrefix(false);   // no "Leaflet" link: nothing requires it
  const box = map.attributionControl.getContainer()!;
  const fold = (folded: boolean) => {
    box.classList.toggle('folded', folded);
    box.tabIndex = folded ? 0 : -1;
    if (folded) { box.setAttribute('role', 'button'); box.setAttribute('aria-label', '© OpenStreetMap, CARTO'); }
    else { box.removeAttribute('role'); box.removeAttribute('aria-label'); }
  };
  fold(false);
  const timer = window.setTimeout(() => fold(true), CREDITS_MS);
  const stop = () => { clearTimeout(timer); fold(true); };
  map.once('dragstart', stop);
  const toggle = (e: Event) => {
    if ((e.target as Element).closest('a')) return;   // a credit's link is followed
    clearTimeout(timer);
    fold(!box.classList.contains('folded'));
  };
  box.addEventListener('click', toggle);
  box.addEventListener('keydown', (e: KeyboardEvent) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); toggle(e); } });
}

/**
 * A Leaflet map in `el` with the server's basemap (CARTO with a key, otherwise OSM shown dimmed: /api/map).
 *
 * Leaflet's own wheel zoom jumps by whole steps after a pause, which feels sluggish with a touchpad pinch or
 * two-finger scroll (many tiny wheel events). The plugin zooms continuously, in proportion to what the fingers do.
 * smoothSensitivity is the zoom speed: raise it if zooming still feels slow, lower it if it overshoots.
 */
export function createMap(el: HTMLElement): L.Map {
  const map = L.map(el, { zoomSnap: 0.25, scrollWheelZoom: false, smoothWheelZoom: true, smoothSensitivity: 6 })
    .setView([52.30, 21.02], 12);
  foldAttribution(map);
  getJson<Basemap>('/api/map').then(b => {
    // Past the provider's deepest zoom Leaflet enlarges its last tiles instead of asking for ones it refuses (CARTO: 403 past 18).
    L.tileLayer(b.url, { maxZoom: 19, maxNativeZoom: b.max_native_zoom, subdomains: b.subdomains, attribution: b.attribution })
      .addTo(map);
    el.classList.toggle('dimmed', b.dimmed);
  });
  return map;
}
