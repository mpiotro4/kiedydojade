import { DelayLegend, Header, mount } from '../../shared/components';
import { BusTable, LinePicker, LiveControls, MapView, NextPoll, RoutesLegend, TimeBar, TripDetailView, UnmatchedTable } from './components';
import { error, meta, note } from './state';
import './live.css';

function App() {
  return (
    <>
      <Header page="live" title="Kiedy dojadę">
        <LiveControls />
        <LinePicker />
        <span class="meta">{meta.value}</span>
        <NextPoll />
        <span class="err">{error.value}</span>
        <TimeBar />
      </Header>
      <div class="note">{note.value}</div>
      <MapView />
      <RoutesLegend />
      <DelayLegend>
        <span><span class="dot" style={{ background: 'var(--unk)' }} />brak danych / niedopasowany</span>
        <span class="muted">strzałka = kierunek jazdy · liczba = opóźnienie w min · obwódka przerywana = kierunek niepotwierdzony</span>
      </DelayLegend>
      <main>
        <h2>Pojazdy dopasowane do kursu</h2>
        <BusTable />
        <TripDetailView />
        <h2>Pojazdy niedopasowane</h2>
        <UnmatchedTable />
      </main>
    </>
  );
}

mount(<App />);
