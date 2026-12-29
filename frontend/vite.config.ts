import { defineConfig } from 'vite';
import preact from '@preact/preset-vite';
import { en } from './src/i18n/en';
import { pl } from './src/i18n/pl';

// Spring serves the build from the jar as /static/** and maps the page URLs to its HTML files
// (WebController, ScheduleController, ...). The dev server does the same, and passes /api to the backend.
const pages: Record<string, string> = {
  '/': 'map.html',
  '/planer': 'planner.html',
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
  const lang = localStorage.getItem('kiedy.lang') === 'en' ? 'en' : 'pl';
  document.querySelector('#loading span').textContent = ${JSON.stringify({ pl: pl.common.loading, en: en.common.loading })}[lang];
})();
</script>`;

// Visit counter (GoatCounter), added to every page here. count.js itself skips localhost, so development is not counted.
const counterHtml = `<script data-goatcounter="https://mpiotro4.goatcounter.com/count"
  async src="//gc.zgo.at/count.js"></script>`;

// What search engines and assistants read on the public pages. Most of them do not run scripts, so the title, the
// description and a heading with a few sentences and links are in the HTML itself, in Polish. The text is removed
// as soon as a browser that runs scripts reaches it: the page's own content takes its place.
// __ORIGIN__ is the site's address, filled in by the server (Pages.java), as the build does not know the domain.
// noindex: open to anyone, but not a search result. A bus's day says nothing until a bus is picked, and it came up
// in search instead of the live map.
const publicPages: Record<string, { id: keyof typeof pl.seo; path: string; noindex?: boolean }> = {
  'map.html': { id: 'map', path: '/' },
  'planner.html': { id: 'planner', path: '/planer' },
  'schedule.html': { id: 'schedule', path: '/rozklad' },
  'heatmap.html': { id: 'heatmap', path: '/heatmapa' },
  'bus.html': { id: 'bus', path: '/autobus', noindex: true },
  'about.html': { id: 'about', path: '/o-projekcie' },
};

function seo(html: string, file: string) {
  const page = publicPages[file];
  if (!page) return html;
  const { title, description, heading, text } = pl.seo[page.id];
  const url = '__ORIGIN__' + page.path;
  const head = `<title>${title}</title>
<meta name="description" content="${description}">
${page.noindex ? '<meta name="robots" content="noindex">' : `<link rel="canonical" href="${url}">`}
<meta property="og:type" content="website">
<meta property="og:site_name" content="Kiedy dojedzie">
<meta property="og:locale" content="pl_PL">
<meta property="og:title" content="${title}">
<meta property="og:description" content="${description}">
<meta property="og:url" content="${url}">`;
  const links = Object.values(publicPages)
    .map(p => `<li><a href="${p.path}">${pl.seo[p.id].heading}</a></li>`).join('\n');
  const intro = `<div id="intro">
<h1>${heading}</h1>
<p>${text}</p>
<ul>
${links}
</ul>
</div>
<script>document.getElementById('intro').remove();</script>`;
  return html.replace(/<title>.*<\/title>/, () => head)
    .replace('<div id="app"></div>', () => '<div id="app"></div>\n' + intro);
}

export default defineConfig({
  base: '/static/',
  plugins: [
    preact(),
    {
      name: 'kiedy-loading',
      transformIndexHtml: (html, ctx) => seo(html, ctx.filename.split('/').pop()!).replace('<div id="app"></div>', '<div id="app"></div>\n' + loadingHtml)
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
