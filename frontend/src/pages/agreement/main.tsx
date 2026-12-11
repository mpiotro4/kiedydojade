import { useState } from 'preact/hooks';
import { getJson } from '../../shared/api';
import { EmptyRow, Header, mount } from '../../shared/components';
import { pct, plDateTime } from '../../shared/format';
import { useInterval, useMount } from '../../shared/hooks';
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
      <Header page="agreement" title="Zgodność naszego dopasowania z GTFS-RT" />
      <main>
        <div class="muted">Pozycje, które przeszły filtry. GTFS-RT (mkuran.pl) służy tylko do porównania.</div>
        {err && <div class="err">{err}</div>}
        {!d ? <div>ładowanie…</div> : <Report d={d} />}
      </main>
    </>
  );
}

function Report({ d }: { d: Agreement }) {
  const c = d.counts;
  return (
    <>
      <div class="tiles">
        <div><div class="big">{pct(c.agree, c.both)}</div><div class="muted">zgodność ({c.agree} / {c.both} pozycji z oboma dopasowaniami)</div></div>
        <div><div class="big">{c.disagree ?? 0}</div><div class="muted">niezgodnych pozycji</div></div>
        <div><div class="big">{c.total}</div><div class="muted">pozycji od {plDateTime(c.first)} do {plDateTime(c.last)}</div></div>
      </div>

      <h2>Pokrycie</h2>
      <table><tbody>
        <tr><td>oba dopasowane</td><td>{c.both ?? 0}</td></tr>
        <tr><td>tylko my</td><td>{c.only_ours ?? 0}</td></tr>
        <tr><td>tylko GTFS-RT</td><td>{c.only_rt ?? 0}</td></tr>
        <tr><td>żadne</td><td>{c.neither ?? 0}</td></tr>
      </tbody></table>

      <h2>Według statusu naszego dopasowania</h2>
      <table>
        <thead><tr><th>status</th><th>pozycji</th><th>z GTFS-RT</th><th>zgodnych</th><th>zgodność</th></tr></thead>
        <tbody>{d.by_status.map(r => (
          <tr key={r.match_status}><td>{r.match_status}</td><td>{r.n}</td><td>{r.with_rt}</td><td>{r.agree ?? 0}</td><td>{pct(r.agree, r.with_rt)}</td></tr>
        ))}</tbody>
      </table>

      <h2>Przykłady niezgodności</h2>
      <div class="scroll"><table>
        <thead><tr><th>pojazd</th><th>bryg.</th><th>od</th><th>do</th><th>pozycji</th><th>nasz kurs</th><th>GTFS-RT kurs</th><th>nasz status</th></tr></thead>
        <tbody>{d.mismatches.length ? d.mismatches.map((m, i) => (
          <tr key={i}><td>{m.vehicle}</td><td>{m.brigade}</td><td>{plDateTime(m.from_time)}</td><td>{plDateTime(m.to_time)}</td><td>{m.n}</td>
            <td>{m.our_trip_id}</td><td>{m.rt_trip_id}</td><td>{m.match_status}</td></tr>
        )) : <EmptyRow cols={8}>brak</EmptyRow>}</tbody>
      </table></div>

      <h2>Powody braku naszego dopasowania</h2>
      <table><tbody>{d.unmatched_reasons.length
        ? d.unmatched_reasons.map(r => <tr key={r.match_reason}><td>{r.match_reason}</td><td>{r.n}</td></tr>)
        : <EmptyRow cols={1}>brak</EmptyRow>}</tbody></table>

      <h2>Filtry odczytów</h2>
      <table><tbody>{d.filter_counts.map(r => <tr key={r.filter_status}><td>{r.filter_status}</td><td>{r.n}</td></tr>)}</tbody></table>
    </>
  );
}

mount(<App />);
