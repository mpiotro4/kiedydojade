import { useEffect, useRef } from 'preact/hooks';

/**
 * Calls fn every `ms` while the component is mounted, always the latest fn.
 * whenVisible: skip the call while the tab is hidden.
 */
export function useInterval(fn: () => void, ms: number, whenVisible = false) {
  const saved = useRef(fn);
  saved.current = fn;
  useEffect(() => {
    const id = setInterval(() => { if (!whenVisible || !document.hidden) saved.current(); }, ms);
    return () => clearInterval(id);
  }, [ms, whenVisible]);
}

/** Runs fn once after mount (for a page's first load). */
export function useMount(fn: () => void) {
  useEffect(() => { fn(); }, []);
}
