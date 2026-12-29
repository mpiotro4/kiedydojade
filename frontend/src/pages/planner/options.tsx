import { t } from '../../shared/i18n';
import type { PlanMode } from '../../shared/types';
import { ModeIcon } from './modes';

// What kind of connections to look for. Only what differs from the default goes to the address and to the server.

const MODES: PlanMode[] = ['metro', 'tram', 'bus'];
const MOST_CHANGES = 3;
const MARGINS = [1, 3, 5, 10];       // minutes in hand at every change
const KEPT = 'plan.options';

export interface PlanOptions { modes: PlanMode[]; changes: number; margin: number }
export const EVERY_WAY: PlanOptions = { modes: MODES, changes: MOST_CHANGES, margin: MARGINS[0] };

export const optionsQuery = (o: PlanOptions) => ({
  modes: o.modes.length < MODES.length ? o.modes.join(',') : null,
  changes: o.changes < MOST_CHANGES ? o.changes : null,
  margin: o.margin > MARGINS[0] ? o.margin : null,
});

/** from the address of a connection someone sent, else the last ones used here */
export function readOptions(hash: URLSearchParams): PlanOptions {
  const q = hash.has('from') ? hash : new URLSearchParams(localStorage.getItem(KEPT) ?? '');
  const modes = MODES.filter(m => q.get('modes')?.split(',').includes(m));
  const changes = Number(q.get('changes') ?? MOST_CHANGES), margin = Number(q.get('margin'));
  return {
    modes: modes.length ? modes : MODES,
    changes: [0, 1, 2].includes(changes) ? changes : MOST_CHANGES,
    margin: MARGINS.includes(margin) ? margin : MARGINS[0],
  };
}

export function saveOptions(o: PlanOptions) {
  const q = new URLSearchParams();
  for (const [k, v] of Object.entries(optionsQuery(o))) if (v != null) q.set(k, String(v));
  localStorage.setItem(KEPT, q.toString());
}

export function OptionsForm({ value, onChange }: { value: PlanOptions; onChange: (o: PlanOptions) => void }) {
  const toggle = (m: PlanMode) => {
    const modes = MODES.filter(x => (x === m) !== value.modes.includes(x));
    if (modes.length) onChange({ ...value, modes });        // something has to run
  };
  return (
    <div class="plan-options">
      <div class="mode-toggles" role="group" aria-label={t.planner.byWhat}>
        {MODES.map(m => {
          const on = value.modes.includes(m);
          return <button key={m} type="button" class={on ? 'on' : ''} aria-pressed={on} disabled={on && value.modes.length === 1}
                         onClick={() => toggle(m)}><ModeIcon mode={m} />{t.planner.modes[m]}</button>;
        })}
      </div>
      <label>{t.planner.changesLabel}
        <select value={value.changes} onChange={e => onChange({ ...value, changes: Number(e.currentTarget.value) })}>
          {[MOST_CHANGES, 2, 1, 0].map(n => <option key={n} value={n}>{t.planner.changesAtMost(n)}</option>)}
        </select></label>
      <label title={t.planner.marginTip}>{t.planner.marginLabel}
        <select value={value.margin} onChange={e => onChange({ ...value, margin: Number(e.currentTarget.value) })}>
          {MARGINS.map(n => <option key={n} value={n}>{t.planner.marginAtLeast(n)}</option>)}
        </select></label>
    </div>
  );
}
