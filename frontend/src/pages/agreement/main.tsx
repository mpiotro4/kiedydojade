import { useState } from 'preact/hooks';
import { getJson } from '../../shared/api';
import { Header, mount, Section, Share, Stat, Stats, StatusItem, StatusStrip, TableBox } from '../../shared/components';
import { pct, plDateTime } from '../../shared/format';
import { useInterval, useMount } from '../../shared/hooks';
import { DataTable, type Col } from '../../shared/table';
import type { Agreement } from '../../shared/types';
import './agreement.css';

function App() {
  const [d, setD] = useState<Agreement | null>(null);
  const [err, setErr] = useState('');
  const load = () => getJson<Agreement>('/api/agreement').then(x => { setD(x); setErr(''); })
    .catch(e => setErr('nie można pobrać danych: ' + e));
  useMount(load);
  useInterval(load, 30000);

  return (
    <>
      <Header page="agreement" title="Zgodność z GTFS-RT" />
      <StatusStrip>
        <StatusItem>pozycje, które przeszły filtry; GTFS-RT (mkuran.pl) służy tylko do porównania</StatusItem>
        {d && <StatusItem>{plDateTime(d.counts.first)} – {plDateTime(d.counts.last)}</StatusItem>}
        <StatusItem>odświeżane co 30 s</StatusItem>
        {err && <StatusItem level="bad">{err}</StatusItem>}
      </StatusStrip>
      <main class="page-main">
        {!d ? <p class="muted">ładowanie…</p> : <Report d={d} />}
      </main>
    </>
  );
}

/** level of an agreement share: green from 95 %, amber from 80 % */
const agreeLevel = (a: number | null, of: number | null) => {
  if (!of) return undefined;
  const r = (a ?? 0) / of;
  return r >= 0.95 ? 'ok' : r >= 0.8 ? 'warn' : 'bad';
};

/** a two-column count table (what, how many) with each row's share of the total as a bar */
function CountTable<R>({ rows, label, name, n, empty = 'brak' }:
  { rows: R[]; label: string; name: (r: R) => string; n: (r: R) => number; empty?: string }) {
  const total = Math.max(1, rows.reduce((s, r) => s + n(r), 0));
  const cols: Col<R>[] = [
    { id: 'name', label, value: name },
    { id: 'n', label: 'pozycji', num: true, value: n },
    { id: 'share', label: 'udział', num: true, value: n, cell: r => <>{pct(n(r), total)} <Share share={n(r) / total} /></> },
  ];
  return <TableBox><DataTable cols={cols} rows={rows} rowKey={name} empty={empty} sort={{ id: 'n', dir: -1 }} /></TableBox>;
}

type StatusRow = Agreement['by_status'][number];
const STATUS_COLS: Col<StatusRow>[] = [
  { id: 'status', label: 'status', value: r => r.match_status },
  { id: 'n', label: 'pozycji', num: true, value: r => r.n },
  { id: 'rt', label: 'z GTFS-RT', num: true, value: r => r.with_rt },
  { id: 'agree', label: 'zgodnych', num: true, value: r => r.agree ?? 0 },
  { id: 'pct', label: 'zgodność', num: true, value: r => (r.with_rt ? (r.agree ?? 0) / r.with_rt : null),
    cell: r => <span class={agreeLevel(r.agree, r.with_rt) === 'ok' ? 'good' : agreeLevel(r.agree, r.with_rt) === 'bad' ? 'bad' : ''}>{pct(r.agree, r.with_rt)}</span> },
];

type Mismatch = Agreement['mismatches'][number];
const MISMATCH_COLS: Col<Mismatch>[] = [
  { id: 'veh', label: 'pojazd', value: m => m.vehicle },
  { id: 'brig', label: 'bryg.', value: m => m.brigade },
  { id: 'from', label: 'od', value: m => m.from_time, cell: m => plDateTime(m.from_time) },
  { id: 'to', label: 'do', value: m => m.to_time, cell: m => plDateTime(m.to_time) },
  { id: 'n', label: 'pozycji', num: true, value: m => m.n },
  { id: 'ours', label: 'nasz kurs', value: m => m.our_trip_id, cls: 'mono' },
  { id: 'rt', label: 'GTFS-RT kurs', value: m => m.rt_trip_id, cls: 'mono' },
  { id: 'status', label: 'nasz status', value: m => m.match_status },
];

function Report({ d }: { d: Agreement }) {
  const c = d.counts;
  const coverage = [
    { k: 'oba dopasowane', n: c.both ?? 0 }, { k: 'tylko my', n: c.only_ours ?? 0 },
    { k: 'tylko GTFS-RT', n: c.only_rt ?? 0 }, { k: 'żadne', n: c.neither ?? 0 },
  ];
  return (
    <>
      <Section title="Podsumowanie">
        <Stats>
          <Stat label={`zgodność (${c.agree ?? 0} / ${c.both ?? 0} pozycji z oboma dopasowaniami)`} value={pct(c.agree, c.both)}
                level={agreeLevel(c.agree, c.both)} />
          <Stat label="niezgodnych pozycji" value={c.disagree ?? 0} level={c.disagree ? 'warn' : undefined} />
          <Stat label="pozycji razem" value={c.total} />
          <Stat label="tylko my / tylko GTFS-RT" value={`${c.only_ours ?? 0} / ${c.only_rt ?? 0}`} />
        </Stats>
      </Section>

      <div class="grid-2">
        <Section title="Pokrycie" sub="kto dopasował pozycję do kursu">
          <CountTable rows={coverage} label="dopasowanie" name={r => r.k} n={r => r.n} />
        </Section>
        <Section title="Według statusu naszego dopasowania">
          <TableBox><DataTable cols={STATUS_COLS} rows={d.by_status} rowKey={r => r.match_status} /></TableBox>
        </Section>
        <Section title="Powody braku naszego dopasowania">
          <CountTable rows={d.unmatched_reasons} label="powód" name={r => r.match_reason} n={r => r.n} />
        </Section>
        <Section title="Filtry odczytów">
          <CountTable rows={d.filter_counts} label="filtr" name={r => r.filter_status} n={r => r.n} />
        </Section>
      </div>

      <Section title="Przykłady niezgodności" sub={`${d.mismatches.length} ${d.mismatches.length === 1 ? 'odcinek' : 'odcinków'}`}>
        <TableBox tall><DataTable cols={MISMATCH_COLS} rows={d.mismatches} rowKey={m => m.vehicle + m.from_time} /></TableBox>
      </Section>
    </>
  );
}

mount(<App />);
