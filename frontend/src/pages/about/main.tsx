import { Header, mount } from '../../shared/components';
import { lang, t } from '../../shared/i18n';
import { en, pl } from './text';
import './about.css';

// A page of text about the project; the text itself is in text.tsx.

function App() {
  return (
    <>
      <Header page="about" title={t.about.title} />
      <main class="page-main about">{lang === 'en' ? en : pl}</main>
    </>
  );
}

mount(<App />);
