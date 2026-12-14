import { en } from '../i18n/en';
import { pl } from '../i18n/pl';

// The page's language: Polish or English. The choice is kept in this browser; with nothing chosen, the browser's
// preferred languages decide (Polish unless English comes first). Switching reloads the page, so every text,
// including those built outside Preact (map tooltips, column definitions), is in one language.

export type Lang = 'pl' | 'en';
export const LANGS: Lang[] = ['pl', 'en'];

const KEY = 'kiedy.lang';

function initial(): Lang {
  const saved = localStorage.getItem(KEY);
  if (saved === 'pl' || saved === 'en') return saved;
  for (const l of navigator.languages ?? [navigator.language]) {
    const code = l.slice(0, 2).toLowerCase();
    if (code === 'pl' || code === 'en') return code;
  }
  return 'pl';
}

export const lang: Lang = initial();
document.documentElement.lang = lang;

/** the texts in the page's language */
export const t = lang === 'en' ? en : pl;

export function setLang(l: Lang) {
  if (l === lang) return;
  localStorage.setItem(KEY, l);
  location.reload();
}
