// Formatting shared by the pages. Times are shown in Warsaw time whatever the browser's zone.

/** For HTML built as text (Leaflet tooltips); JSX escapes by itself. */
export const esc = (s: unknown) =>
  String(s ?? '').replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]!);

/** +2.5 min; `empty` where nothing was measured */
export const fmtDelay = (d: number | null | undefined, empty = '–') =>
  d == null ? empty : (d > 0 ? '+' : '') + d.toFixed(1) + ' min';

/** the trip id without the feed's date and route prefix */
export const shortTrip = (id: string | null | undefined) => (id ? id.split(':').slice(3).join(':') : '–');

export const pad = (n: number) => String(n).padStart(2, '0');

const warsawFmt = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Europe/Warsaw', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
});
/** 'YYYY-MM-DDTHH:MM' in Warsaw: the format of <input type="datetime-local"> */
export const warsaw = (d: Date) => warsawFmt.format(d).replace(' ', 'T');

/** a Date's own wall-clock fields as 'YYYY-MM-DDTHH:MM' (for arithmetic on a Warsaw string parsed as local) */
export const localInput = (d: Date) =>
  `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;

const hmsFmt = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Warsaw', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23' });
const dayFmt = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Warsaw', year: 'numeric', month: '2-digit', day: '2-digit' });
/** an ISO instant as HH:MM:SS in Warsaw */
export const hms = (iso: string | null | undefined) => (iso ? hmsFmt.format(new Date(iso)) : '–');
/** an ISO instant as YYYY-MM-DD HH:MM:SS in Warsaw */
export const dhms = (iso: string | null | undefined) => (iso ? dayFmt.format(new Date(iso)) + ' ' + hms(iso) : '–');
/** an ISO instant in the Polish locale */
export const plDateTime = (iso: string | null | undefined) =>
  iso ? new Date(iso).toLocaleString('pl-PL', { timeZone: 'Europe/Warsaw' }) : '–';

/** minutes of the day as HH:MM */
export const hm = (m: number) => pad(Math.floor(m / 60)) + ':' + pad(m % 60);

/** a duration in seconds, in the largest sensible unit */
export function ago(s: number | null | undefined) {
  if (s == null) return '–';
  if (s < 90) return s + ' s';
  if (s < 5400) return Math.round(s / 60) + ' min';
  if (s < 172800) return (s / 3600).toFixed(1) + ' h';
  return Math.round(s / 86400) + ' d';
}

export const bytes = (b: number | null | undefined) =>
  b == null ? '–' : b < 1024 ** 2 ? Math.round(b / 1024) + ' KB' : b < 1024 ** 3 ? (b / 1024 ** 2).toFixed(1) + ' MB' : (b / 1024 ** 3).toFixed(2) + ' GB';

export const num = (n: number | null | undefined) => (n == null ? '–' : n.toLocaleString('pl-PL'));

export const pct = (a: number | null | undefined, b: number | null | undefined) =>
  b ? ((100 * (a ?? 0)) / b).toFixed(1) + '%' : '–';

/** Polish plural: 1 pojazd, 2–4 pojazdy, 5 pojazdów (12–14 take the last form) */
export function plural(n: number, one: string, few: string, many: string) {
  if (n === 1) return one;
  const t = n % 10, h = n % 100;
  return t >= 2 && t <= 4 && (h < 12 || h > 14) ? few : many;
}
