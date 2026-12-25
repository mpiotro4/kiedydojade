import { en } from '../i18n/en';
import { pl } from '../i18n/pl';

// The page's language: Polish or English. Polish unless English was chosen with the switch (the choice is kept in
// this browser). The browser's languages do not decide: search engines' browsers report English and would index the
// English texts of a site about Warsaw's buses. Switching reloads the page, so every text,
// including those built outside Preact (map tooltips, column definitions), is in one language.

export type Lang = 'pl' | 'en';
export const LANGS: Lang[] = ['pl', 'en'];

const KEY = 'kiedy.lang';

export const lang: Lang = localStorage.getItem(KEY) === 'en' ? 'en' : 'pl';
document.documentElement.lang = lang;

/** the texts in the page's language */
export const t = lang === 'en' ? en : pl;

export function setLang(l: Lang) {
  if (l === lang) return;
  localStorage.setItem(KEY, l);
  location.reload();
}
