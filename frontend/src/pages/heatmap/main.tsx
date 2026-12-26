import type * as L from 'leaflet';
import { useEffect, useMemo, useRef, useState } from 'preact/hooks';
import { getJson, query } from '../../shared/api';
import { Header, mount, StatusItem, StatusStrip } from '../../shared/components';
import { esc, hm, pad, warsaw } from '../../shared/format';
import { t } from '../../shared/i18n';
import { useRetention } from '../../shared/retention';
import type { Heat, HeatCell, HeatSegment, HeatSegments } from '../../shared/types';
import { createMap } from '../../map/map';
import { HEAT_BANDS, SegmentLayer, type DrawnSegment } from '../../map/segmentLayer';
import './heatmap.css';

// Where buses lose time (PLAN.md, "Nowe funkcje" 3): every road segment coloured by its median crossing time in the
// chosen days and hours against a reference. The filter is kept in the address, so a view can be shared.

/** how long the filter must rest before it is asked for */
const SETTLE_MS = 400;

type Ref = 'typical' | 'schedule';
interface Filter { from: string; to: string; days: string; slotFrom: number; slotTo: number; line: string; ref: Ref }

const DAYS = ['weekday', 'saturday', 'sunday', 'all'];
const HOUR_PRESETS = [   // half-hour slots
  { key: 'morning', from: 12, to: 18 }, { key: 'midday', from: 20, to: 28 },
  { key: 'afternoon', from: 30, to: 38 }, { key: 'evening', from: 38, to: 46 }, { key: 'all', from: 0, to: 48 },
];
const slotTime = (s: number) => hm(s * 30);

const today = () => warsaw(new Date()).slice(0, 10);
function daysBefore(day: string, n: number) {
  const [y, m, d] = day.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d - n)).toISOString().slice(0, 10);
}

function initialFilter(): Filter {
  const q = new URLSearchParams(location.search);
  const num = (k: string, dflt: number) => (q.get(k) != null && !isNaN(+q.get(k)!) ? +q.get(k)! : dflt);
  const to = q.get('to') || today();
  return {
    from: q.get('from') || daysBefore(to, 27), to,
    days: DAYS.includes(q.get('days') ?? '') ? q.get('days')! : 'weekday',
    slotFrom: num('slot_from', 14), slotTo: num('slot_to', 18),
    line: q.get('line') ?? '', ref: q.get('ref') === 'schedule' ? 'schedule' : 'typical',
  };
}

/** seconds as m:ss */
const dur = (s: number) => { const r = Math.round(s); return `${Math.floor(r / 60)}:${pad(r % 60)}`; };
const signed = (s: number) => (s >= 0 ? '+' : '−') + dur(Math.abs(s));
const pctOf = (ratio: number) => (ratio >= 0 ? '+' : '−') + Math.round(Math.abs(ratio) * 100) + '%';

const keyOf = (x: { from: string; to: string }) => x.from + '>' + x.to;
const refOf = (c: HeatCell, ref: Ref) => (ref === 'schedule' ? c.scheduled_s : c.typical_s);
const ratioOf = (c: HeatCell, ref: Ref) => { const r = refOf(c, ref); return r ? c.median_s / r - 1 : null; };

function tooltip(s: HeatSegment, c: HeatCell, ref: Ref) {
  const r = refOf(c, ref);
  const ratio = ratioOf(c, ref);
  return `<b>${esc(s.from_name)} → ${esc(s.to_name)}</b><br>`
    + `${t.heatmap.lines}: ${esc(s.lines.join(', '))} · ${t.heatmap.crossings(c.n)}<br>`
    + `${t.heatmap.median} ${dur(c.median_s)} · ${t.heatmap.range} ${dur(c.p10_s)}–${dur(c.p90_s)}<br>`
    + (r ? `${ref === 'schedule' ? t.heatmap.scheduleTip : t.heatmap.typicalTip} ${dur(r)} · `
      + `${t.heatmap.excess} <b>${signed(c.median_s - r)}</b> (${pctOf(ratio!)})` : '');
}

