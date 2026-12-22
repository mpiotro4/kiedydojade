import { lang } from './i18n';
import { withLoading } from './loading';

/** fetch from the backend, asking for its texts (notes, reasons, weekday names) in the page's language */
export const apiFetch = (url: string) => fetch(url, { headers: { 'Accept-Language': lang } });

/** GET a JSON endpoint; a non-2xx answer throws "HTTP <status>" (the pages show it as the error text). */
export function getJson<T>(url: string): Promise<T> {
  return withLoading(url, async () => {
    const r = await apiFetch(url);
    if (!r.ok) throw new Error('HTTP ' + r.status);
    return r.json() as Promise<T>;
  });
}

/** a query string from the parameters that have a value */
export function query(params: Record<string, string | number | null | undefined>): string {
  const q = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) if (v != null && v !== '') q.set(k, String(v));
  return q.toString();
}
