import { useEffect, useId, useMemo, useRef, useState } from 'preact/hooks';
import { t } from '../../shared/i18n';
import type { PlanPlace } from '../../shared/types';
import { findPlaces, nearestPlaces, recentIds, type PlaceIndex } from './places';
import { ModeIcon } from './modes';

const SHOWN = 8;

interface Option { place: PlanPlace; m?: number }

/**
 * A field to type a stop into, with suggestions under it (a combobox: arrows, Enter and Escape work). Empty, it offers the
 * last choices and the stops nearby; the position is asked for only on that click and does not leave the browser.
 */
export function StopPicker({ label, value, index, onPick, autoFocus }: {
  label: string; value: PlanPlace | null; index: PlaceIndex; onPick: (p: PlanPlace) => void; autoFocus?: boolean;
}) {
  const id = useId();
  const input = useRef<HTMLInputElement>(null);
  const root = useRef<HTMLDivElement>(null);
  const [open, setOpen] = useState(false);
  const [text, setText] = useState<string | null>(null);      // null: not being edited, the chosen stop shows
  const [active, setActive] = useState(0);
  const [near, setNear] = useState<Option[] | null>(null);
  const [locating, setLocating] = useState(false);
  const [problem, setProblem] = useState('');

  const typed = (text ?? '').trim();
  const options = useMemo<Option[]>(() => {
    if (typed) return findPlaces(index, typed, SHOWN).map(place => ({ place }));
    if (near) return near;
    return recentIds().flatMap(r => index.find(e => e.place.id === r)?.place ?? []).map(place => ({ place }));
  }, [typed, near, index, open]);
  useEffect(() => setActive(0), [typed, near]);

  useEffect(() => {
    if (!open) return;
    const away = (e: Event) => { if (!root.current?.contains(e.target as Node)) close(); };
    document.addEventListener('pointerdown', away);
    return () => document.removeEventListener('pointerdown', away);
  }, [open]);
  useEffect(() => { if (open) document.getElementById(`${id}-${active}`)?.scrollIntoView({ block: 'nearest' }); }, [active, open]);

  const close = () => { setOpen(false); setText(null); setNear(null); setProblem(''); };
  const choose = (o: Option | undefined) => {
    if (!o) return;
    onPick(o.place);
    close();
    input.current?.blur();
  };
  const locate = () => {
    if (!navigator.geolocation) { setProblem(t.planner.locateFailed); return; }
    setLocating(true);
    setProblem('');
    setText('');
    navigator.geolocation.getCurrentPosition(pos => {
      setLocating(false);
      const found = nearestPlaces(index.map(e => e.place), pos.coords.latitude, pos.coords.longitude, SHOWN);
      if (found.length) setNear(found); else setProblem(t.planner.noneNear);
      input.current?.focus();
    }, () => { setLocating(false); setProblem(t.planner.locateFailed); }, { enableHighAccuracy: true, timeout: 10000, maximumAge: 60000 });
  };
  const onKey = (e: KeyboardEvent) => {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      setOpen(true);
      if (options.length) setActive(a => (a + (e.key === 'ArrowDown' ? 1 : options.length - 1)) % options.length);
    } else if (e.key === 'Enter' && open) {
      e.preventDefault();
      choose(options[active]);
    } else if (e.key === 'Escape') { close(); input.current?.blur(); } else if (e.key === 'Tab') close();
  };

  return (
    <div class={'stop-pick' + (open ? ' open' : '')} ref={root}>
      <label for={id}>{label}</label>
      <div class="stop-field">
        <input id={id} ref={input} type="text" role="combobox" aria-expanded={open} aria-controls={id + '-list'} aria-autocomplete="list"
               aria-activedescendant={open && options.length ? `${id}-${active}` : undefined} autocomplete="off" spellcheck={false}
               enterkeyhint="search" autofocus={autoFocus} placeholder={value && text != null ? value.name : t.planner.placeholder}
               value={text ?? value?.name ?? ''}
               onFocus={() => { setText(x => x ?? ''); setOpen(true); }}
               onInput={e => { setText(e.currentTarget.value); setNear(null); setOpen(true); }} onKeyDown={onKey} />
        {text == null && value && <span class="stop-modes">{value.modes.map(m => <ModeIcon key={m} mode={m} />)}</span>}
        {typed && <button type="button" class="stop-clear" aria-label={t.planner.clear} onClick={() => { setText(''); input.current?.focus(); }}>×</button>}
      </div>
      {open && (
        <div class="stop-pop">
          {!typed && (
            <button type="button" class="stop-locate" onClick={locate} disabled={locating}>
              <svg viewBox="0 0 16 16" width="16" height="16" aria-hidden="true"><circle cx="8" cy="8" r="4.5" /><circle cx="8" cy="8" r="1.5" class="in" /><path d="M8 0v3.5M8 12.5V16M0 8h3.5M12.5 8H16" /></svg>
              {locating ? t.planner.locating : t.planner.locate}
            </button>
          )}
          {problem && <div class="stop-note" role="alert">{problem}</div>}
          {!typed && options.length > 0 && <div class="stop-head">{near ? t.planner.nearest : t.planner.recent}</div>}
          {typed && !options.length && <div class="stop-note">{t.planner.noMatch(typed)}</div>}
          <div role="listbox" id={id + '-list'} aria-label={label}>
            {options.map((o, i) => (
              <div key={o.place.id} id={`${id}-${i}`} role="option" aria-selected={i === active} class={'stop-opt' + (i === active ? ' on' : '')}
                   onPointerMove={() => setActive(i)} onClick={() => choose(o)}>
                <span class="stop-modes">{o.place.modes.map(m => <ModeIcon key={m} mode={m} />)}</span>
                <span class="stop-name"><b>{o.place.name}</b>{o.place.town && <span class="muted"> {o.place.town}</span>}
                  <small>{o.place.lines.slice(0, 9).join(' · ')}{o.place.lines.length > 9 && ' …'}</small></span>
                {o.m != null && <span class="stop-m">{t.planner.distance(o.m)}</span>}
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
