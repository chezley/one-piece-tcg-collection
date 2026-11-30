import { useMemo } from 'react';
import { COLOR_SWATCH, PageHeader } from '../components/ui';
import { RARITY_LABELS, RARITY_ORDER } from '../lib/search';
import { collectionStats } from '../lib/stats';
import { CATEGORIES, COLORS } from '../lib/types';
import { useStore } from '../state/Store';

function Progress({ label, collected, total, color }: { label: string; collected: number; total: number; color?: string }) {
  const pct = total ? collected / total : 0;
  return (
    <div className="progress-row">
      <div className="progress-label">
        <span>{label}</span>
        <span className="muted">
          {collected}/{total}
        </span>
      </div>
      <div className="bar" role="progressbar" aria-valuenow={Math.round(pct * 100)} aria-valuemin={0} aria-valuemax={100} aria-label={label}>
        <div style={{ width: `${pct * 100}%`, background: color }} />
      </div>
    </div>
  );
}

export function StatsPage() {
  const { catalog, ownedTotals } = useStore();
  const stats = useMemo(() => collectionStats(catalog.cards, ownedTotals), [catalog.cards, ownedTotals]);
  const { unique, copies, completion } = stats;

  return (
    <div className="page">
      <PageHeader title="Stats" />
      <div className="tiles">
        <div className="tile"><span className="tile-value">{unique}</span><span className="muted">Unique cards</span></div>
        <div className="tile"><span className="tile-value">{copies}</span><span className="muted">Total copies</span></div>
        <div className="tile"><span className="tile-value">{completion}%</span><span className="muted">Catalog completion</span></div>
      </div>
      <div className="stats-grid">
        <section className="panel">
          <h2>By color</h2>
          {COLORS.map((c) => (
            <Progress key={c} label={c} color={COLOR_SWATCH[c]} {...(stats.byColor.get(c) ?? { total: 0, collected: 0 })} />
          ))}
        </section>
        <section className="panel">
          <h2>By category</h2>
          {CATEGORIES.map((c) => (
            <Progress key={c} label={c} {...(stats.byCategory.get(c) ?? { total: 0, collected: 0 })} />
          ))}
          <h2>By rarity</h2>
          {RARITY_ORDER.filter((r) => stats.byRarity.has(r)).map((r) => (
            <Progress key={r} label={RARITY_LABELS[r] ?? r} {...stats.byRarity.get(r)!} />
          ))}
        </section>
        <section className="panel wide">
          <h2>Set completion</h2>
          {catalog.sets.map((s) => (
            <Progress key={s.code} label={`${s.code} · ${s.name}`} {...(stats.bySet.get(s.code) ?? { total: 0, collected: 0 })} />
          ))}
        </section>
      </div>
    </div>
  );
}
