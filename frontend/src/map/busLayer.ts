import * as L from 'leaflet';
import { cssVar, delayVar, delayVarName, textOnDelay } from '../shared/delay';
import { esc } from '../shared/format';
import { isTram } from '../shared/lines';

/**
 * One bus on the map, whatever the source (live, a chosen moment, a playback frame).
 * kind: 'delay' = measured (circle in the delay colour with the delay, the line number on a badge), 'planned' = from the timetable (hollow, line number),
 * 'unmatched' = a vehicle not matched to a trip (small grey dot).
 */
export interface MapBus {
  key: string;
  kind: 'delay' | 'planned' | 'unmatched';
  lat: number; lon: number;
  line: string;
  delay_min?: number | null;
  lost?: boolean;                 // no signal: grey, at its last known position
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

/** the delay in whole minutes, as written on the bus */
const delayLabel = ({ lost, delay_min: d }: MapBus) => lost ? '?' : (d == null ? '?' : (d > 0 ? '+' : '') + Math.round(d));

/** the line's badge is under the circle, or over it when the arrow points down */
const badgeAbove = (b: MapBus) => b.bearing != null && Math.cos(b.bearing * Math.PI / 180) < -.4;

/** the badge behind a line number: red for a tram (ZTM's colour), dark for a bus */
const badgeColor = (line: string) => isTram(line) ? '#b60000' : '#1a202c';

/** the line number on a badge at the circle's edge */
function badge(b: MapBus): string {
  const w = b.line.length * 7 + 9, y = badgeAbove(b) ? -4 : 30;
  return `<rect x="${20 - w / 2}" y="${y}" width="${w}" height="14" rx="4" fill="${badgeColor(b.line)}" stroke="#fff" stroke-width="1.5"/>
    <text x="20" y="${y + 10.8}" text-anchor="middle" font-size="10.5" font-weight="700" font-family="system-ui, sans-serif" fill="#fff">${esc(b.line)}</text>`;
}

/**
 * A bus's icon is drawn around (20, 20) and reaches past 0..40 (the arrow, the badge). Its box takes in all of it:
 * Safari cuts what sticks out of an element with a CSS filter (the shadow, map.css). Only the bus itself is for clicking,
 * with a finger-sized circle around it, not the box's empty corners, which cover its neighbours.
 */
const BOX = 64;
const busSvg = (content: string) => `<svg width="${BOX}" height="${BOX}" viewBox="${20 - BOX / 2} ${20 - BOX / 2} ${BOX} ${BOX}">
    <circle class="hit" cx="20" cy="20" r="20" fill="none"/>${content}</svg>`;

// The icons are SVG in the page, so the theme's colours (var(--…)) apply and follow a light/dark switch.
function iconHtml(b: MapBus): string {
  if (b.kind === 'unmatched') {
    return `<svg width="40" height="40" viewBox="0 0 40 40"><circle cx="20" cy="20" r="8" style="fill:var(--unk)" fill-opacity=".8" stroke="#fff" stroke-width="2"/></svg>`;
  }
  if (b.kind === 'planned') {     // hollow circle in the direction colour with the line number (nobody measured a delay)
    const c = dirVar(b.direction_id);
    return busSvg(`${arrow(b.bearing, c)}<circle cx="20" cy="20" r="12.5" fill="#fff" style="stroke:${c}" stroke-width="3.5"/>
      <text x="20" y="24" text-anchor="middle" font-size="11" font-weight="700" font-family="system-ui, sans-serif" fill="#1a202c">${esc(b.line)}</text>`);
  }
  // measured: circle in the delay colour with the delay in minutes, an arrow for the direction of travel
  const fill = b.lost ? 'var(--unk)' : delayVar(b.delay_min), textFill = b.lost ? '#fff' : textOnDelay(b.delay_min);
  const ring = b.selected ? `<circle cx="20" cy="20" r="17" fill="none" style="stroke:var(--ring)" stroke-width="3"/>` : '';
  const label = delayLabel(b);
  return busSvg(`${ring}${arrow(b.bearing, fill)}
    <circle cx="20" cy="20" r="12.5" style="fill:${fill}" stroke="#fff" stroke-width="2.5" ${b.tentative ? 'stroke-dasharray="7 4"' : ''}/>
    <text x="20" y="24.2" text-anchor="middle" font-size="11.5" font-weight="700" font-family="system-ui, sans-serif" fill="${textFill}">${label}</text>${badge(b)}`);
}

/** what the icon shows: when it changes, the icon is rebuilt */
const signature = (b: MapBus) => `${b.kind}|${b.line}|${b.delay_min}|${b.lost}|${b.tentative}|${b.selected}|${b.bearing ?? ''}|${b.direction_id}`;

const icon = (b: MapBus) => {
  const size = b.kind === 'unmatched' ? 40 : BOX;
  return L.divIcon({ className: b.kind === 'unmatched' ? 'bus-dot' : 'bus', iconSize: [size, size], iconAnchor: [size / 2, size / 2], html: iconHtml(b) });
};

/** more buses than this in view are drawn as dots on a canvas; an icon is an SVG element with a shadow, too slow in thousands */
const MAX_ICONS = 120;

/** how the bus looks as a dot on the canvas; highlighted: bigger, with a ring */
function dotStyle(b: MapBus, highlighted: boolean): L.CircleMarkerOptions {
  const planned = b.kind === 'planned', unmatched = b.kind === 'unmatched';
  return {
    radius: unmatched ? (highlighted ? 7 : 4) : highlighted ? 12 : 9,
    weight: highlighted ? 3 : planned ? 2.5 : 1.5,
    color: highlighted ? cssVar('--link') : planned ? cssVar(`--dir${Number(b.direction_id) % 2 ? 1 : 0}`) : '#fff',
    fillColor: planned ? '#fff' : cssVar(unmatched || b.lost ? '--unk' : delayVarName(b.delay_min)),
    fillOpacity: 1,
    dashArray: b.tentative && !highlighted ? '3 2' : '',
  };
}

/** what is written in the dot, as in the icon: the delay, or the line of a bus placed by the timetable */
function dotText(b: MapBus): { text: string; color: string } | null {
  if (b.kind === 'unmatched') return null;
  if (b.kind === 'planned') return { text: b.line, color: '#1a202c' };
  return { text: delayLabel(b), color: b.lost ? '#fff' : textOnDelay(b.delay_min) };
}

/** half the badge's width, and how far below the dot's centre it ends */
const BADGE_X = 15, BADGE_Y = 21;

/** what LabelledDot uses of Leaflet's canvas renderer, which has no public way to draw text */
interface CanvasInternals { _drawing: boolean; _ctx: CanvasRenderingContext2D; _updateCircle(layer: L.CircleMarker): void }

/** a circle marker with a short text in it and the line's badge under it, drawn on the same canvas */
class LabelledDot extends L.CircleMarker {
  label: { text: string; color: string } | null = null;
  line: string | null = null;

