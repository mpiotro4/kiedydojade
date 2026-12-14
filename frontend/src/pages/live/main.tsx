import { Header, mount, StatusStrip } from '../../shared/components';
import { t } from '../../shared/i18n';
import { LinePicker, MapView, SidePanel, Status } from './components';
import './live.css';

/** header with the lines, a status strip, then the map beside a panel of tables (stacked on narrow screens) */
function App() {
  return (
    <div class="live-page">
      <Header page="live" title={t.live.title}>
        <LinePicker />
      </Header>
      <StatusStrip><Status /></StatusStrip>
      <div class="live-body">
        <MapView />
        <SidePanel />
      </div>
    </div>
  );
}

mount(<App />);
