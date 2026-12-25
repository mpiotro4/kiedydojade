import { Header, mount, viewPath } from '../../shared/components';
import { lang, t } from '../../shared/i18n';
import { useRetention } from '../../shared/retention';
import { en, pl } from './text';
import './about.css';

// A page of text about the project; the text itself is in text.tsx.

function App() {
  const kept = useRetention();
  return (
    <>
      <Header page="about" title={t.about.title} />
      <main class="page-main about">
        {lang === 'en' ? en : pl}
        {kept && <>
          <h2>{t.retention.title}</h2>
          <p>{t.retention.text(kept.days, kept.positions_days, kept.forecasts_days)}</p>
        </>}
        <p><a href={viewPath('/polityka-prywatnosci')}>{t.header.titles.privacy}</a></p>
      </main>
    </>
  );
}

mount(<App />);
