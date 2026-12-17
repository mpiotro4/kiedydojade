import * as L from 'leaflet';
import { cssVar } from '../shared/delay';
import type { LatLon } from '../shared/types';

// Road segments coloured by how much slower than a reference buses crossed them. Shared by the heatmap's views:
// the history now, the live excess later (PLAN.md). The colours are the delay scale's (theme.css), so green means
// "as usual" and red "much slower" on every page.

/** the theme variable for a segment that took {@code ratio} longer than its reference (0.2 = 20% slower) */
export const heatVarName = (ratio: number) =>
  ratio <= -0.1 ? '--early' : ratio < 0.1 ? '--ok' : ratio < 0.25 ? '--d1' : ratio < 0.5 ? '--d3' : '--d6';

/** the legend's bands, fastest first */
export const HEAT_BANDS = ['--early', '--ok', '--d1', '--d3', '--d6'] as const;

export interface DrawnSegment {
  key: string;
  points: LatLon[];
  /** null: no crossings in the window (drawn faint grey, not interactive) */
  ratio: number | null;
  /** too few crossings to trust the colour: drawn dashed and fainter */
  unsure: boolean;
  tooltip: () => string;
}

export class SegmentLayer {
  private readonly group: L.LayerGroup;
  private readonly byKey = new Map<string, L.Polyline>();

  constructor(private readonly map: L.Map) {
    this.group = L.layerGroup().addTo(map);
  }

  /** Draws the segments again; the ones without data first and the slowest last, so the hot ones lie on top. */
  draw(segments: DrawnSegment[]) {
    this.group.clearLayers();
    this.byKey.clear();
    const order = (s: DrawnSegment) => (s.ratio == null ? -Infinity : s.unsure ? -1e6 + s.ratio : s.ratio);
    for (const s of [...segments].sort((a, b) => order(a) - order(b))) {
      const style: L.PolylineOptions = s.ratio == null ? { weight: 2, opacity: .3 }
        : s.unsure ? { weight: 4, opacity: .5, dashArray: '3 7' } : { weight: 5, opacity: .92 };
      const weight = style.weight!;
      const line = L.polyline(s.points, {
        ...style, color: cssVar(s.ratio == null ? '--unk' : heatVarName(s.ratio)), lineCap: 'round', lineJoin: 'round',
        interactive: s.ratio != null,
      });
      if (s.ratio != null) {
        line.bindTooltip(() => s.tooltip(), { sticky: true })
          .on('mouseover', () => line.setStyle({ weight: weight + 3 }).bringToFront())
          .on('mouseout', () => line.setStyle({ weight }));
      }
      this.group.addLayer(line);
      this.byKey.set(s.key, line);
    }
  }

  /** the area of all the drawn segments (invalid when none) */
  bounds(): L.LatLngBounds {
    const b = L.latLngBounds([]);
    this.byKey.forEach(l => b.extend(l.getBounds()));
    return b;
  }

  /** zooms to one segment and shows its figures */
  focus(key: string) {
    const line = this.byKey.get(key);
    if (!line) return;
    this.map.fitBounds(line.getBounds(), { maxZoom: 16, padding: [80, 80] });
    line.bringToFront();
    line.openTooltip(line.getCenter());
  }
}
