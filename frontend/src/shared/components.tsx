import type { ComponentChildren } from 'preact';
import { render } from 'preact';
import { useEffect, useRef } from 'preact/hooks';
import { delayVar, textOnDelay } from './delay';
import { fmtDelay } from './format';
import { lang, LANGS, setLang, t } from './i18n';
import { pageMounted } from './loading';
import './theme.css';
import './base.css';
import { SourcesButton } from './sources';

const logo = import.meta.env.BASE_URL + 'logo.png';

export type PageId = 'map' | 'planner' | 'live' | 'schedule' | 'parking' | 'heatmap' | 'diagnostics' | 'agreement' | 'bus' | 'about';

/**
 * The pages anyone may open. A browser that has opened a private page (only possible with the password) is the
 * author's and keeps the full menu on the public pages too; this only picks links, the server guards the data.
 */
const PUBLIC: PageId[] = ['map', 'schedule', 'heatmap', 'bus', 'about'];
const PUBLIC_HREF: Partial<Record<PageId, string>> = { map: '/', schedule: '/rozklad', heatmap: '/heatmapa', bus: '/autobus', about: '/o-projekcie' };
const DEV_KEY = 'kd-dev';
const readDev = () => { try { return localStorage.getItem(DEV_KEY) === '1'; } catch { return false; } };
export const isDev = readDev();

/** dev: pages about the collector itself rather than for passengers */
const NAV: { id: PageId; href: string; dev?: boolean }[] = [
  { id: 'planner', href: '/app' },
  { id: 'schedule', href: '/rozklad' },
  { id: 'parking', href: '/parkingi' },
  { id: 'about', href: '/o-projekcie' },
  { id: 'live', href: '/dev', dev: true },
  { id: 'bus', href: '/autobus', dev: true },
  { id: 'heatmap', href: '/heatmapa', dev: true },
  { id: 'diagnostics', href: '/diagnostyka', dev: true },
  { id: 'agreement', href: '/agreement', dev: true },
];

/** Mounts a page's root component into <div id="app">. */
export function mount(page: ComponentChildren) {
  render(page, document.getElementById('app')!);
  pageMounted();
}

/**
 * The bar on top of every page: logo, title, the page's own controls, links to the other pages and the language.
 * It also sets the document's title (the HTML files carry the Polish one).
 */
export function Header({ page, title, children }: { page: PageId; title: string; children?: ComponentChildren }) {
  document.title = 'Kiedy dojadę – ' + t.header.titles[page];
  const dev = isDev || !PUBLIC.includes(page);
  const nav = useRef<HTMLElement>(null);
  useEffect(() => {          // on phones the menu scrolls sideways: start with the current page's link in view
    if (!PUBLIC.includes(page)) try { localStorage.setItem(DEV_KEY, '1'); } catch { /* no storage: public menu */ }
    const el = nav.current!, on = el.querySelector<HTMLElement>('a.on');
    if (on) el.scrollLeft = on.getBoundingClientRect().right - el.getBoundingClientRect().right + 24;
  }, []);
  return (
    <header class="page-header">
      <Logo href={dev ? '/app' : '/'} />
      <h1>{title}</h1>
      {children}
      {!dev ? <nav class="page-nav" ref={nav}><PublicLinks page={page} /><SourcesButton /><LangSwitch /></nav> : (
      <nav class="page-nav" ref={nav}>
        {NAV.filter(n => !n.dev).map(n => <NavLink key={n.id} n={n} page={page} />)}
        <span class="nav-dev" title={t.header.devTitle}>
          <span class="nav-group">dev</span>
          {NAV.filter(n => n.dev).map(n => <NavLink key={n.id} n={n} page={page} />)}
          <a href="https://mpiotro4.goatcounter.com" target="_blank" rel="noopener">GoatCounter</a>
        </span>
        <SourcesButton />
        <LangSwitch />
      </nav>)}
    </header>
  );
}

/** The public pages' links to each other. */
export const PublicLinks = ({ page }: { page: PageId }) => <>
  {PUBLIC.map(id => <NavLink key={id} n={{ id, href: PUBLIC_HREF[id]! }} page={page} />)}
</>;

export const Logo = ({ href }: { href: string }) =>
  <a href={href} class="logo-link"><img class="logo" src={logo} alt="Kiedy dojadę?" width={35} height={36} /></a>;

const NavLink = ({ n, page }: { n: (typeof NAV)[number]; page: PageId }) =>
  <a href={n.href} class={n.id === page ? 'on' : undefined} aria-current={n.id === page ? 'page' : undefined}>{t.header.nav[n.id]}</a>;

