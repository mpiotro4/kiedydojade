import { defineConfig } from 'vite';
import preact from '@preact/preset-vite';
import { en } from './src/i18n/en';
import { pl } from './src/i18n/pl';

// Spring serves the build from the jar as /static/** and maps the page URLs to its HTML files
// (WebController, ScheduleController, ...). The dev server does the same, and passes /api to the backend.
const pages: Record<string, string> = {
  '/': 'map.html',
  '/app': 'planner.html',
  '/dev': 'index.html',
  '/rozklad': 'schedule.html',
  '/parkingi': 'parking.html',
  '/heatmapa': 'heatmap.html',
  '/diagnostyka': 'diagnostics.html',
  '/agreement': 'agreement.html',
  '/autobus': 'bus.html',
  '/o-projekcie': 'about.html',
  '/polityka-prywatnosci': 'privacy.html',
  // the same pages in the developer's view
  '/dev/rozklad': 'schedule.html',
  '/dev/heatmapa': 'heatmap.html',
  '/dev/autobus': 'bus.html',
  '/dev/o-projekcie': 'about.html',
  '/dev/polityka-prywatnosci': 'privacy.html',
};

// The "loading" pill, written into every page's HTML with its own styles: it shows while the script and the page's
// stylesheet are still downloading, when nothing else is on screen. src/shared/loading.ts hides and shows it later.
const loadingHtml = `<style>
#loading { position: fixed; top: 50%; left: 50%; transform: translate(-50%, -50%); z-index: 3000; display: flex;
  align-items: center; gap: 10px; padding: 10px 18px; border-radius: 999px; pointer-events: none;
  font: 14px system-ui, sans-serif; color: #222; background: #fff; box-shadow: 0 2px 12px rgba(0, 0, 0, .25); }
#loading[hidden] { display: none; }
#loading span::first-letter { text-transform: uppercase; }
#loading i { width: 20px; height: 20px; border: 3px solid #d0d0d0; border-top-color: #1a6fd4; border-radius: 50%;
  animation: loading-spin .8s linear infinite; }
@keyframes loading-spin { to { transform: rotate(360deg); } }
@media (prefers-color-scheme: dark) { #loading { color: #eee; background: #2a2a2a; } #loading i { border-color: #555; border-top-color: #6ab0ff; } }
</style>
<div id="loading" role="status"><i></i><span></span></div>
<script>
// the same choice of language as src/shared/i18n.ts, which has not been downloaded yet
(() => {
  let lang = localStorage.getItem('kiedy.lang');
  if (lang !== 'pl' && lang !== 'en') lang = (navigator.languages || [navigator.language])
    .map(l => l.slice(0, 2).toLowerCase()).find(l => l === 'pl' || l === 'en') || 'pl';
  document.querySelector('#loading span').textContent = ${JSON.stringify({ pl: pl.common.loading, en: en.common.loading })}[lang];
})();
</script>`;

// Visit counter (GoatCounter), added to every page here. count.js itself skips localhost, so development is not counted.
const counterHtml = `<script data-goatcounter="https://mpiotro4.goatcounter.com/count"
  async src="//gc.zgo.at/count.js"></script>`;

export default defineConfig({
  base: '/static/',
  plugins: [
    preact(),
    {
      name: 'kiedy-loading',
      transformIndexHtml: html => html.replace('<div id="app"></div>', '<div id="app"></div>\n' + loadingHtml)
        .replace('</body>', counterHtml + '\n</body>'),
    },
    {
      name: 'kiedy-page-routes',
      configureServer(server) {
        server.middlewares.use((req, _res, next) => {
          const path = req.url?.split('?')[0] ?? '';
          if (pages[path]) req.url = '/static/' + pages[path];
          next();
        });
      },
    },
  ],
  server: { proxy: { '/api': 'http://localhost:8134' } },
  build: {
    outDir: 'dist',
    emptyOutDir: true,
    rollupOptions: { input: [...new Set(Object.values(pages))] },
  },
});
