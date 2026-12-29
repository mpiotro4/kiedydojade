import type { PlanPlace } from '../../shared/types';

// Finding a stop by what someone types: without Polish letters, with the words in any order, by a part of each word,
// by the usual abbreviations, by a line's number and with one typing mistake.

const SHORT: Record<string, string> = {
  dw: 'dworzec', pl: 'plac', os: 'osiedle', al: 'aleja', aleje: 'aleja', alei: 'aleja', st: 'stacja', gen: 'generala',
  ks: 'ksiedza', szp: 'szpital', cm: 'cmentarz', cmentarz: 'cmentarz', r: 'rondo', ul: '',
};

const words = (s: string) => s.toLowerCase().replace(/ł/g, 'l').normalize('NFD').replace(/[\u0300-\u036f]/g, '')
  .split(/[^a-z0-9]+/).filter(Boolean);
const full = (w: string) => SHORT[w] ?? w;

interface Entry { place: PlanPlace; names: string[][]; town: string[] }
export type PlaceIndex = Entry[];

export const indexPlaces = (places: PlanPlace[]): PlaceIndex => places.map(place => ({
  place, names: [place.name, ...place.aka].map(n => words(n).map(full).filter(Boolean)), town: words(place.town ?? 'Warszawa'),
}));

/** whether `typed` is the beginning of `word`, give or take one letter */
function nearly(typed: string, word: string): boolean {
  if (typed.length < 4) return word.startsWith(typed);
  // the edit distance of `typed` to the closest beginning of `word`
  let before: number[] = [], row = Array.from({ length: word.length + 1 }, (_, j) => j);
  for (let i = 1; i <= typed.length; i++) {
    const next = [i];
    for (let j = 1; j <= word.length; j++) {
      next[j] = Math.min(row[j] + 1, next[j - 1] + 1, row[j - 1] + (typed[i - 1] === word[j - 1] ? 0 : 1));
      // two letters the other way round are one mistake
      if (i > 1 && j > 1 && typed[i - 1] === word[j - 2] && typed[i - 2] === word[j - 1]) next[j] = Math.min(next[j], before[j - 2] + 1);
    }
    before = row;
    row = next;
  }
  return Math.min(...row) <= 1;
}

/** how well the name fits, 0 the best; null: not at all */
function fit(typed: string[], name: string[], town: string[], same: (typed: string, word: string) => boolean): number | null {
  let score = 0;
  for (let i = 0; i < typed.length; i++) {
    const at = name.findIndex(w => same(typed[i], w));
    if (at < 0) {
      if (!town.some(w => same(typed[i], w))) return null;
      score += 3;
    } else {
      score += (at === i ? 0 : 1) + (name[at] === typed[i] ? 0 : 0.5);
    }
  }
  return score;
}

/** the places that fit the text, the best and the busiest first */
export function findPlaces(index: PlaceIndex, text: string, limit: number): PlanPlace[] {
  const raw = words(text);
  if (!raw.length) return [];
  // the word being typed may be the start of a longer one: "al" is also "Alternatywy"
  const queries = [raw.map(full).filter(Boolean), raw].filter(q => q.length);
  const line = text.trim().toUpperCase();
  const search = (same: (typed: string, word: string) => boolean) => index.flatMap(e => {
    let best: number | null = null;
    for (const q of queries) for (const name of e.names) {
      const s = fit(q, name, e.town, same);
      if (s != null && (best == null || s < best)) best = s;
    }
    if (best == null && e.place.lines.includes(line)) best = 20;
    // a junction with a metro or many lines before a stop of the same name with one bus
    return best == null ? [] : [{ place: e.place, score: best - Math.min(e.place.lines.length, 20) / 25 - (e.place.modes.includes('metro') ? 0.4 : 0) }];
  });
  let found = search((typed, word) => word.startsWith(typed));
  if (!found.length) found = search(nearly);
  return found.sort((a, b) => a.score - b.score).slice(0, limit).map(f => f.place);
}

/** metres, on a flat map around Warsaw */
export const distance = (aLat: number, aLon: number, bLat: number, bLon: number) =>
  Math.hypot((aLat - bLat) * 111_195, (aLon - bLon) * 111_195 * Math.cos((52.23 * Math.PI) / 180));

export const nearestPlaces = (places: PlanPlace[], lat: number, lon: number, limit: number, within = 3000) => places
  .map(place => ({ place, m: distance(lat, lon, place.lat, place.lon) })).filter(x => x.m <= within)
  .sort((a, b) => a.m - b.m).slice(0, limit);

// ---- the last chosen places, kept in this browser

const RECENT = 'plan.recent';
const KEPT = 5;

export const recentIds = (): string[] => {
  try {
    const v: unknown = JSON.parse(localStorage.getItem(RECENT) ?? '[]');
    return Array.isArray(v) ? v.filter(x => typeof x === 'string') : [];
  } catch { return []; }
};
export const remember = (id: string) =>
  localStorage.setItem(RECENT, JSON.stringify([id, ...recentIds().filter(x => x !== id)].slice(0, KEPT)));
