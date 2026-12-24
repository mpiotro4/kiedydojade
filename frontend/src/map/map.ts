import * as L from 'leaflet';
import 'leaflet/dist/leaflet.css';
import './smoothWheelZoom.js';
import './map.css';
import { getJson } from '../shared/api';
import type { Basemap } from '../shared/types';

declare module 'leaflet' {
  interface MapOptions { smoothWheelZoom?: boolean | 'center'; smoothSensitivity?: number }
}

// Warsaw and the towns its buses reach: the map neither zooms out further nor pans away from them.
const AREA: L.LatLngBoundsLiteral = [[51.7, 19.9], [52.8, 22.1]];
const MIN_ZOOM = 9.5;   // about 50 km across a phone, 160 km across a laptop

/**
 * A Leaflet map in `el` with the server's basemap (CARTO with a key, otherwise OSM shown dimmed: /api/map).
 *
 * Leaflet's own wheel zoom jumps by whole steps after a pause, which feels sluggish with a touchpad pinch or
 * two-finger scroll (many tiny wheel events). The plugin zooms continuously, in proportion to what the fingers do.
 * smoothSensitivity is the zoom speed: raise it if zooming still feels slow, lower it if it overshoots.
 */
export function createMap(el: HTMLElement): L.Map {
  const map = L.map(el, { zoomSnap: 0.25, scrollWheelZoom: false, smoothWheelZoom: true, smoothSensitivity: 6,
    minZoom: MIN_ZOOM, maxBounds: AREA, maxBoundsViscosity: 1 })
    .setView([52.30, 21.02], 12);
  // The basemap's credits stay on the map: CARTO's terms do not let them be hidden or put behind a click.
  map.attributionControl.setPrefix(false);   // no "Leaflet" link: nothing requires it
  getJson<Basemap>('/api/map').then(b => {
    // Past the provider's deepest zoom Leaflet enlarges its last tiles instead of asking for ones it refuses (CARTO: 403 past 18).
    L.tileLayer(b.url, { maxZoom: 19, maxNativeZoom: b.max_native_zoom, subdomains: b.subdomains, attribution: b.attribution })
      .addTo(map);
    el.classList.toggle('dimmed', b.dimmed);
  });
  return map;
}
