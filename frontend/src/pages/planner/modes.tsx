import { t } from '../../shared/i18n';
import type { PlanMode, PlanRide } from '../../shared/types';

/** a line's own colour: the metro's are on every station, trams and buses as on the live map */
export const lineColor = (r: { mode: PlanMode; line: string }) =>
  r.mode === 'metro' ? (r.line === 'M2' ? '#c4161c' : '#1f4fa3') : r.mode === 'tram' ? '#b60000' : '#6d28d9';

export const ModeIcon = ({ mode }: { mode: PlanMode }) =>
  <i class={'mode mode-' + mode} title={t.planner.modes[mode]} aria-label={t.planner.modes[mode]} role="img">{t.planner.modeLetters[mode]}</i>;

export const LineBadge = ({ r }: { r: PlanRide }) =>
  <span class="line-badge" style={{ background: lineColor(r) }} title={t.planner.modes[r.mode]}>{r.line}</span>;

export const WalkIcon = () => (
  <svg class="walk-icon" viewBox="0 0 16 16" width="15" height="15" aria-hidden="true">
    <circle cx="9" cy="2" r="1.6" class="in" /><path d="M8.6 5 7.4 9.4l2.4 2.2.8 3.4M7.4 9.4 6 12l-2 3M8.6 5 5.6 6.6 5 9M8.6 5l1.8 2.4 2.2.8" />
  </svg>
);
