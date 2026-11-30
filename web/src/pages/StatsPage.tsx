import { useMemo } from 'react';
import { COLOR_SWATCH, PageHeader } from '../components/ui';
import { RARITY_LABELS, RARITY_ORDER } from '../lib/search';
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
  const { catalog, ownedTotals, owned } = useStore();
  const stats = useMemo(() => {
    const has = (id: string) => (ownedTotals.get(id) ?? 0) > 0;
    const group = (key: (c: (typeof catalog.cards)[number]) => string[]) => {
      const m = new Map<string, { total: number; collected: number }>();
      for (const c of catalog.cards)
        for (const k of key(c)) {
          const g = m.get(k) ?? { total: 0, collected: 0 };
          g.total += 1;
          if (has(c.id)) g.collected += 1;
          m.set(k, g);
        }
      return m;
    };
    return {
      bySet: group((c) => [c.set]),
      byColor: group((c) => c.colors),
      byCategory: group((c) => [c.category]),
      byRarity: group((c) => [c.rarity]),
    };
  }, [catalog, ownedTotals]);

  const unique = ownedTotals.size;
  const copies = owned.reduce((s, o) => s + o.quantity, 0);
  const completion = catalog.cards.length ? Math.round((unique / catalog.cards.length) * 100) : 0;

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
