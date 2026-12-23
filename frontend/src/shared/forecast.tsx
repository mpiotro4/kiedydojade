import { delayVar, textOnDelay } from './delay';
import { t } from './i18n';

// How a forecast is shown, the same in the trip panel and on the timetable.

export interface ForecastRange { at: string; p10: string | null; p90: string | null }

/** HH:MM (or HH:MM:SS) as minutes since midnight */
export const minutes = (hm: string) => Number(hm.slice(0, 2)) * 60 + Number(hm.slice(3, 5));
export const range = (f: ForecastRange) => (f.p10 && f.p90 ? `${f.p10}–${f.p90}` : f.at);

/** whether the bus came within the forecast's range; null without a range */
export const forecastHit = (f: ForecastRange, actual: string): boolean | null =>
  f.p10 && f.p90 ? minutes(actual) >= minutes(f.p10) && minutes(actual) <= minutes(f.p90) + 0.99 : null;

/** ✓ when the bus came within the forecast range, ✗ when it did not; nothing when that cannot be said */
export const HitMark = ({ hit }: { hit: boolean | null }) => hit === null ? null
  : <span class={hit ? 'muted' : ''} title={hit ? t.common.forecastHitYes : t.common.forecastHitNo}>{hit ? '✓' : '✗'}</span>;

/** minutes after the scheduled time, across midnight too */
export const minutesLate = (time: string, scheduled: string) => {
  let d = minutes(time) - minutes(scheduled);
  if (d < -720) d += 1440;
  if (d > 720) d -= 1440;
  return d;
};
/** 5, 2.5, −1 (a real minus sign) */
const num = (n: number) => (n < 0 ? '−' : '') + (Number.isInteger(n) ? Math.abs(n) : Math.abs(n).toFixed(1));

/**
 * The forecast as a delay against the timetable: a pill in the delay's colour (of the forecast time itself) that says
 * the middle of the range and half its width against the timetable, e.g. 5 ± 2 min.
 */
export function ForecastPill({ f, scheduled }: { f: ForecastRange; scheduled: string }) {
  const mid = minutesLate(f.at, scheduled);
  // the range's middle and half its width: 5 ± 2 min is the same range as 3 to 7 min late
  const text = f.p10 && f.p90
    ? `${num((minutesLate(f.p10, scheduled) + minutesLate(f.p90, scheduled)) / 2)} ± ${num((minutesLate(f.p90, scheduled) - minutesLate(f.p10, scheduled)) / 2)} min`
    : `${num(mid)} min`;
  return <span class="pill" style={{ background: delayVar(mid), color: textOnDelay(mid) }}>{text}</span>;
}
