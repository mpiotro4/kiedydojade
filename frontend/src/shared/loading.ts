// The "loading" pill over the page. The build puts it into every page's HTML (vite.config.ts), so it is there from
// the first paint; after that it follows the requests. A repeated request for the same URL (the pages' periodic
// refreshes) is silent: the data is already on screen.

const SHOW_AFTER_MS = 300;    // a quick answer needs no indicator
const HIDE_AFTER_MS = 100;    // one request often starts the next (the stops, then the buses): no blink between them

const el = document.getElementById('loading');
const loaded = new Set<string>();
let pending = 0;
let timer = 0;

function later(hidden: boolean, ms: number) {
  clearTimeout(timer);
  timer = window.setTimeout(() => { if (el) el.hidden = hidden; }, ms);
}

/** Once the page is mounted: takes the indicator away if the page asked for nothing. */
export function pageMounted() {
  // the requests of the first load start in effects, right after the first render: give them a moment
  if (!pending) later(true, HIDE_AFTER_MS);
}

/**
 * Shows the indicator while `request` for `url` runs, unless that URL was already loaded once.
 * `always`: the user asked for it just now (a click), so it shows for a loaded URL too.
 */
export async function withLoading<T>(url: string, request: () => Promise<T>, always = false): Promise<T> {
  if (!always && loaded.has(url)) return request();
  if (++pending === 1) {
    if (el && !el.hidden) clearTimeout(timer);       // still on screen: keep it there
    else later(false, SHOW_AFTER_MS);
  }
  try {
    const result = await request();
    loaded.add(url);
    return result;
  } finally {
    if (--pending === 0) later(true, HIDE_AFTER_MS);
  }
}
