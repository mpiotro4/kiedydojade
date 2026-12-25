import { useEffect, useState } from 'preact/hooks';
import { getJson } from './api';

/** How many days of history the server keeps (/api/retention); all null where nothing is deleted. */
export interface Retention { days: number | null; positions_days: number | null; forecasts_days: number | null }

let loaded: Promise<Retention> | null = null;   // asked once per page

/** null until it is known, and where nothing is deleted, so there is nothing to say */
export function useRetention() {
  const [r, setR] = useState<{ days: number; positions_days: number; forecasts_days: number } | null>(null);
  useEffect(() => {
    loaded ??= getJson<Retention>('/api/retention');
    loaded.then(x => { if (x.days != null) setR(x as typeof r); }).catch(() => { /* only a note is missing */ });
  }, []);
  return r;
}