function App() {
  const mapEl = useRef<HTMLDivElement>(null);
  const map = useRef<L.Map | null>(null);
  const layer = useRef<SegmentLayer | null>(null);
  const fitted = useRef(false);
  const [filter, setFilter] = useState<Filter>(initialFilter);
  const [shapes, setShapes] = useState<HeatSegments | null>(null);
  const [heat, setHeat] = useState<Heat | null>(null);
  const [loading, setLoading] = useState(false);
  const [err, setErr] = useState('');
  const kept = useRetention();

  useEffect(() => {
    map.current = createMap(mapEl.current!);
    layer.current = new SegmentLayer(map.current);
    const resize = new ResizeObserver(() => map.current?.invalidateSize());
    resize.observe(mapEl.current!);
    return () => resize.disconnect();
  }, []);

  useEffect(() => {   // the segments, once the timetable is loaded
    let timer = 0;
    const load = () => getJson<HeatSegments>('/api/segments').then(s => {
      setShapes(s);
      if (!s.segments.length) timer = window.setTimeout(load, 3000);
    }).catch(e => setErr(t.heatmap.segmentsError(e.message)));
    load();
    return () => clearTimeout(timer);
  }, []);

  const params = { from: filter.from, to: filter.to, days: filter.days, slot_from: filter.slotFrom, slot_to: filter.slotTo, line: filter.line };
  useEffect(() => {   // the filter in the address, so the view can be shared
    history.replaceState(null, '', '?' + query({ ...params, ref: filter.ref === 'schedule' ? 'schedule' : null }));
  }, [filter]);

  useEffect(() => {   // the figures, whenever the filter changes (the reference is only drawn differently)
    let current = true;
    // a dragged slider changes the filter at every half hour on the way: only where it rests is asked for
    const timer = window.setTimeout(() => {
      setLoading(true);
      getJson<Heat>('/api/segments/heat?' + query(params))
        .then(h => { if (current) { setErr(''); setHeat(h); } })
        .catch(e => { if (current) setErr(t.heatmap.heatError(e.message)); })
        .finally(() => { if (current) setLoading(false); });
    }, heat ? SETTLE_MS : 0);
    return () => { current = false; clearTimeout(timer); };
  }, [filter.from, filter.to, filter.days, filter.slotFrom, filter.slotTo, filter.line]);

  const cells = useMemo(() => new Map((heat?.segments ?? []).map(c => [keyOf(c), c])), [heat]);
  const minN = heat?.min_n ?? 5;
  // The typical time is the whole day's median, so the whole day against it would always read +0%.
  const wholeDay = filter.slotFrom === 0 && filter.slotTo === 48;
  const ref: Ref = wholeDay ? 'schedule' : filter.ref;
  const shown = useMemo(() => (shapes?.segments ?? []).filter(s => !filter.line || s.lines.includes(filter.line)),
    [shapes, filter.line]);

  useEffect(() => {
    const l = layer.current;
    if (!l) return;
    l.draw(shown.map((s): DrawnSegment => {
      const c = cells.get(keyOf(s));
      const ratio = c ? ratioOf(c, ref) : null;
      return { key: keyOf(s), points: s.points, ratio, unsure: !!c && c.n < minN, tooltip: () => tooltip(s, c!, ref) };
    }));
    const b = l.bounds();
    if (!fitted.current && b.isValid()) { fitted.current = true; map.current?.fitBounds(b, { padding: [30, 30] }); }
  }, [shown, cells, ref, minN]);

  const worst = useMemo(() => shown.flatMap(s => {
    const c = cells.get(keyOf(s));
    const r = c && refOf(c, ref);
    return c && r && c.n >= minN ? [{ s, c, lost: c.median_s - r, ratio: c.median_s / r - 1 }] : [];
  }).sort((a, b) => b.lost - a.lost).slice(0, 15), [shown, cells, ref, minN]);

  const withData = shown.filter(s => cells.has(keyOf(s))).length;
  const set = (patch: Partial<Filter>) => setFilter(f => ({ ...f, ...patch }));

  return (
    <div class="heat-page">
      <Header page="heatmap" title={t.heatmap.title} />
      <StatusStrip>
        {kept && <StatusItem>{t.retention.history(kept.days)}</StatusItem>}
        {shapes && !shapes.segments.length && <StatusItem level="warn">{t.heatmap.noSegments}</StatusItem>}
        {heat && <StatusItem>{t.heatmap.withData(withData, shown.length)}</StatusItem>}
        {loading && <StatusItem>{t.heatmap.loading}</StatusItem>}
        {err && <StatusItem level="bad">{err}</StatusItem>}
      </StatusStrip>
      <div class="heat-body">
        <aside class="heat-side">
          <div class="controls heat-controls">
            <label>{t.heatmap.days}
              <select value={filter.days} onChange={e => set({ days: e.currentTarget.value })}>
                {DAYS.map(d => <option key={d} value={d}>{t.heatmap.dayNames[d]}</option>)}
              </select>
            </label>
            <div class="heat-hours-field">
              <div class="heat-hours-head">
                <span>{t.heatmap.hours}</span>
                <b>{slotTime(filter.slotFrom)}–{slotTime(filter.slotTo)}</b>
              </div>
              <div class="heat-range" style={{ '--a': `${filter.slotFrom / 48 * 100}%`, '--b': `${filter.slotTo / 48 * 100}%` }}>
                <input type="range" min={0} max={48} step={1} value={filter.slotFrom} aria-label={t.heatmap.hoursFrom}
                  onInput={e => { const v = Math.min(+e.currentTarget.value, filter.slotTo - 1); set({ slotFrom: v }); }} />
                <input type="range" min={0} max={48} step={1} value={filter.slotTo} aria-label={t.heatmap.hoursTo}
                  onInput={e => { const v = Math.max(+e.currentTarget.value, filter.slotFrom + 1); set({ slotTo: v }); }} />
              </div>
              <div class="heat-ticks"><span>00</span><span>06</span><span>12</span><span>18</span><span>24</span></div>
              <div class="heat-presets">
                {HOUR_PRESETS.map(p => (
                  <button type="button" key={p.key} class={p.from === filter.slotFrom && p.to === filter.slotTo ? 'on' : ''}
                    onClick={() => set({ slotFrom: p.from, slotTo: p.to })}>{t.heatmap.presets[p.key]}</button>
                ))}
              </div>
            </div>
            <label>{t.heatmap.from}
              <input type="date" value={filter.from} max={filter.to} onChange={e => e.currentTarget.value && set({ from: e.currentTarget.value })} />
            </label>
            <label>{t.heatmap.to}
              <input type="date" value={filter.to} min={filter.from} onChange={e => e.currentTarget.value && set({ to: e.currentTarget.value })} />
            </label>
            <label>{t.heatmap.line}
              <select value={filter.line} onChange={e => set({ line: e.currentTarget.value })}>
                <option value="">{t.heatmap.allLines}</option>
                {(shapes?.lines ?? []).map(l => <option key={l} value={l}>{l}</option>)}
              </select>
            </label>
            <label>{t.heatmap.reference}
              <select value={ref} onChange={e => set({ ref: e.currentTarget.value as Ref })}>
                <option value="typical" disabled={wholeDay}>{t.heatmap.typical}</option>
                <option value="schedule">{t.heatmap.schedule}</option>
              </select>
            </label>
            {wholeDay && <p class="muted heat-ref-note">{t.heatmap.wholeDayNote}</p>}
          </div>

          <div class="legend heat-legend">
            {HEAT_BANDS.map(b => (
              <span key={b}><i style={{ background: `var(${b})` }} />{t.heatmap.legend[({ '--early': 'faster', '--ok': 'ok', '--d1': 'd1', '--d3': 'd3', '--d6': 'd6' } as const)[b]]}</span>
            ))}
            <span><i class="dashed" />{t.heatmap.unsure(minN)}</span>
            <span><i style={{ background: 'var(--unk)', opacity: .4 }} />{t.heatmap.noData}</span>
          </div>

          <div class="section-head heat-worst-head">
            <h2>{t.heatmap.worst}</h2>
            <span class="section-sub">{t.heatmap.worstSub}</span>
          </div>
          {heat && !worst.length && <p class="muted">{t.heatmap.none}</p>}
          {worst.length > 0 && (
            <table class="heat-worst">
              <tbody>
                {worst.map(w => (
                  <tr key={keyOf(w.s)} onClick={() => layer.current?.focus(keyOf(w.s))}>
                    <td>{w.s.from_name} → {w.s.to_name}<div class="muted">{w.s.lines.join(', ')} · {t.heatmap.crossings(w.c.n)}</div></td>
                    <td class="num"><b>{signed(w.lost)}</b><div class="muted">{pctOf(w.ratio)}</div></td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
          <div class="help">{t.heatmap.help}</div>
        </aside>
        <section class="heat-map-wrap"><div class="map heat-map" ref={mapEl} /></section>
      </div>
    </div>
  );
}

mount(<App />);
