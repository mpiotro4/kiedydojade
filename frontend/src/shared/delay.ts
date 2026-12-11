// Delay colours: the same thresholds on every page. The colours themselves are in theme.css.

/** the name of the theme variable for a delay in minutes (null: no data) */
export const delayVarName = (d: number | null | undefined) =>
  d == null ? '--unk' : d <= -1 ? '--early' : d < 1 ? '--ok' : d < 3 ? '--d1' : d < 6 ? '--d3' : '--d6';

/** the delay's colour for CSS: var(--…) */
export const delayVar = (d: number | null | undefined) => `var(${delayVarName(d)})`;

/** dark text on the yellow band, white elsewhere */
export const textOnDelay = (d: number | null | undefined) => (d != null && d >= 1 && d < 3 ? '#1a202c' : '#fff');

/**
 * A theme variable's current value. Only for what cannot take var(): Leaflet's vector layers set colours as SVG
 * attributes. Everything else uses delayVar / var(--…) and follows a theme switch by itself.
 */
export const cssVar = (name: string) => getComputedStyle(document.documentElement).getPropertyValue(name).trim();
