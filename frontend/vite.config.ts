import { defineConfig } from 'vite';
import preact from '@preact/preset-vite';

// Spring serves the build from the jar as /static/** and maps the page URLs to its HTML files
// (WebController, ScheduleController, ...). The dev server does the same, and passes /api to the backend.
const pages: Record<string, string> = {
  '/': 'planner.html',
  '/dev': 'index.html',
  '/rozklad': 'schedule.html',
  '/parkingi': 'parking.html',
  '/heatmapa': 'heatmap.html',
  '/diagnostyka': 'diagnostics.html',
  '/agreement': 'agreement.html',
  '/autobus': 'bus.html',
};

export default defineConfig({
  base: '/static/',
  plugins: [
    preact(),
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
    rollupOptions: { input: Object.values(pages) },
  },
});
