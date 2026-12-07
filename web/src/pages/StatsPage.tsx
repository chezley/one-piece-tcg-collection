import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { PriceChart } from '../components/PriceChart';
import { Chip, COLOR_SWATCH, PageHeader } from '../components/ui';
import { HISTORY_RANGES, collectionValueHistory, formatPercent, movers, type HistoryRange, type Mover } from '../lib/priceHistory';
import { formatPrice } from '../lib/prices';
import { baseIdOf, printingLabel } from '../lib/printings';
import { MARKETPLACES } from '../lib/quickBuy';
import { RARITY_LABELS, RARITY_ORDER } from '../lib/search';
import { collectionStats } from '../lib/stats';
import { CATEGORIES, COLORS } from '../lib/types';
import { useStore } from '../state/Store';
import { usePriceHistory } from '../state/usePriceHistory';

/** "+$1.20" / "-$0.50". */
function signed(value: number, currency: string): string {
  return `${value > 0 ? '+' : ''}${formatPrice(value, currency)}`;
}

function MoverRow({ mover, currency }: { mover: Mover; currency: string }) {
  const { cardsById } = useStore();
  const cardId = baseIdOf(mover.printing);
  const card = cardsById.get(cardId);
  const up = mover.change > 0;
  return (
    <li>
      <Link className="mover" to={`/card/${cardId}`} state={{ printing: mover.printing }}>
        <span className="mover-name">
          {card?.name ?? cardId}
          <span className="small muted"> · {mover.printing !== cardId ? printingLabel(mover.printing, card) : cardId}{mover.copies > 1 ? ` · ${mover.copies}×` : ''}</span>
        </span>
        <span className="mover-change">
          <span aria-hidden="true">{up ? '▲' : '▼'} </span>
          {signed(mover.change, currency)} <span className="small muted">({formatPercent(mover.percent)})</span>
          <br />
          <span className="small muted">
            {formatPrice(mover.from, currency)} → {formatPrice(mover.to, currency)}
          </span>
        </span>
      </Link>
    </li>
  );
}

/**
 * Collection value over time on the marketplace picked in Settings, and the
 * week's biggest movers among owned cards. Same as the iOS app's
 * `CollectionValueSection`.
 */
function CollectionValue() {
  const { ownedByPrinting, marketplace } = useStore();
  const history = usePriceHistory();
  const [range, setRange] = useState<HistoryRange['id']>('30d');
  const days = HISTORY_RANGES.find((r) => r.id === range)!.days;
  const value = useMemo(
    () => (history ? collectionValueHistory(history, ownedByPrinting, marketplace, days) : null),
    [history, ownedByPrinting, marketplace, days],
  );
  const moved = useMemo(() => (history ? movers(history, ownedByPrinting, marketplace) : null), [history, ownedByPrinting, marketplace]);
  const market = MARKETPLACES[marketplace].name;

  if (!history) return <section className="panel wide value-panel"><h2>Collection value</h2><p className="muted small">Loading prices…</p></section>;
  if (!value || !ownedByPrinting.size) {
    return (
      <section className="panel wide value-panel">
        <h2>Collection value</h2>
        <p className="muted small">
          {ownedByPrinting.size ? `No ${market} price history yet.` : 'Add cards to your collection to see what it is worth over time.'}
        </p>
      </section>
    );
  }
  const first = value.points[0];
  const last = value.points[value.points.length - 1];
  const change = last.value - first.value;
  return (
    <section className="panel wide value-panel">
      <div className="value-head">
        <h2>Collection value · {market}</h2>
        <div className="chips" role="group" aria-label="Time range">
          {HISTORY_RANGES.map((r) => (
            <Chip key={r.id} active={r.id === range} onClick={() => setRange(r.id)}>
              {r.label}
            </Chip>
          ))}
        </div>
      </div>
      <div className="value-head">
        <span className="value-now">{formatPrice(last.value, value.currency)}</span>
        {value.points.length > 1 && (
          <span className="value-change">
            <span aria-hidden="true">{change > 0 ? '▲ ' : change < 0 ? '▼ ' : ''}</span>
            {signed(change, value.currency)}
            {first.value > 0 && ` (${formatPercent((change / first.value) * 100)})`}
            <span className="muted small"> since {first.date}</span>
          </span>
        )}
      </div>
      <PriceChart points={value.points} currency={value.currency} label="Collection value" />
      <p className="muted small">
        Each day's lowest listing × your copies (cards tracked later count at their first price). Price history starts on {history.start}, when recording began.
        {value.unpriced > 0 && ` ${value.unpriced} ${value.unpriced === 1 ? 'copy has' : 'copies have'} no ${market} price and ${value.unpriced === 1 ? "isn't" : "aren't"} counted.`}
      </p>
      {moved && (moved.risers.length > 0 || moved.fallers.length > 0) && (
        <div className="movers">
          <div>
            <h2>Risers this week</h2>
            {moved.risers.length ? (
              <ul className="mover-list">{moved.risers.map((m) => <MoverRow key={m.printing} mover={m} currency={moved.currency} />)}</ul>
            ) : (
              <p className="muted small">None of your cards went up.</p>
            )}
          </div>
          <div>
            <h2>Fallers this week</h2>
            {moved.fallers.length ? (
              <ul className="mover-list">{moved.fallers.map((m) => <MoverRow key={m.printing} mover={m} currency={moved.currency} />)}</ul>
            ) : (
              <p className="muted small">None of your cards went down.</p>
            )}
          </div>
        </div>
      )}
    </section>
  );
}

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
        <CollectionValue />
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
        <section className="panel wide value-panel">
          <h2>Set completion</h2>
          {catalog.sets.map((s) => (
            <Progress key={s.code} label={`${s.code} · ${s.name}`} {...(stats.bySet.get(s.code) ?? { total: 0, collected: 0 })} />
          ))}
        </section>
      </div>
    </div>
  );
}
