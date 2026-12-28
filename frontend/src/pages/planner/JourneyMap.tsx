import * as L from 'leaflet';
import { useEffect, useRef } from 'preact/hooks';
import { createMap } from '../../map/map';
import { cssVar, delayVarName } from '../../shared/delay';
import { ago, esc, fmtDelay } from '../../shared/format';
import { t } from '../../shared/i18n';
import type { PlanJourney, PlanPlace } from '../../shared/types';
import { isRide, pole } from './journeys';
import { lineColor } from './modes';

const STOPS_FROM_ZOOM = 14;      // closer than this every stop can be clicked

/** The chosen connection on the map with its vehicles; zoomed in, also the stops, each of which can be set as a start or an end. */
export function JourneyMap({ journey, from, to, places, onFrom, onTo }: {
  journey: PlanJourney | null; from: PlanPlace | null; to: PlanPlace | null; places: PlanPlace[];
  onFrom: (p: PlanPlace) => void; onTo: (p: PlanPlace) => void;
}) {
  const el = useRef<HTMLDivElement>(null);
  const map = useRef<L.Map | null>(null);
  const way = useRef<L.LayerGroup | null>(null);
  const dots = useRef<L.LayerGroup | null>(null);
  const fitted = useRef('');
  const pick = useRef({ onFrom, onTo });
  pick.current = { onFrom, onTo };

  useEffect(() => {
    const m = map.current = createMap(el.current!);
    dots.current = L.layerGroup().addTo(m);
    way.current = L.layerGroup().addTo(m);
    const ro = new ResizeObserver(() => m.invalidateSize());
    ro.observe(el.current!);
    return () => { ro.disconnect(); m.remove(); };
  }, []);

  useEffect(() => {
    const m = map.current!;
    const canvas = L.canvas({ padding: 0.2, tolerance: 6 });
    const draw = () => {
      const g = dots.current!;
      g.clearLayers();
      if (m.getZoom() < STOPS_FROM_ZOOM) return;
      const area = m.getBounds().pad(0.1), line = cssVar('--soft'), fill = cssVar('--bg');
      for (const p of places) {
        if (!area.contains([p.lat, p.lon])) continue;
        L.circleMarker([p.lat, p.lon], { renderer: canvas, radius: 5, color: line, weight: 1.5, fillColor: fill, fillOpacity: 1 })
          .bindTooltip(esc(p.name), { direction: 'top', className: 'stop-tip' })
          .on('click', e => { L.DomEvent.stopPropagation(e); m.openPopup(popup(p), [p.lat, p.lon], { offset: [0, -4] }); }).addTo(g);
      }
    };
    const popup = (p: PlanPlace) => {
      const box = document.createElement('div');
      box.className = 'stop-popup';
      const name = box.appendChild(document.createElement('b'));
      name.textContent = p.name;
      const lines = box.appendChild(document.createElement('small'));
      lines.textContent = p.lines.join(' · ');
      const row = box.appendChild(document.createElement('div'));
      for (const [label, set] of [[t.planner.startHere, 'onFrom'], [t.planner.goHere, 'onTo']] as const) {
        const b = row.appendChild(document.createElement('button'));
        b.type = 'button';
        b.textContent = label;
        b.onclick = () => { m.closePopup(); pick.current[set](p); };
      }
      return box;
    };
    draw();
    m.on('moveend', draw);
    return () => { m.off('moveend', draw); canvas.remove(); };
  }, [places]);

  useEffect(() => {
    const g = way.current!, m = map.current!;
    g.clearLayers();
    const bg = cssVar('--bg'), fg = cssVar('--fg');
    const small = el.current!.clientHeight < 350;       // the strip on a phone
    const ends: [PlanPlace, string][] = [];
    if (from) ends.push([from, 'A']);
    if (to) ends.push([to, 'B']);
    const bounds = L.latLngBounds([]);
    for (const leg of journey?.legs ?? []) {
      leg.path.forEach(p => bounds.extend(p));
      if (!isRide(leg)) {
        L.polyline(leg.path, { color: fg, weight: 4, dashArray: '1 7', lineCap: 'round' }).addTo(g);
        continue;
      }
      const color = lineColor(leg);
      L.polyline(leg.path, { color: bg, weight: 9, opacity: 0.9 }).addTo(g);
      L.polyline(leg.path, { color, weight: 5 }).addTo(g);
      leg.stops.forEach((s, i) => {
        const end = i === 0 || i === leg.stops.length - 1;
        L.circleMarker([s.lat, s.lon], { radius: end ? 6 : 3.5, color: end ? fg : color, weight: end ? 2.5 : 1.5, fillColor: bg, fillOpacity: 1 })
          // where to get on stays labelled: which of the poles of the junction it is
          .bindTooltip(`${i === 0 ? `<b>${esc(leg.line)}</b> ` : ''}${esc(pole(s))} <span class="muted">${esc(s.expected)}</span>`,
            { className: 'stop-tip', permanent: i === 0 && !small, direction: 'auto', offset: [0, 0] }).addTo(g);
      });
    }
    for (const leg of journey?.legs ?? []) {
      if (!isRide(leg) || !leg.vehicle) continue;
      const v = leg.vehicle;
      L.marker([v.lat, v.lon], { zIndexOffset: 500, icon: L.divIcon({ className: 'plan-vehicle', iconSize: [0, 0],
        html: `<span style="background:${lineColor(leg)};border-color:${cssVar(delayVarName(v.delay_min))}">${esc(leg.line)}</span>` }) })
        .bindTooltip(`${esc(leg.line)} → ${esc(leg.headsign)}<br>${esc(fmtDelay(v.delay_min))} · ${esc(t.planner.positionAge(ago(v.age_s)))}`,
          { direction: 'top', className: 'stop-tip', offset: [0, -12] }).addTo(g);
    }
    for (const [p, letter] of ends) {
      if (!journey) bounds.extend([p.lat, p.lon]);
      const at: [number, number] = journey ? (letter === 'A' ? [journey.legs[0].from.lat, journey.legs[0].from.lon]
        : [journey.legs[journey.legs.length - 1].to.lat, journey.legs[journey.legs.length - 1].to.lon]) : [p.lat, p.lon];
      L.marker(at, { zIndexOffset: 400, icon: L.divIcon({ className: 'plan-end', iconSize: [0, 0], html: `<span>${letter}</span>` }) })
        .bindTooltip(esc(p.name), { direction: 'top', className: 'stop-tip', offset: [0, -12] }).addTo(g);
    }
    // fit once per connection, so a refresh leaves the user's zoom alone
    const key = [from?.id, to?.id, journey?.id].join('|');
    if (key !== fitted.current && bounds.isValid()) {
      fitted.current = key;
      // not animated: Leaflet drops a second fit made while the first still moves
      m.fitBounds(bounds, { animate: false, padding: small ? [30, 30] : [60, 60], maxZoom: journey ? 16 : 15 });
    }
  }, [journey, from, to]);

  return <div class="plan-map map" ref={el} />;
}
