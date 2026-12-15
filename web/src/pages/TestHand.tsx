import { usePageKeys } from '../components/Shortcuts';
import { useMemo, useState } from 'react';
import { CardImage, Modal } from '../components/ui';
import {
  canDraw,
  canMulligan,
  copiesWhere,
  dealHand,
  formatOdds,
  DEFAULT_LIFE,
  handCards,
  inGroup,
  LAST_TURN,
  mulligan,
  nextTurn,
  ODDS_GROUPS,
  oddsTable,
  randomSeed,
  seededRandom,
  type OddsGroup,
  type TestHand as Hand,
} from '../lib/handOdds';
import type { Card } from '../lib/types';

/** What the odds panel counts: a built-in group, the player's own group, or one card. */
type OddsTarget = { kind: 'group'; group: OddsGroup } | { kind: 'custom' } | { kind: 'card'; id: string };

const targetKey = (t: OddsTarget) => (t.kind === 'group' ? `group:${t.group}` : t.kind === 'card' ? `card:${t.id}` : 'custom');
function parseTarget(key: string): OddsTarget {
  if (key === 'custom') return { kind: 'custom' };
  const [kind, value] = key.split(/:(.*)/s);
  return kind === 'card' ? { kind: 'card', id: value } : { kind: 'group', group: value as OddsGroup };
}

/**
 * Test hand: deals a random opening hand from the deck, with one mulligan and
 * draws through turns 1–3, and shows the exact odds of seeing a card or a
 * group of cards. Logic in lib/handOdds.ts. Same as the iOS app's `TestHandView`.
 */
