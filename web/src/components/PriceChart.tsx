import { useId, useState, type PointerEvent } from 'react';
import { formatPrice } from '../lib/prices';

export interface ChartPoint {
  /** YYYY-MM-DD. */
  date: string;
  /** null: no value that day (a gap in the line). */
  value: number | null;
}

const W = 600;
const PAD = { top: 8, right: 8, bottom: 20, left: 8 };

function shortDate(iso: string): string {
  const [y, m, d] = iso.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d)).toLocaleDateString(undefined, { month: 'short', day: 'numeric', timeZone: 'UTC' });
}

/**
 * A single-series line chart of daily values (collection value, one art's
 * price), with a crosshair and tooltip on hover/touch. Same as the iOS app's
 * `PriceChartView`.
 */
export function PriceChart({ points, currency, label, height = 160 }: { points: ChartPoint[]; currency: string; label: string; height?: number }) {
  const [hover, setHover] = useState<number | null>(null);
  const gradient = useId();
  const values = points.map((p) => p.value).filter((v): v is number => v !== null);
  if (!values.length) return null;
  let min = Math.min(...values);
  let max = Math.max(...values);
  if (max === min) {
    max += max * 0.05 || 1;
    min = Math.max(0, min - (max - min));
  }
  const pad = (max - min) * 0.08;
  min = Math.max(0, min - pad);
  max += pad;
  const innerW = W - PAD.left - PAD.right;
  const innerH = height - PAD.top - PAD.bottom;
  const x = (i: number) => PAD.left + (points.length === 1 ? innerW / 2 : (i / (points.length - 1)) * innerW);
  const y = (v: number) => PAD.top + innerH - ((v - min) / (max - min)) * innerH;

  // Line segments, broken where a day has no value.
  const segments: string[] = [];
  let current = '';
  points.forEach((p, i) => {
    if (p.value === null) {
      if (current) segments.push(current);
      current = '';
      return;
    }
    current += `${current ? 'L' : 'M'}${x(i).toFixed(1)},${y(p.value).toFixed(1)}`;
  });
  if (current) segments.push(current);
  const area = segments.length === 1 && points.every((p) => p.value !== null) && points.length > 1
    ? `${segments[0]}L${x(points.length - 1).toFixed(1)},${PAD.top + innerH}L${x(0).toFixed(1)},${PAD.top + innerH}Z`
    : null;

  const first = points[0];
  const last = points[points.length - 1];
  const onMove = (e: PointerEvent<SVGSVGElement>) => {
    const rect = e.currentTarget.getBoundingClientRect();
    const px = ((e.clientX - rect.left) / rect.width) * W;
    const i = Math.round(((px - PAD.left) / innerW) * (points.length - 1));
    setHover(Math.min(points.length - 1, Math.max(0, i)));
  };
  const hovered = hover !== null ? points[hover] : null;
  const lastValue = [...points].reverse().find((p) => p.value !== null);

  return (
    <figure className="price-chart">
      <svg
        viewBox={`0 0 ${W} ${height}`}
        preserveAspectRatio="none"
        role="img"
        aria-label={`${label}: ${first.date} to ${last.date}${lastValue ? `, now ${formatPrice(lastValue.value!, currency)}` : ''}`}
        onPointerMove={onMove}
        onPointerDown={onMove}
        onPointerLeave={() => setHover(null)}
      >
        <defs>
          <linearGradient id={gradient} x1="0" x2="0" y1="0" y2="1">
            <stop offset="0" stopColor="var(--accent)" stopOpacity="0.18" />
            <stop offset="1" stopColor="var(--accent)" stopOpacity="0" />
          </linearGradient>
        </defs>
        <line className="chart-axis" x1={PAD.left} x2={W - PAD.right} y1={PAD.top + innerH} y2={PAD.top + innerH} />
        {area && <path d={area} fill={`url(#${gradient})`} />}
        {segments.map((d) => (
          <path key={d} d={d} className="chart-line" vectorEffect="non-scaling-stroke" />
        ))}
        {hovered && hover !== null && (
          <line className="chart-crosshair" x1={x(hover)} x2={x(hover)} y1={PAD.top} y2={PAD.top + innerH} vectorEffect="non-scaling-stroke" />
        )}
      </svg>
      {hovered && hover !== null && (
        <div className="chart-tooltip small" style={{ left: `${(x(hover) / W) * 100}%` }} role="status">
          <span className="muted">{shortDate(hovered.date)}</span>{' '}
          <strong>{hovered.value === null ? 'No price' : formatPrice(hovered.value, currency)}</strong>
        </div>
      )}
      <span className="chart-y chart-y-max small muted" aria-hidden="true">{formatPrice(max, currency)}</span>
      <span className="chart-y chart-y-min small muted" aria-hidden="true" style={{ top: `${((PAD.top + innerH) / height) * 100}%` }}>
        {formatPrice(min, currency)}
      </span>
      <figcaption className="chart-dates small muted">
        <span>{shortDate(first.date)}</span>
        <span>{shortDate(last.date)}</span>
      </figcaption>
    </figure>
  );
}
