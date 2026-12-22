import type { ComponentChildren } from 'preact';
import { useMemo, useState } from 'preact/hooks';
import { EmptyRow } from './components';
import { t } from './i18n';

/**
 * One column of a DataTable. `value` makes it sortable (a missing value sorts last, ascending and descending); `num` right-aligns it.
 * `cell` defaults to the value itself.
 */
export interface Col<R> {
  id: string;
  label: ComponentChildren;
  title?: string;
  value?: (r: R) => string | number | null | undefined;
  cell?: (r: R) => ComponentChildren;
  num?: boolean;
  cls?: string;
  /** left out on phones, where only the columns that matter most fit */
  wide?: boolean;
}

type Sort = { id: string; dir: 1 | -1 } | null;

const collator = new Intl.Collator('pl', { numeric: true, sensitivity: 'base' });

type Value = string | number | null | undefined;

const blank = (v: Value) => v == null || v === '';

/** `dir` turns the order of the values only: a missing value goes to the bottom either way. */
function compare(a: Value, b: Value, dir: 1 | -1) {
  if (blank(a) || blank(b)) return Number(blank(a)) - Number(blank(b));
  return dir * (typeof a === 'number' && typeof b === 'number' ? a - b : collator.compare(String(a), String(b)));
}

/**
 * A table whose columns sort on a click of the header (ascending, descending, back to the data's own order).
 * The header sticks to the top of the nearest scrolling container: do not wrap it in .scroll when that container
 * should scroll vertically (.scroll makes its own scroll box).
 */
export function DataTable<R>({ cols, rows, rowKey, empty = t.common.none, onRow, rowClass, rowTitle, onHover, isHovered, sort: initial = null }: {
  cols: Col<R>[];
  rows: R[];
  rowKey: (r: R) => string;
  empty?: ComponentChildren;
  onRow?: (r: R) => void;
  rowClass?: (r: R) => string;
  rowTitle?: (r: R) => string | undefined;
  /** the row under the pointer (null: none), and which row to mark as hovered from elsewhere (the map) */
  onHover?: (r: R | null) => void;
  isHovered?: (r: R) => boolean;
  sort?: Sort;
}) {
  const [sort, setSort] = useState<Sort>(initial);
  const sorted = useMemo(() => {
    const col = sort && cols.find(c => c.id === sort.id);
    if (!col?.value) return rows;
    const v = col.value, dir = sort!.dir;
    return rows.map((r, i) => [r, i] as const)
      .sort(([a, i], [b, j]) => compare(v(a), v(b), dir) || i - j)    // stable: ties keep the data's order
      .map(([r]) => r);
  }, [rows, sort, cols]);

  const clickHeader = (c: Col<R>) => {
    if (!c.value) return;
    setSort(s => (s?.id !== c.id ? { id: c.id, dir: 1 } : s.dir === 1 ? { id: c.id, dir: -1 } : null));
  };

  return (
    <table class="data">
      <thead><tr>{cols.map(c => {
        const on = sort?.id === c.id;
        return (
          <th key={c.id} title={c.title} class={(c.num ? 'num ' : '') + (c.value ? 'sortable' : '') + (on ? ' sorted' : '') + (c.wide ? ' wide' : '')}
              aria-sort={on ? (sort!.dir === 1 ? 'ascending' : 'descending') : undefined} onClick={() => clickHeader(c)}>
            {c.label}{c.value && <span class="sort-mark">{on ? (sort!.dir === 1 ? '▲' : '▼') : '↕'}</span>}
          </th>
        );
      })}</tr></thead>
      <tbody>{sorted.length ? sorted.map(r => {
        const k = rowKey(r);
        return (
          <tr key={k} title={rowTitle?.(r)}
              class={[onRow ? 'row' : '', rowClass?.(r) ?? '', isHovered?.(r) ? 'hl' : ''].join(' ').trim() || undefined}
              onClick={onRow && (() => onRow(r))}
              onMouseEnter={onHover && (() => onHover(r))} onMouseLeave={onHover && (() => onHover(null))}>
            {cols.map(c => <td key={c.id} class={[c.num ? 'num' : '', c.cls ?? '', c.wide ? 'wide' : ''].join(' ').trim() || undefined}>
              {c.cell ? c.cell(r) : c.value?.(r)}</td>)}
          </tr>
        );
      }) : <EmptyRow cols={cols.length}>{empty}</EmptyRow>}</tbody>
    </table>
  );
}
