import { useMemo } from 'react';
import { Modal } from '../components/ui';
import {
  benchmark,
  CURVE_MAX,
  curveLabel,
  deckMetrics,
  formatMetric,
  formatOne,
  healthNotes,
  METRIC_ROWS,
  type HealthCard,
} from '../lib/deckHealth';
import { MAIN_DECK_SIZE } from '../lib/deckRules';
import type { Card } from '../lib/types';
import { useStore } from '../state/Store';

/**
 * Health check: the deck's cost curve, counters, Triggers, Blockers and card
 * types next to the average tournament list for the same Leader, with notes
 * where it is far off. Logic in lib/deckHealth.ts. Same as the iOS app's
 * `HealthCheckView`.
 */
export function HealthCheck({
  leader,
  cards,
  onClose,
}: {
  leader: Card | null;
  /** Main deck: card ID → copies. */
  cards: Record<string, number>;
  onClose: () => void;
}) {
  const { cardsById, tournaments } = useStore();
  const lookup = (id: string): HealthCard | undefined => cardsById.get(id);
  const deck = useMemo(() => deckMetrics(cards, lookup), [cards, cardsById]); // eslint-disable-line react-hooks/exhaustive-deps
  const bench = useMemo(
    () => (leader ? benchmark(tournaments.events, leader.id, lookup) : null),
    [leader, tournaments, cardsById], // eslint-disable-line react-hooks/exhaustive-deps
  );
  const notes = bench ? healthNotes(deck, bench) : [];
  const avg = bench?.metrics ?? null;
  const ref = bench?.topCut ? 'top-8 list' : 'tournament list';
  const peak = Math.max(1, ...deck.curve, ...(avg?.curve ?? []));

  return (
    <Modal title="Health check" onClose={onClose}>
      <p className="muted small">
        {bench
          ? `Compared with the average of ${bench.lists} ${bench.topCut ? 'top-8' : 'tournament'} ${bench.lists === 1 ? 'list' : 'lists'} for this Leader.`
          : 'No tournament decklists for this Leader yet, so this shows your deck’s own numbers only.'}
        {deck.cards < MAIN_DECK_SIZE && ` Your deck has ${deck.cards}/${MAIN_DECK_SIZE} cards so far.`}
      </p>

      {bench && (
        <section className="health-notes" aria-label="Notes">
          {notes.length > 0 ? (
            <ul>{notes.map((n) => <li key={n}>{n}</li>)}</ul>
          ) : (
            <p className="ok small">Close to the average {ref} on every count.</p>
          )}
        </section>
      )}

      <section aria-label="Cost curve">
        <h3>Cost curve</h3>
        <div className="curve" role="img" aria-label={`Cost curve: ${deck.curve.map((n, i) => `${n} at cost ${curveLabel(i)}`).join(', ')}`}>
          {deck.curve.map((n, i) => (
            <div key={i} className="curve-col">
              <span className="curve-count small">{n}</span>
              <div className="curve-track">
                <div className="curve-bar" style={{ height: `${(n / peak) * 100}%` }} />
                {avg && <div className="curve-avg" style={{ bottom: `${(avg.curve[i] / peak) * 100}%` }} title={`Avg ${formatOne(avg.curve[i])}`} />}
              </div>
              <span className="curve-label small muted">{curveLabel(i)}</span>
            </div>
          ))}
        </div>
        <p className="muted small">
          Bars: your deck, by cost (0–{CURVE_MAX - 1}, then {CURVE_MAX}+).{avg && ' Lines: the average list.'}
        </p>
      </section>

      <table className="mu-table health-table">
        <thead>
          <tr><th>Metric</th><th>Your deck</th>{avg && <th>Avg {ref}</th>}</tr>
        </thead>
        <tbody>
          {METRIC_ROWS.map((r) => (
            <tr key={r.key}>
              <th scope="row" className="mu-opp">{r.label}</th>
              <td className="mu-cell"><strong>{formatMetric(r.key, deck[r.key])}</strong></td>
              {avg && <td className="mu-cell">{formatMetric(r.key, avg[r.key])}</td>}
            </tr>
          ))}
        </tbody>
      </table>
    </Modal>
  );
}
