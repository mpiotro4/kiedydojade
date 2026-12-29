import { useEffect, useRef, useState } from 'preact/hooks';
import { t } from './i18n';
import { isTram } from './lines';

interface Props {
  label: string;
  value: string;                 // '' = all lines, only with allLabel
  lines: string[];
  onPick: (line: string) => void;
  allLabel?: string;             // when given, "all lines" can be chosen
  placeholder?: string;          // shown while nothing is chosen, where there is no "all lines"
}

const byNumber = (a: string, b: string) => a.localeCompare(b, undefined, { numeric: true });

/** One line out of hundreds: a button that opens a search box over a grid of numbers, trams and buses apart. */
export function LineSelect({ label, value, lines, onPick, allLabel, placeholder }: Props) {
  const [open, setOpen] = useState(false);
  const [q, setQ] = useState('');
  const root = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);
  const pop = useRef<HTMLDivElement>(null);
  const search = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (!open) return;
    pop.current?.scrollIntoView({ block: 'nearest' });
    // on a touch screen the keyboard would cover half of the grid: it comes only when the search box is tapped
    if (matchMedia('(pointer: fine)').matches) search.current?.focus({ preventScroll: true });
    const away = (e: Event) => { if (!root.current?.contains(e.target as Node)) setOpen(false); };
    const esc = (e: KeyboardEvent) => { if (e.key === 'Escape') { setOpen(false); button.current?.focus(); } };
    document.addEventListener('pointerdown', away);
    document.addEventListener('focusin', away);
    document.addEventListener('keydown', esc);
    return () => {
      document.removeEventListener('pointerdown', away);
      document.removeEventListener('focusin', away);
      document.removeEventListener('keydown', esc);
    };
  }, [open]);

  const needle = q.trim().toLowerCase();
  const visible = lines.filter(l => l.toLowerCase().startsWith(needle)).sort(byNumber);
  const groups = [
    { name: t.common.trams, tram: true, lines: visible.filter(isTram) },
    { name: t.common.buses, tram: false, lines: visible.filter(l => !isTram(l)) },
  ].filter(g => g.lines.length);

  const pick = (line: string) => {
    setOpen(false);
    button.current?.focus();
    if (line !== value) onPick(line);
  };
  const toggle = () => { setQ(''); setOpen(!open); };

  const shown = value || allLabel || placeholder || '';
  return (
    <div class="linefield" ref={root}>
      <span>{label}</span>
      <button type="button" ref={button} class="linefield-btn" aria-haspopup="dialog" aria-expanded={open}
        aria-label={`${label}: ${shown}`} disabled={!lines.length} onClick={toggle}>
        <b class={value && isTram(value) ? 'tram' : ''}>{shown}</b><i aria-hidden="true">▾</i>
      </button>
      {open && (
        <div class="linefield-pop" role="dialog" aria-label={label} ref={pop}>
          <input type="search" ref={search} value={q} placeholder={t.live.linesSearch} aria-label={t.live.linesSearch}
            onInput={e => setQ(e.currentTarget.value)}
            onKeyDown={e => {
              if (e.key !== 'Enter' || !needle) return;
              e.preventDefault();          // else the same Enter clicks the field's button and opens the grid again
              const hit = visible.find(l => l.toLowerCase() === needle) ?? visible[0];
              if (hit) pick(hit);
            }} />
          <div class="linefield-list">
            {allLabel && !needle && (
              <button type="button" class={'every' + (value ? '' : ' on')} aria-pressed={!value} onClick={() => pick('')}>{allLabel}</button>
            )}
            {groups.map(g => (
              <div key={g.name}>
                <div class="linefield-group">{g.name}</div>
                <div class="linefield-grid">
                  {g.lines.map(l => (
                    <button type="button" key={l} class={[g.tram && 'tram', l === value && 'on'].filter(Boolean).join(' ')}
                      aria-pressed={l === value} onClick={() => pick(l)}>{l}</button>
                  ))}
                </div>
              </div>
            ))}
            {!groups.length && <p class="muted">{t.live.noSuchLine}</p>}
          </div>
        </div>
      )}
    </div>
  );
}
