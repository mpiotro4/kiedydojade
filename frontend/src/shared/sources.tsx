import { useRef, useState } from 'preact/hooks';
import { getJson } from './api';
import { viewPath } from './components';
import { t } from './i18n';
import type { Sources } from './types';

const when = new Intl.DateTimeFormat(t.locale, { dateStyle: 'short', timeStyle: 'short', timeZone: 'Europe/Warsaw' });
const fmt = (iso: string | null | undefined) => iso ? when.format(new Date(iso)) : '–';

const Ext = ({ href, children }: { href: string; children: string }) =>
  <a href={href} target="_blank" rel="noopener">{children}</a>;

/**
 * The header's button with the data's sources, which their terms require to be named: the City of Warsaw (source,
 * when the data was made and fetched, that it has been processed), ZTM and the GTFS feed's authors.
 */
export function SourcesButton() {
  const dialog = useRef<HTMLDialogElement>(null);
  const [data, setData] = useState<Sources | null>(null);
  const s = t.sources;
  const open = () => {
    dialog.current!.showModal();
    getJson<Sources>('/api/sources').then(setData).catch(() => { /* the names stand on their own */ });
  };
  return (
    <>
      <button class="sources-btn" onClick={open}>{s.button}</button>
      <dialog class="sources" ref={dialog} aria-labelledby="sources-title"
        onClick={e => { if (e.target === dialog.current) dialog.current!.close(); }}>
        <div class="sources-body">
          <h2 id="sources-title">{s.title}</h2>
          <h3>{s.positions}</h3>
          <p>
            Miasto Stołeczne Warszawa, <Ext href="http://api.um.warszawa.pl">api.um.warszawa.pl</Ext>. {s.provider}: Zarząd
            Transportu Miejskiego w Warszawie. <Ext href="https://dane.um.warszawa.pl/pl/catalogue/f319f602-7292-4e8c-b3d1-f5898aa9a638">{s.licence}</Ext>.
          </p>
          <p>{s.positionsTimes(fmt(data?.positions_fetched_at))}</p>
          <h3>{s.timetable}</h3>
          <p>
            <Ext href="https://www.ztm.waw.pl/pliki-do-pobrania/dane-rozkladowe/">Zarząd Transportu Miejskiego w Warszawie</Ext>.
            GTFS: <Ext href="https://mkuran.pl/gtfs/">Mikołaj Kuranowski</Ext>. {s.shapes}: ©{' '}
            <Ext href="https://www.openstreetmap.org/copyright">OpenStreetMap contributors</Ext> (ODbL).
          </p>
          <p>{s.timetableTimes(data?.timetable_made_at?.slice(0, 16) ?? '–', fmt(data?.timetable_fetched_at))}</p>
          <h3>{s.processing}</h3>
          <p>{s.processed}</p>
          <p><a href={viewPath('/polityka-prywatnosci')}>{t.header.titles.privacy}</a></p>
          <form method="dialog"><button>{s.close}</button></form>
        </div>
      </dialog>
    </>
  );
}