  /** the canvas clears and redraws a layer within these bounds, so the badge has to be in them */
  _updateBounds() {
    (L.CircleMarker.prototype as unknown as { _updateBounds(): void })._updateBounds.call(this);
    const { _pxBounds: b, _point: at } = this as unknown as { _pxBounds: L.Bounds; _point: L.Point };
    if (this.line) { b.extend(at.add([-BADGE_X, 0])); b.extend(at.add([BADGE_X, BADGE_Y])); }
  }

  _updatePath() {
    const { _renderer: canvas, _point: at } = this as unknown as { _renderer: CanvasInternals; _point: L.Point };
    canvas._updateCircle(this);
    if (!canvas._drawing || !this.label) return;
    const ctx = canvas._ctx;
    ctx.font = '700 10px system-ui, sans-serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillStyle = this.label.color;
    ctx.fillText(this.label.text, at.x, at.y + .5);
    if (!this.line) return;
    ctx.font = '700 9px system-ui, sans-serif';
    const w = Math.min(ctx.measureText(this.line).width + 6, 2 * BADGE_X - 2);
    ctx.fillStyle = badgeColor(this.line);
    ctx.strokeStyle = '#fff';
    ctx.lineWidth = 1;
    ctx.setLineDash([]);
    ctx.beginPath();
    ctx.roundRect(at.x - w / 2, at.y + 8, w, 11, 3);
    ctx.fill();
    ctx.stroke();
    ctx.fillStyle = '#fff';
    ctx.fillText(this.line, at.x, at.y + 14);
  }
}

const zIndex = (b: MapBus) => (b.kind === 'unmatched' ? 0 : b.selected ? 2000 : 1000);

interface Entry { layer: L.Marker | LabelledDot; sig: string; bus: MapBus }

/**
 * The buses on the map, kept by key: show() moves the ones that stay, redraws one only when what it shows changed,
 * and drops the ones that are gone. Cheap enough to call on every animation frame of a playback.
 *
 * Only the buses in view are on the map. Up to MAX_ICONS of them are full icons; more are dots with the same number
 * on one canvas, which zooming in turns back into icons. While a bus is selected it is the only one shown.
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
    if (layer instanceof LabelledDot) {          // not turned into an icon: that would close its tooltip
      layer.label = dotText(bus);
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
      ? new LabelledDot([b.lat, b.lon], { ...dotStyle(b, false), renderer: this.canvas, bubblingMouseEvents: false })
      : L.marker([b.lat, b.lon], { icon: icon(b), zIndexOffset: zIndex(b) });
    if (layer instanceof LabelledDot) { layer.label = dotText(b); layer.line = b.kind === 'delay' ? b.line : null; }
    const entry: Entry = { layer, sig: signature(b), bus: b };
    layer.bindTooltip(() => entry.bus.tooltip(), { direction: 'top', offset: [0, dot ? -6 : b.kind === 'unmatched' ? -8 : -20],
      className: b.onClick ? 'bus-tip' : '' });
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
    const selected = this.buses.filter(b => b.selected);
    const inView = (selected.length ? selected : this.buses).filter(b => view.contains([b.lat, b.lon]));
    const many = inView.length > MAX_ICONS;
    const seen = new Set<string>();
    for (const b of inView) {
      const key = b.kind + ':' + b.key, dot = many;
      seen.add(key);
      let e = this.pool.get(key);
      if (e && dot !== (e.layer instanceof LabelledDot)) { this.group.removeLayer(e.layer); e = undefined; }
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