export function TestHand({
  leader,
  deckLines,
  onClose,
}: {
  leader: Card | null;
  deckLines: Array<{ card: Card; count: number }>;
  onClose: () => void;
}) {
  const cards = useMemo(() => Object.fromEntries(deckLines.map((l) => [l.card.id, l.count])), [deckLines]);
  const byId = useMemo(() => new Map(deckLines.map((l) => [l.card.id, l.card])), [deckLines]);
  const deckSize = deckLines.reduce((s, l) => s + l.count, 0);
  const life = leader?.life ?? DEFAULT_LIFE;

  const [goingFirst, setGoingFirst] = useState(true);
  // One random sequence per dealt hand: the mulligan continues it.
  const [random, setRandom] = useState(() => seededRandom(randomSeed()));
  const [hand, setHand] = useState<Hand>(() => dealHand(cards, random, true, life));
  const deal = (first = goingFirst) => {
    const r = seededRandom(randomSeed());
    setRandom(() => r);
    setHand(dealHand(cards, r, first, life));
  };
  // n deals a new hand (components/Shortcuts.tsx).
  usePageKeys((e) => (e.key === 'n' ? (deal(), true) : false), { modal: true });
  const setTurnOrder = (first: boolean) => {
    setGoingFirst(first);
    deal(first);
  };

  const [target, setTarget] = useState<OddsTarget>({ kind: 'group', group: 'cost2' });
  const [custom, setCustom] = useState<Set<string>>(new Set());
  const toggleCustom = (id: string) => {
    const next = new Set(custom);
    if (!next.delete(id)) next.add(id);
    setCustom(next);
    setTarget({ kind: 'custom' });
  };
  const hits = copiesWhere(deckLines, (c) =>
    target.kind === 'group' ? inGroup(target.group, c) : target.kind === 'custom' ? custom.has(c.id) : c.id === target.id,
  );
  const rows = oddsTable(deckSize, hits, goingFirst);

  const { opening, drawn } = handCards(hand);
  const status = hand.turn === 0 ? (hand.mulliganed ? 'Opening hand · after mulligan' : 'Opening hand') : `Turn ${hand.turn}`;
  const drawLabel = hand.turn === 0 && goingFirst ? 'Turn 1 (no draw)' : `Draw · turn ${hand.turn + 1}`;

  return (
    <Modal title="Test hand" onClose={onClose}>
      <div className="segmented" role="radiogroup" aria-label="Turn order">
        <button type="button" role="radio" aria-checked={goingFirst} className={goingFirst ? 'active' : ''} onClick={() => setTurnOrder(true)}>Going first</button>
        <button type="button" role="radio" aria-checked={!goingFirst} className={!goingFirst ? 'active' : ''} onClick={() => setTurnOrder(false)}>Going second</button>
      </div>

      <section className="test-hand" aria-label="Sample hand">
        <p className="small">
          <strong>{status}</strong>
          <span className="muted"> · {life} Life cards set aside · {Math.max(0, deckSize - opening.length - life - drawn.length)} left in deck</span>
        </p>
        <div className="hand-cards">
          {opening.map((id, i) => (
            <HandCard key={`o${i}`} card={byId.get(id)} />
          ))}
          {drawn.map((id, i) => (
            <HandCard key={`d${i}`} card={byId.get(id)} note={`Turn ${goingFirst ? i + 2 : i + 1}`} />
          ))}
        </div>
        <div className="hand-actions">
          <button type="button" className="btn small" onClick={() => deal()}>New hand</button>
          <button type="button" className="btn ghost small" onClick={() => setHand(mulligan(hand, random))} disabled={!canMulligan(hand)}>
            Mulligan
          </button>
          <button type="button" className="btn ghost small" onClick={() => setHand(nextTurn(hand))} disabled={!canDraw(hand)}>
            {canDraw(hand) ? drawLabel : `Turn ${LAST_TURN} reached`}
          </button>
        </div>
      </section>

      <section className="hand-odds" aria-label="Draw odds">
        <h3>Draw odds</h3>
        <label className="select">
          Chance to see at least one
          <select value={targetKey(target)} onChange={(e) => setTarget(parseTarget(e.target.value))}>
            <optgroup label="Groups">
              {ODDS_GROUPS.map((g) => (
                <option key={g.id} value={`group:${g.id}`}>{g.name}</option>
              ))}
              <option value="custom">Your group ({custom.size} {custom.size === 1 ? 'card' : 'cards'})</option>
            </optgroup>
            <optgroup label="Cards">
              {deckLines.map((l) => (
                <option key={l.card.id} value={`card:${l.card.id}`}>{l.count}× {l.card.name} ({l.card.id})</option>
              ))}
            </optgroup>
          </select>
        </label>
        <p className="muted small">
          {hits} of {deckSize} cards · {goingFirst ? 'going first' : 'going second'} · with a mulligan means you redraw any hand without one.
        </p>
        <table className="mu-table odds-table">
          <thead>
            <tr><th>When</th><th>Cards seen</th><th>No mulligan</th><th>With mulligan</th></tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.turn}>
                <th scope="row" className="mu-opp">{r.label}</th>
                <td className="mu-cell">{r.seen}</td>
                <td className="mu-cell"><strong>{formatOdds(r.noMulligan)}</strong></td>
                <td className="mu-cell"><strong>{formatOdds(r.withMulligan)}</strong></td>
              </tr>
            ))}
          </tbody>
        </table>

        <details className="custom-group" open={target.kind === 'custom'}>
          <summary>Your group: tick cards</summary>
          <ul className="list">
            {deckLines.map((l) => (
              <li key={l.card.id} className="list-row">
                <label className="toggle">
                  <input type="checkbox" checked={custom.has(l.card.id)} onChange={() => toggleCustom(l.card.id)} />
                  {l.count}× {l.card.name} <span className="muted small">{l.card.id}{l.card.cost !== null ? ` · Cost ${l.card.cost}` : ''}</span>
                </label>
              </li>
            ))}
          </ul>
        </details>
      </section>
    </Modal>
  );
}

function HandCard({ card, note }: { card: Card | undefined; note?: string }) {
  if (!card) return null;
  return (
    <figure className="hand-card">
      <CardImage card={card} size="md" />
      <figcaption className="small">{note ? <strong>{note}</strong> : null}<span>{card.name}</span></figcaption>
    </figure>
  );
}
