import { LangSwitch, Logo, mount, PublicLinks, StatusStrip } from '../../shared/components';
import { t } from '../../shared/i18n';
import { LinePicker, MapView, SidePanel, Status } from '../live/components';
import '../live/live.css';

// The public page: the live map with its time selector and side panel. It shares them and their behaviour with the developer's view
// (/dev). What it asks the server for, and links to, must be public in deploy/Caddyfile.

const NAME = 'Kiedy dojedzie';

function App() {
  document.title = t.seo.map.title;
  return (
    <div class="live-page public-page">
      <header class="page-header">
        <Logo href="/" />
        <h1>{NAME}</h1>
        <LinePicker />
        <nav class="page-nav"><PublicLinks page="map" /></nav>
        <LangSwitch />
      </header>
      <StatusStrip><Status /></StatusStrip>
      <div class="live-body">
        <MapView tripUrl="/api/trip" />
        <SidePanel dev={false} />
      </div>
    </div>
  );
}

mount(<App />);
