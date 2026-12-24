import type { ComponentChildren } from 'preact';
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

/** the forecast in words: about 14:32 (14:30–14:33) */
export const arrivalText = (f: ForecastRange) =>
  f.p10 && f.p90 ? `${t.common.about(f.at)} (${f.p10}–${f.p90})` : t.common.about(f.at);

/**
 * The forecast as the time of arrival: a pill in the delay's colour (of that time against the timetable) with the
 * expected time, and the range under it. `children` go beside the pill.
 */
export function ForecastTime({ f, scheduled, children }: { f: ForecastRange; scheduled: string; children?: ComponentChildren }) {
  const late = minutesLate(f.at, scheduled);
  return (
    <>
      <span class="pill" style={{ background: delayVar(late), color: textOnDelay(late) }}>{t.common.about(f.at)}</span>{children}
      {f.p10 && f.p90 && <span class="fc-range">{f.p10}–{f.p90}</span>}
    </>
  );
}
