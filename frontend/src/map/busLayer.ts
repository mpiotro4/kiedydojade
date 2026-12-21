import * as L from 'leaflet';
import { cssVar, delayVar, delayVarName, textOnDelay } from '../shared/delay';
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

/** more buses than this in view are drawn as dots; an icon is an SVG element with a shadow, too slow in thousands */
const MAX_ICONS = 120;

/** how the bus looks as a dot on the canvas; highlighted: bigger, with a ring */
function dotStyle(b: MapBus, highlighted: boolean): L.CircleMarkerOptions {
  const planned = b.kind === 'planned', unmatched = b.kind === 'unmatched';
  return {
    radius: highlighted ? 9 : unmatched ? 4 : planned ? 5 : 6,
    weight: highlighted ? 3 : planned ? 2.5 : 1.5,
    color: highlighted ? cssVar('--link') : planned ? cssVar(`--dir${Number(b.direction_id) % 2 ? 1 : 0}`) : '#fff',
    fillColor: planned ? '#fff' : cssVar(unmatched ? '--unk' : delayVarName(b.delay_min)),
    fillOpacity: 1,
    dashArray: b.tentative && !highlighted ? '3 2' : '',
  };
}

const zIndex = (b: MapBus) => (b.kind === 'unmatched' ? 0 : b.selected ? 2000 : 1000);

interface Entry { layer: L.Marker | L.CircleMarker; sig: string; bus: MapBus }

/**
 * The buses on the map, kept by key: show() moves the ones that stay, redraws one only when what it shows changed,
 * and drops the ones that are gone. Cheap enough to call on every animation frame of a playback.
 *
 * Only the buses in view are on the map. Up to MAX_ICONS of them are full icons; more are plain dots on one canvas
 * (the selected bus keeps its icon), which zooming in turns back into icons.
 */
export class BusLayer {
  private readonly group: L.LayerGroup;
  private readonly canvas: L.Canvas;
  private readonly pool = new Map<string, Entry>();
  private buses: MapBus[] = [];
  private hl: string | null = null;

  /** onHover: the pointer entered (bus key) or left (null) a bus, so a table can mark its row */
  constructor(private readonly map: L.Map, private readonly onHover?: (key: string | null) => void) {
    map.createPane('bus-dots').style.zIndex = '440';   // above route lines, below the selected trip's stops
    this.canvas = L.canvas({ pane: 'bus-dots', tolerance: 3 });
    this.group = L.layerGroup().addTo(map);
    map.on('moveend', () => this.render());            // other buses are in view, or more or fewer of them
  }

  /** marks the buses with this key (from a table row under the pointer); null: none */
  highlight(key: string | null) {
    const before = this.hl;
    this.hl = key;
    for (const e of this.pool.values()) if (e.bus.key === before || e.bus.key === key) this.mark(e);
  }

  /** redraws the dots, whose colours do not follow a theme switch by themselves */
  restyle() {
    for (const e of this.pool.values()) this.mark(e);
  }

  private mark({ layer, bus }: Entry) {
    const on = this.hl != null && bus.key === this.hl;
    if (layer instanceof L.CircleMarker) {       // not turned into an icon: that would close its tooltip
      layer.setStyle(dotStyle(bus, on));
      layer.setRadius(dotStyle(bus, on).radius!);
      if (on) layer.bringToFront();
    } else {
      layer.getElement()?.classList.toggle('hl', on);
      layer.setZIndexOffset(on ? 3000 : zIndex(bus));
    }
  }

  private create(b: MapBus, dot: boolean): Entry {
    const layer = dot
      ? L.circleMarker([b.lat, b.lon], { ...dotStyle(b, false), renderer: this.canvas, bubblingMouseEvents: false })
      : L.marker([b.lat, b.lon], { icon: icon(b), zIndexOffset: zIndex(b) });
    const entry: Entry = { layer, sig: signature(b), bus: b };
    layer.bindTooltip(() => entry.bus.tooltip(), { direction: 'top', offset: [0, dot ? -6 : b.kind === 'unmatched' ? -8 : -16] });
    layer.on('click', ev => { L.DomEvent.stopPropagation(ev); entry.bus.onClick?.(); });
    layer.on('mouseover', () => this.onHover?.(entry.bus.key));
    layer.on('mouseout', () => this.onHover?.(null));
    this.group.addLayer(layer);
    return entry;
  }

  show(buses: MapBus[]) {
    this.buses = buses;
    this.render();
  }

  private render() {
    const view = this.map.getBounds().pad(0.2);
    const inView = this.buses.filter(b => view.contains([b.lat, b.lon]));
    const many = inView.length > MAX_ICONS;
    const seen = new Set<string>();
    for (const b of inView) {
      const key = b.kind + ':' + b.key, dot = many && !b.selected;
      seen.add(key);
      let e = this.pool.get(key);
      if (e && dot !== (e.layer instanceof L.CircleMarker)) { this.group.removeLayer(e.layer); e = undefined; }
      if (!e) {
        e = this.create(b, dot);
        this.pool.set(key, e);
        if (this.hl === b.key) this.mark(e);
        continue;
      }
      const at = e.layer.getLatLng();
      if (at.lat !== b.lat || at.lng !== b.lon) e.layer.setLatLng([b.lat, b.lon]);
      const sig = signature(b);
      e.bus = b;
      if (e.sig !== sig) {
        if (e.layer instanceof L.Marker) e.layer.setIcon(icon(b));   // a new element: the highlight is set again
        e.sig = sig;
        this.mark(e);
      }
    }
    for (const [k, e] of this.pool) if (!seen.has(k)) { this.group.removeLayer(e.layer); this.pool.delete(k); }
  }

  clear() { this.show([]); }
}
