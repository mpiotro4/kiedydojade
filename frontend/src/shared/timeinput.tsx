import type { ComponentChildren } from 'preact';
import { useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks';
import { pad } from './format';

// <input type="time"> / "date" / "datetime-local" are drawn by the browser: AM/PM in some locales, a list of options
// as tall as the screen, a calendar that opens downwards even where the control sits at the bottom of the window.
// These are small replacements: 24-hour time, short scrollable lists, and popups that open upwards when there is
// more room above.

const HOURS = Array.from({ length: 24 }, (_, i) => pad(i));
const MINUTES = Array.from({ length: 60 }, (_, i) => pad(i));

/** where a popup would be cut off on the right: at the window's edge or at that of a scrolled panel it is in */
function rightEdge(el: HTMLElement) {
  let edge = window.innerWidth;
  for (let p = el.parentElement; p; p = p.parentElement) {
    const css = getComputedStyle(p);
    if (css.display !== 'contents' && css.overflowX !== 'visible') edge = Math.min(edge, p.getBoundingClientRect().left + p.clientLeft + p.clientWidth);
  }
  return edge;
}

/** a button that opens a small popup next to it; the popup flips above the button when the room below is short */
function Popup({ label, title, disabled, children, className }: {
  label: string; title?: string; disabled?: boolean; className?: string; children: (close: () => void) => ComponentChildren;
}) {
  const [open, setOpen] = useState(false);
  const [up, setUp] = useState(false);
  const [shift, setShift] = useState(0);
  const root = useRef<HTMLSpanElement>(null);
  const pop = useRef<HTMLDivElement>(null);

  useLayoutEffect(() => {
    if (!open || !root.current || !pop.current) return;
    const b = root.current.getBoundingClientRect(), h = pop.current.offsetHeight, w = pop.current.offsetWidth;
    setUp(window.innerHeight - b.bottom < h + 8 && b.top > window.innerHeight - b.bottom);
    setShift(Math.min(0, rightEdge(root.current) - 8 - (b.left + w)));
    // only the lists scroll to the chosen value, not the page
    pop.current.querySelectorAll<HTMLElement>('.pick-col').forEach(col => {
      const on = col.querySelector<HTMLElement>('.on');
      if (on) col.scrollTop += on.getBoundingClientRect().top - col.getBoundingClientRect().top - (col.clientHeight - on.offsetHeight) / 2;
    });
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const away = (e: Event) => { if (!root.current?.contains(e.target as Node)) setOpen(false); };
    const esc = (e: KeyboardEvent) => { if (e.key === 'Escape') setOpen(false); };
    document.addEventListener('pointerdown', away);
    document.addEventListener('keydown', esc);
    return () => { document.removeEventListener('pointerdown', away); document.removeEventListener('keydown', esc); };
  }, [open]);

  return (
    <span class={'pick ' + (className ?? '')} ref={root}>
      <button type="button" class="pick-btn" title={title} disabled={disabled} aria-haspopup="dialog" aria-expanded={open}
              onClick={() => setOpen(o => !o)}>{label}</button>
      {open && <div class={'pick-pop' + (up ? ' up' : '')} ref={pop} style={{ marginLeft: shift }} role="dialog" onClick={e => e.preventDefault()}>{children(() => setOpen(false))}</div>}
    </span>
  );
}

interface TimeProps { value: string; onChange: (hhmm: string) => void; disabled?: boolean; label?: string }

/** value and result are 'HH:MM' */
export function TimeInput24({ value, onChange, disabled, label }: TimeProps) {
  const [h = '00', m = '00'] = (value || '00:00').split(':');
  return (
    <Popup label={`${h}:${m}`} title={label} disabled={disabled} className="pick-time">
      {close => (
        <div class="pick-cols">
          <div class="pick-col" role="listbox" aria-label="HH">
            {HOURS.map(x => <button type="button" key={x} role="option" aria-selected={x === h} class={x === h ? 'on' : ''}
                                    onClick={() => onChange(`${x}:${m}`)}>{x}</button>)}
          </div>
          <div class="pick-col" role="listbox" aria-label="MM">
            {MINUTES.map(x => <button type="button" key={x} role="option" aria-selected={x === m} class={x === m ? 'on' : ''}
                                      onClick={() => { onChange(`${h}:${x}`); close(); }}>{x}</button>)}
          </div>
        </div>
      )}
    </Popup>
  );
}

const WEEKDAYS = Array.from({ length: 7 }, (_, i) => new Date(Date.UTC(2024, 0, 1 + i)).toLocaleDateString(document.documentElement.lang || 'pl', { weekday: 'narrow', timeZone: 'UTC' }));
const MONTHS = (y: number, m: number) => new Date(Date.UTC(y, m, 1)).toLocaleDateString(document.documentElement.lang || 'pl', { month: 'long', year: 'numeric', timeZone: 'UTC' });
const iso = (y: number, m: number, d: number) => new Date(Date.UTC(y, m, d)).toISOString().slice(0, 10);

/** min, max: the first and the last 'YYYY-MM-DD' that can be chosen */
interface DateProps { value: string; onChange: (yyyymmdd: string) => void; title?: string; disabled?: boolean; min?: string; max?: string }

/** value and result are 'YYYY-MM-DD'; shown as DD.MM.YYYY */
export function DateInput24({ value, onChange, title, disabled, min, max }: DateProps) {
  const [y0, m0] = (value || iso(new Date().getFullYear(), new Date().getMonth(), 1)).split('-').map(Number);
  const [view, setView] = useState<[number, number]>([y0, m0 - 1]);
  const [vy, vm] = view;
  const lead = (new Date(Date.UTC(vy, vm, 1)).getUTCDay() + 6) % 7;      // Monday first
  const days = new Date(Date.UTC(vy, vm + 1, 0)).getUTCDate();
  const today = new Date().toLocaleDateString('sv-SE');
  const go = (delta: number) => setView(([y, m]) => { const d = new Date(Date.UTC(y, m + delta, 1)); return [d.getUTCFullYear(), d.getUTCMonth()]; });
  const label = value ? value.split('-').reverse().join('.') : '––.––.––––';
  return (
    <Popup label={label} title={title} disabled={disabled} className="pick-date">
      {close => (
        <div class="pick-cal">
          <div class="pick-cal-head">
            <button type="button" aria-label="‹" disabled={!!min && iso(vy, vm, 1) <= min} onClick={() => go(-1)}>‹</button>
            <b>{MONTHS(vy, vm)}</b>
            <button type="button" aria-label="›" disabled={!!max && iso(vy, vm, days) >= max} onClick={() => go(1)}>›</button>
          </div>
          <div class="pick-grid">
            {WEEKDAYS.map((d, i) => <i key={i}>{d}</i>)}
            {Array.from({ length: lead }, (_, i) => <span key={'b' + i} />)}
            {Array.from({ length: days }, (_, i) => {
              const day = iso(vy, vm, i + 1);
              return <button type="button" key={day} class={(day === value ? 'on ' : '') + (day === today ? 'today' : '')}
                             disabled={(!!min && day < min) || (!!max && day > max)}
                             onClick={() => { onChange(day); close(); }}>{i + 1}</button>;
            })}
          </div>
        </div>
      )}
    </Popup>
  );
}

interface DateTimeProps { value: string; onChange: (local: string) => void; title?: string; min?: string; max?: string }

/** value and result are 'YYYY-MM-DDTHH:MM' (what datetime-local used); empty value shows a blank date and 12:00 */
export function DateTimeInput24({ value, onChange, title, min, max }: DateTimeProps) {
  const date = value.slice(0, 10), time = value.slice(11, 16) || '12:00';
  return (
    <span class="datetime24" title={title}>
      <DateInput24 value={date} min={min} max={max} onChange={d => onChange(`${d}T${time}`)} />
      <TimeInput24 value={time} onChange={tm => date && onChange(`${date}T${tm}`)} />
    </span>
  );
}
