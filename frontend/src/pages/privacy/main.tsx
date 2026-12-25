import { Header, mount } from '../../shared/components';
import { lang, t } from '../../shared/i18n';
import { en, pl } from './text';
import '../about/about.css';

// The privacy policy; the text itself is in text.tsx.

function App() {
  return (
    <>
      <Header page="privacy" title={t.privacy.title} />
      <main class="page-main about">{lang === 'en' ? en : pl}</main>
    </>
  );
}

mount(<App />);
