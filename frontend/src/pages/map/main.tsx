import { LangSwitch, Logo, mount, StatusStrip } from '../../shared/components';
import { LinePicker, MapView, SidePanel, Status } from '../live/components';
import '../live/live.css';
import './map.css';

// The public page: the live map with its time selector and side panel. It shares them and their behaviour with the developer's view
// (/dev). What it asks the server for, and links to, must be public in deploy/Caddyfile.

const NAME = 'Kiedy dojadę';

function App() {
  document.title = NAME;
  return (
    <div class="live-page public-page">
      <header class="page-header">
        <Logo href="/" />
        <h1>{NAME}</h1>
        <LinePicker />
        <span class="public-lang"><LangSwitch /></span>
      </header>
      <StatusStrip><Status /></StatusStrip>
      <div class="live-body">
        <MapView tripUrl="/api/trip" />
        <SidePanel dayLinks={false} />   {/* the day chart (/autobus) asks for the password */}
      </div>
    </div>
  );
}

mount(<App />);
