import { useState } from 'preact/hooks';
import { getJson } from '../../shared/api';
import { Header, mount, Section, Share, Stat, Stats, StatusItem, StatusStrip, TableBox } from '../../shared/components';
import { dateTime, pct } from '../../shared/format';
import { t } from '../../shared/i18n';
import { useInterval, useMount } from '../../shared/hooks';
import { DataTable, type Col } from '../../shared/table';
import type { Agreement } from '../../shared/types';
import './agreement.css';

function App() {
  const [d, setD] = useState<Agreement | null>(null);
  const [err, setErr] = useState('');
  const load = () => getJson<Agreement>('/api/agreement').then(x => { setD(x); setErr(''); })
    .catch(e => setErr(t.common.loadError(e)));
  useMount(load);
  useInterval(load, 30000);

  return (
    <>
      <Header page="agreement" title={t.agreement.title} />
      <StatusStrip>
        <StatusItem>{t.agreement.about}</StatusItem>
        {d && <StatusItem>{dateTime(d.counts.first)} – {dateTime(d.counts.last)}</StatusItem>}
        <StatusItem>{t.common.refreshedEvery(30)}</StatusItem>
        {err && <StatusItem level="bad">{err}</StatusItem>}
      </StatusStrip>
      <main class="page-main">
        {!d ? <p class="muted">{t.common.loading}</p> : <Report d={d} />}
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
function CountTable<R>({ rows, label, name, n, empty = t.common.none }:
  { rows: R[]; label: string; name: (r: R) => string; n: (r: R) => number; empty?: string }) {
  const total = Math.max(1, rows.reduce((s, r) => s + n(r), 0));
  const cols: Col<R>[] = [
    { id: 'name', label, value: name },
    { id: 'n', label: t.agreement.positions, num: true, value: n },
    { id: 'share', label: t.agreement.share, num: true, value: n, cell: r => <>{pct(n(r), total)} <Share share={n(r) / total} /></> },
  ];
  return <TableBox><DataTable cols={cols} rows={rows} rowKey={name} empty={empty} sort={{ id: 'n', dir: -1 }} /></TableBox>;
}

type StatusRow = Agreement['by_status'][number];
const STATUS_COLS: Col<StatusRow>[] = [
  { id: 'status', label: t.agreement.status, value: r => r.match_status },
  { id: 'n', label: t.agreement.positions, num: true, value: r => r.n },
  { id: 'rt', label: t.agreement.withRt, num: true, value: r => r.with_rt },
  { id: 'agree', label: t.agreement.agreeing, num: true, value: r => r.agree ?? 0 },
  { id: 'pct', label: t.agreement.agreement, num: true, value: r => (r.with_rt ? (r.agree ?? 0) / r.with_rt : null),
    cell: r => <span class={agreeLevel(r.agree, r.with_rt) === 'ok' ? 'good' : agreeLevel(r.agree, r.with_rt) === 'bad' ? 'bad' : ''}>{pct(r.agree, r.with_rt)}</span> },
];

type Mismatch = Agreement['mismatches'][number];
const MISMATCH_COLS: Col<Mismatch>[] = [
  { id: 'veh', label: t.agreement.vehicle, value: m => m.vehicle },
  { id: 'brig', label: t.agreement.brigade, value: m => m.brigade },
  { id: 'from', label: t.agreement.from, value: m => m.from_time, cell: m => dateTime(m.from_time) },
  { id: 'to', label: t.agreement.to, value: m => m.to_time, cell: m => dateTime(m.to_time) },
  { id: 'n', label: t.agreement.positions, num: true, value: m => m.n },
  { id: 'ours', label: t.agreement.ourTrip, value: m => m.our_trip_id, cls: 'mono' },
  { id: 'rt', label: t.agreement.rtTrip, value: m => m.rt_trip_id, cls: 'mono' },
  { id: 'status', label: t.agreement.ourStatus, value: m => m.match_status },
];

function Report({ d }: { d: Agreement }) {
  const c = d.counts;
  const coverage = [
    { k: t.agreement.both, n: c.both ?? 0 }, { k: t.agreement.onlyOurs, n: c.only_ours ?? 0 },
    { k: t.agreement.onlyRt, n: c.only_rt ?? 0 }, { k: t.agreement.neither, n: c.neither ?? 0 },
  ];
  return (
    <>
      <Section title={t.agreement.summary}>
        <Stats>
          <Stat label={t.agreement.agreementOf(c.agree ?? 0, c.both ?? 0)} value={pct(c.agree, c.both)}
                level={agreeLevel(c.agree, c.both)} />
          <Stat label={t.agreement.disagreeing} value={c.disagree ?? 0} level={c.disagree ? 'warn' : undefined} />
          <Stat label={t.agreement.total} value={c.total} />
          <Stat label={t.agreement.onlyOursOnlyRt} value={`${c.only_ours ?? 0} / ${c.only_rt ?? 0}`} />
        </Stats>
      </Section>

      <div class="grid-2">
        <Section title={t.agreement.coverage} sub={t.agreement.coverageSub}>
          <CountTable rows={coverage} label={t.agreement.matching} name={r => r.k} n={r => r.n} />
        </Section>
        <Section title={t.agreement.byStatus}>
          <TableBox><DataTable cols={STATUS_COLS} rows={d.by_status} rowKey={r => r.match_status} /></TableBox>
        </Section>
        <Section title={t.agreement.reasons}>
          <CountTable rows={d.unmatched_reasons} label={t.agreement.reason} name={r => r.match_reason} n={r => r.n} />
        </Section>
        <Section title={t.agreement.filters}>
          <CountTable rows={d.filter_counts} label={t.agreement.filter} name={r => r.filter_status} n={r => r.n} />
        </Section>
      </div>

      <Section title={t.agreement.mismatches} sub={t.agreement.segments(d.mismatches.length)}>
        <TableBox tall><DataTable cols={MISMATCH_COLS} rows={d.mismatches} rowKey={m => m.vehicle + m.from_time} /></TableBox>
      </Section>
    </>
  );
}

mount(<App />);
