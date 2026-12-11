import type { ComponentChildren } from 'preact';
import { render } from 'preact';
import { delayVar } from './delay';
import './theme.css';
import './base.css';

const logo = import.meta.env.BASE_URL + 'logo.png';

export type PageId = 'live' | 'schedule' | 'parking' | 'diagnostics' | 'agreement';

const NAV: { id: PageId; href: string; label: string }[] = [
  { id: 'live', href: '/', label: 'mapa na żywo' },
  { id: 'schedule', href: '/rozklad', label: 'rozkład jazdy' },
  { id: 'parking', href: '/parkingi', label: 'parkingi' },
  { id: 'diagnostics', href: '/diagnostyka', label: 'diagnostyka' },
  { id: 'agreement', href: '/agreement', label: 'zgodność z GTFS-RT' },
];

/** Mounts a page's root component into <div id="app">. */
export function mount(page: ComponentChildren) {
  render(page, document.getElementById('app')!);
}

/** The bar on top of every page: logo, title, the page's own controls, and links to the other pages. */
export function Header({ page, title, children }: { page: PageId; title: string; children?: ComponentChildren }) {
  return (
    <header class="page-header">
      <a href="/" class="logo-link"><img class="logo" src={logo} alt="Kiedy dojadę?" width={62} height={64} /></a>
      <h1>{title}</h1>
      {children}
      <nav class="page-nav">
        {NAV.filter(n => n.id !== page).map(n => <a key={n.id} href={n.href}>{n.label}</a>)}
      </nav>
    </header>
  );
}

/** "Na żywo": on = live data; the dot pulses red while real data is shown, grey and still otherwise. */
export function LiveToggle({ on, dotOn = on, onToggle, dotTitle }:
  { on: boolean; dotOn?: boolean; onToggle: () => void; dotTitle: string }) {
  return (
    <span class="livebox">
      <button class={'livebtn' + (on ? ' on' : '')} aria-pressed={on} title="wyłącz, aby wybrać datę i godzinę" onClick={onToggle}>
        Na żywo
      </button>
      <span class={'livedot' + (dotOn ? '' : ' off')} title={dotTitle} />
    </span>
  );
}

export const Dot = ({ color }: { color: string }) => <span class="dot" style={{ background: color }} />;

/** The delay colour scale, with the page's own notes after it. */
export function DelayLegend({ children }: { children?: ComponentChildren }) {
  const items: [number | null, string][] = [
    [-1, 'przed czasem (≥1 min)'], [0, 'na czas (<1 min)'], [1, '1–3 min'], [3, '3–6 min'], [6, '>6 min'],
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