/** PL | EN; a switch reloads the page in the other language */
export const LangSwitch = () => (
  <span class="lang-switch" role="group" aria-label={t.header.language}>
    {LANGS.map(l => (
      <button key={l} class={l === lang ? 'on' : ''} aria-pressed={l === lang} lang={l} onClick={() => setLang(l)}>{l.toUpperCase()}</button>
    ))}
  </span>
);

/** "Na żywo": on = live data; the dot pulses red while real data is shown, grey and still otherwise. */
export function LiveToggle({ on, dotOn = on, onToggle, dotTitle }:
  { on: boolean; dotOn?: boolean; onToggle: () => void; dotTitle: string }) {
  return (
    <span class="livebox">
      <button class={'livebtn' + (on ? ' on' : '')} aria-pressed={on} title={t.liveToggle.title} onClick={onToggle}>
        {t.liveToggle.label}
      </button>
      <span class={'livedot' + (dotOn ? '' : ' off')} title={dotTitle} />
    </span>
  );
}

export const Dot = ({ color }: { color: string }) => <span class="dot" style={{ background: color }} />;

/** The delay colour scale, with the page's own notes after it. */
export function DelayLegend({ children }: { children?: ComponentChildren }) {
  const items: [number | null, string][] = [
    [-1, t.legend.early], [0, t.legend.onTime], [1, '1–3 min'], [3, '3–6 min'], [6, '>6 min'],
  ];
  return (
    <div class="legend">
      {items.map(([d, label]) => <span key={label}><Dot color={delayVar(d)} />{label}</span>)}
      {children}
    </div>
  );
}

/** A table body's single row for "nothing here". */
export const EmptyRow = ({ cols, children, cls = 'muted' }: { cols: number; children: ComponentChildren; cls?: string }) => (
  <tr><td colSpan={cols} class={cls}>{children}</td></tr>
);

/** A delay as a pill in its colour (the same scale as the map); `empty` where nothing was measured. */
export const DelayPill = ({ d, empty = '–' }: { d: number | null | undefined; empty?: string }) =>
  d == null ? <span class="muted">{empty}</span>
    : <span class="pill" style={{ background: delayVar(d), color: textOnDelay(d) }}>{fmtDelay(d)}</span>;

/**
 * The thin line under the header saying how fresh the data is. Items are separated by dots; an item may be marked
 * ok / warn / bad, which colours its dot.
 */
export function StatusStrip({ children }: { children: ComponentChildren }) {
  return <div class="status-strip" role="status">{children}</div>;
}

export const StatusItem = ({ level, title, children }: { level?: 'ok' | 'warn' | 'bad'; title?: string; children: ComponentChildren }) =>
  <span class={'status-item' + (level ? ' ' + level : '')} title={title}>{children}</span>;

/** A headline number with its label; level colours the number. */
export const Stat = ({ label, value, level, title }:
  { label: ComponentChildren; value: ComponentChildren; level?: 'ok' | 'warn' | 'bad'; title?: string }) => (
  <div class={'stat' + (level ? ' ' + level : '')} title={title}><div class="stat-value">{value}</div><div class="stat-label">{label}</div></div>
);

export const Stats = ({ children }: { children: ComponentChildren }) => <div class="stats">{children}</div>;

/** A titled part of a page; `sub` is a muted note after the title, `tools` sits on the right of the title row. */
export function Section({ id, title, sub, tools, children }:
  { id?: string; title: ComponentChildren; sub?: ComponentChildren; tools?: ComponentChildren; children: ComponentChildren }) {
  return (
    <section class="section" id={id}>
      <div class="section-head"><h2>{title}</h2>{sub && <span class="section-sub">{sub}</span>}{tools && <div class="section-tools">{tools}</div>}</div>
      {children}
    </section>
  );
}

/** A framed box that scrolls its table both ways, so a DataTable's header stays in view. */
export const TableBox = ({ children, tall }: { children: ComponentChildren; tall?: boolean }) =>
  <div class={'table-box' + (tall ? ' tall' : '')}>{children}</div>;

/** share: 0–1 of a whole, as a bar */
export const Share = ({ share, color }: { share: number; color?: string }) =>
  <span class="share"><i style={{ width: Math.max(1, Math.round(100 * Math.min(1, share))) + '%', background: color }} /></span>;

/** a status-strip item with a coloured lamp in front */
export const Lamp = ({ level, children, title }: { level: 'ok' | 'warn' | 'bad'; children: ComponentChildren; title?: string }) =>
  <StatusItem title={title}><span class={'lamp-dot ' + level} />{children}</StatusItem>;
