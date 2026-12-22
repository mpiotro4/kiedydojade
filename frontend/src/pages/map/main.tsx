import { DelayPill, LangSwitch, Logo, mount } from '../../shared/components';
import { t } from '../../shared/i18n';
import { LinePicker, MapView } from '../live/components';
import * as ctl from '../live/controller';
import { detail, error, meta, selection, tables } from '../live/state';
import '../live/live.css';
import './map.css';

// The public page: the live map and nothing else. It shares the map, the line picker and their behaviour with
// the developer's view (/dev). What it asks the server for must be public in deploy/Caddyfile.

function App() {
  document.title = 'Kiedy dojadę – ' + t.header.titles.map;
  return (
    <div class="public-page">
      <header class="page-header">
        <Logo href="/" />
        <h1>{t.header.titles.map}</h1>
        <LinePicker />
        <span class="public-status muted" role="status">{error.value || meta.value}</span>
        <LangSwitch />
      </header>
      <MapView timeBar={false} />
      <BusCard />
    </div>
  );
}

/** the clicked bus: where it goes and how late it is */
function BusCard() {
  const d = detail.value, sel = selection.value;
  if (!d || !sel) return null;
  const bus = tables.value.buses.find(b => b.vehicle === sel.id);
  return (
    <div class="map-overlay bus-card">
      {'message' in d ? <span class="muted">{d.message}</span> : (
        <div>
          <div class="detail-title"><span class="line-badge">{d.trip.line}</span> → {d.trip.direction}</div>
          {bus && <div><DelayPill d={bus.delay} /> <span class="muted">{bus.lastStop || bus.lastStopNote}</span></div>}
        </div>
      )}
      <button class="close" title={t.live.close} onClick={ctl.clearSelection}>✕</button>
    </div>
  );
}

mount(<App />);
