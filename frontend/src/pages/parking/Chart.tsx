import { useEffect, useRef, useState } from 'preact/hooks';
import type { ParkingChart } from '../../shared/types';
import { AxisTitles } from '../../shared/axis';
import { pad } from '../../shared/format';
import { t } from '../../shared/i18n';

const L = 52, R = 20, T = 12, B = 44;

/**
 * Free spaces over the day: the typical curve with its 10–90 % band and, for a chosen date, what really happened.
 * A dashed line marks the chosen time; moving the mouse over the plot moves it (onHover: minute of the day).
 */
export function Chart({ chart: c, time, onHover }: { chart: ParkingChart; time: string; onHover: (minute: number) => void }) {
  // drawn at the box's own width, so the labels keep their size on a phone
  const box = useRef<HTMLDivElement>(null);
  const [W, setW] = useState(0);
  useEffect(() => {
    const ro = new ResizeObserver(([e]) => setW(Math.floor(e.contentRect.width)));
    ro.observe(box.current!);
    return () => ro.disconnect();
  }, []);
  const H = Math.max(244, Math.round(W * .4));
  const maxV = Math.max(c.capacity || 0, ...c.profile.map(p => p.p90), ...c.day.map(p => p.free), 10);
  const x = (m: number) => L + (W - L - R) * m / 1440;
  const y = (v: number) => T + (H - T - B) * (1 - v / maxV);
  const mid = (m: number) => x(m + c.bucket_min / 2);
  const [th, tm] = (time || '08:00').split(':').map(Number);
  const cur = x(th * 60 + tm);

  const top = c.profile.map(p => `${mid(p.minute)},${y(p.p90)}`);
  const bottom = c.profile.map(p => `${mid(p.minute)},${y(p.p10)}`).reverse();

  const hover = (ev: MouseEvent) => {
    const b = (ev.currentTarget as SVGRectElement).ownerSVGElement!.getBoundingClientRect();
    onHover(Math.max(0, Math.min(1439, (ev.clientX - b.left - L) / (W - L - R) * 1440)));
  };

  return (
    <div ref={box}>{W > 0 && <svg class="chart" width={W} height={H} role="img" aria-label={t.parking.chartLabel}>
      {[0, 1, 2, 3, 4].map(i => {
        const v = maxV * i / 4;
        return <g key={i}>
          <line x1={L} x2={W - R} y1={y(v)} y2={y(v)} style={{ stroke: 'var(--row-line)' }} />
          <text x={L - 6} y={y(v) + 4} text-anchor="end">{Math.round(v)}</text>
        </g>;
      })}
      {(W < 520 ? [0, 6, 12, 18, 24] : [0, 3, 6, 9, 12, 15, 18, 21, 24]).map(h =>
        <text key={h} x={x(h * 60)} y={H - 24} text-anchor="middle">{pad(h)}:00</text>)}
      <AxisTitles x={t.axes.time} y={t.axes.free} height={H} plot={{ left: L, right: W - R, top: T, bottom: H - B }} />
      {c.profile.length > 0 && <>
        <polygon points={top.concat(bottom).join(' ')} style={{ fill: 'var(--link)' }} opacity=".18" />
        <polyline fill="none" style={{ stroke: 'var(--link)' }} stroke-width="2.5"
                  points={c.profile.map(p => `${mid(p.minute)},${y(p.avg)}`).join(' ')} />
      </>}
      {c.day.length > 0 && <polyline fill="none" style={{ stroke: 'var(--d3)' }} stroke-width="1.8"
                                     points={c.day.map(p => `${x(p.minute)},${y(p.free)}`).join(' ')} />}
      <line x1={cur} x2={cur} y1={T} y2={H - B} style={{ stroke: 'var(--muted)' }} stroke-dasharray="4 3" />
      <rect x={L} y={T} width={W - L - R} height={H - T - B} fill="transparent" onMouseMove={hover} />
    </svg>}</div>
  );
}
