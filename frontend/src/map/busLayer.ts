import * as L from 'leaflet';
import { delayVar, textOnDelay } from '../shared/delay';
import { esc } from '../shared/format';

/**
 * One bus on the map, whatever the source (live, a chosen moment, a playback frame).
 * kind: 'delay' = measured (circle in the delay colour), 'planned' = from the timetable (hollow, line number),
 * 'unmatched' = a vehicle not matched to a trip (small grey dot).
 */
export interface MapBus {
  key: string;
  kind: 'delay' | 'planned' | 'unmatched';
  lat: number; lon: number;
  line: string;
  delay_min?: number | null;
  tentative?: boolean;            // direction not confirmed: dashed outline
  bearing?: number | null;        // direction of travel, degrees
  direction_id?: string;
  selected?: boolean;
  tooltip: () => string;          // HTML, built when the tooltip opens
  onClick?: () => void;
}

export const dirVar = (directionId: string | undefined) => `var(--dir${Number(directionId) % 2 ? 1 : 0})`;

const arrow = (bearing: number | null | undefined, fill: string) => bearing == null ? '' :
  `<g transform="rotate(${bearing} 20 20)"><path d="M20 -2 L29 12 L11 12 Z" style="fill:${fill}" stroke="#fff" stroke-width="2" stroke-linejoin="round"/></g>`;

// The icons are SVG in the page, so the theme's colours (var(--…)) apply and follow a light/dark switch.
function iconHtml(b: MapBus): string {
  if (b.kind === 'unmatched') {
    return `<svg width="40" height="40" viewBox="0 0 40 40"><circle cx="20" cy="20" r="8" style="fill:var(--unk)" fill-opacity=".8" stroke="#fff" stroke-width="2"/></svg>`;
  }
  if (b.kind === 'planned') {     // hollow circle in the direction colour with the line number (nobody measured a delay)
    const c = dirVar(b.direction_id);
    return `<svg width="40" height="40" viewBox="0 0 40 40">${arrow(b.bearing, c)}<circle cx="20" cy="20" r="12.5" fill="#fff" style="stroke:${c}" stroke-width="3.5"/>
      <text x="20" y="24" text-anchor="middle" font-size="11" font-weight="700" font-family="system-ui, sans-serif" fill="#1a202c">${esc(b.line)}</text></svg>`;
  }
  // measured: circle in the delay colour with the delay in minutes, an arrow for the direction of travel
  const fill = delayVar(b.delay_min), d = b.delay_min;
  const ring = b.selected ? `<circle cx="20" cy="20" r="17" fill="none" style="stroke:var(--ring)" stroke-width="3"/>` : '';
  const label = d == null ? '?' : (d > 0 ? '+' : '') + Math.round(d);
  return `<svg width="40" height="40" viewBox="0 0 40 40">${ring}${arrow(b.bearing, fill)}
    <circle cx="20" cy="20" r="12.5" style="fill:${fill}" stroke="#fff" stroke-width="2.5" ${b.tentative ? 'stroke-dasharray="7 4"' : ''}/>
    <text x="20" y="24.2" text-anchor="middle" font-size="11.5" font-weight="700" font-family="system-ui, sans-serif" fill="${textOnDelay(d)}">${label}</text></svg>`;
}

/** what the icon shows: when it changes, the icon is rebuilt */
const signature = (b: MapBus) => `${b.kind}|${b.line}|${b.delay_min}|${b.tentative}|${b.selected}|${b.bearing ?? ''}|${b.direction_id}`;

const icon = (b: MapBus) => L.divIcon({ className: b.kind === 'unmatched' ? 'bus-dot' : 'bus', iconSize: [40, 40], iconAnchor: [20, 20], html: iconHtml(b) });

/**
 * The buses on the map, kept by key: show() moves the markers that stay, rebuilds an icon only when what it shows
 * changed, and drops the ones that are gone. Cheap enough to call on every animation frame of a playback.
 */
export class BusLayer {
  private readonly group: L.LayerGroup;
  private readonly pool = new Map<string, { m: L.Marker; sig: string; bus: MapBus }>();
  private hl: string | null = null;

  /** onHover: the pointer entered (bus key) or left (null) a bus, so a table can mark its row */
  constructor(map: L.Map, private readonly onHover?: (key: string | null) => void) { this.group = L.layerGroup().addTo(map); }

  /** marks the buses with this key (from a table row under the pointer); null: none */
  highlight(key: string | null) {
    this.hl = key;
    for (const e of this.pool.values()) this.mark(e);
  }

  private mark(e: { m: L.Marker; bus: MapBus }) {
    const on = this.hl != null && e.bus.key === this.hl;
    e.m.getElement()?.classList.toggle('hl', on);
    e.m.setZIndexOffset(on ? 3000 : e.bus.kind === 'unmatched' ? 0 : e.bus.selected ? 2000 : 1000);
  }

  show(buses: MapBus[]) {
    const seen = new Set<string>();
    for (const b of buses) {
      const key = b.kind + ':' + b.key;
      seen.add(key);
      const e = this.pool.get(key), sig = signature(b);
      if (!e) {
        const m = L.marker([b.lat, b.lon], { icon: icon(b), zIndexOffset: b.kind === 'unmatched' ? 0 : b.selected ? 2000 : 1000 });
        const entry = { m, sig, bus: b };
        m.bindTooltip(() => entry.bus.tooltip(), { direction: 'top', offset: [0, b.kind === 'unmatched' ? -8 : -16] });
        m.on('click', ev => { L.DomEvent.stopPropagation(ev); entry.bus.onClick?.(); });
        m.on('mouseover', () => this.onHover?.(entry.bus.key));
        m.on('mouseout', () => this.onHover?.(null));
        this.group.addLayer(m);
        this.pool.set(key, entry);
        if (this.hl === b.key) this.mark(entry);
      } else {
        e.m.setLatLng([b.lat, b.lon]);
        e.bus = b;
        if (e.sig !== sig) {
          e.m.setIcon(icon(b));       // a new element: the highlight is set again
          e.sig = sig;
          this.mark(e);
        }
      }
    }
    for (const [k, e] of this.pool) if (!seen.has(k)) { this.group.removeLayer(e.m); this.pool.delete(k); }
  }

  clear() { this.show([]); }
}
