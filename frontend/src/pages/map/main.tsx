import { LangSwitch, Logo, mount } from '../../shared/components';
import { LinePicker, MapView, SidePanel } from '../live/components';
import { error, meta } from '../live/state';
import '../live/live.css';
import './map.css';

// The public page: the live map with its side panel. It shares them and their behaviour with the developer's view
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
        <span class="public-status muted" role="status">{error.value || meta.value}</span>
        <LangSwitch />
      </header>
      <div class="live-body">
        <MapView timeBar={false} />
        <SidePanel dayLinks={false} />   {/* the day chart (/autobus) asks for the password */}
      </div>
    </div>
  );
}

mount(<App />);
