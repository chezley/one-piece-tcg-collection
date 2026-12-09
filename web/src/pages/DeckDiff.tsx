import { useState } from 'react';
import { Link } from 'react-router-dom';
import { CardImage, Modal } from '../components/ui';
import { applicableCopies, changeLabel, closestLists, deckDiff, listLabel, missingStaples, overlap, STAPLE_SHARE } from '../lib/deckDiff';
import { additionViolation, describeViolation, MAIN_DECK_SIZE } from '../lib/deckRules';
import { percent } from '../lib/playRates';
import { placeLabel } from '../lib/tournaments';
import type { Card, Deck } from '../lib/types';
import { useStore } from '../state/Store';

/**
 * Compare with tournament lists: the published list for the same Leader that
 * is closest to the deck (most cards in common), the changes that would turn
 * the deck into it, each one tap to apply, and the staples of the Leader's top
 * lists the deck is missing. Step to the next-closest lists. Logic in
 * lib/deckDiff.ts. Same as the iOS app's `DeckDiffView`.
 */
export function DeckDiff({ deck, leader, onClose }: { deck: Deck; leader: Card | null; onClose: () => void }) {
  const { tournaments, cardsById, addToDeck, removeFromDeck } = useStore();
  // Ranked once when the sheet opens, so applying a change doesn't swap the list being compared.
  const [ranked] = useState(() => (leader ? closestLists(tournaments.events, leader.id, deck.cards) : []));
  const [index, setIndex] = useState(0);
  const [message, setMessage] = useState<string | null>(null);

  const ref = ranked[index] ?? null;
  const lines = ref ? deckDiff(deck.cards, ref.standing.cards!) : [];
  const missing = leader ? missingStaples(tournaments.events, leader.id, deck.cards) : [];
  const nameOf = (id: string) => cardsById.get(id)?.name ?? id;
  const listIndex = ref ? ref.event.standings.indexOf(ref.standing) : -1;

  const apply = (id: string, delta: number) => {
    if (delta < 0) {
      removeFromDeck(deck.id, id, -delta);
      setMessage(null);
      return;
    }
    const card = cardsById.get(id);
    setMessage(card ? addToDeck(deck.id, card, delta) : `${id} isn't in the card list yet.`);
  };

  /** Why an addition can't be applied right now, or null when it can (at least partly). */
  const blocked = (id: string, delta: number): string | null => {
    const card = cardsById.get(id);
    if (applicableCopies({ id, delta }, card, deck.cards, leader) > 0) return null;
    if (delta < 0) return null;
    if (!card) return 'Not in the card list yet.';
    const v = additionViolation(card, deck.cards, leader);
    return v ? describeViolation(v) : null;
  };

  const row = (id: string, delta: number, detail: string, key: string) => {
    const card = cardsById.get(id);
    const reason = blocked(id, delta);
    const n = applicableCopies({ id, delta }, card, deck.cards, leader);
    return (
      <li key={key} className="list-row diff-row">
        {card ? (
          <Link to={`/card/${id}`} className="list-main">
            <CardImage card={card} size="sm" />
            <span className="list-text">
              <strong className={delta > 0 ? 'diff-add' : 'diff-cut'}>{changeLabel(delta, card.name)}</strong>
              <span className="muted small">{detail}</span>
              {reason && <span className="small faint">{reason}</span>}
            </span>
          </Link>
        ) : (
          <span className="list-main">
            <span className="list-text">
              <strong className={delta > 0 ? 'diff-add' : 'diff-cut'}>{changeLabel(delta, id)}</strong>
              <span className="muted small">{detail}</span>
              {reason && <span className="small faint">{reason}</span>}
            </span>
          </span>
        )}
        <button
          type="button"
          className="btn ghost small"
          onClick={() => apply(id, delta)}
          disabled={n === 0}
          aria-label={`Apply ${changeLabel(delta, nameOf(id))}`}
        >
          {n > 0 && n < Math.abs(delta) ? `Apply ${delta > 0 ? '+' : '−'}${n}` : 'Apply'}
        </button>
      </li>
    );
  };

  return (
    <Modal title="Compare with tournament lists" onClose={onClose}>
      {!leader ? (
        <p className="muted">Choose a Leader first.</p>
      ) : !ref ? (
        <p className="muted">No tournament decklists for {leader.name} yet, so there is nothing to compare with.</p>
      ) : (
        <>
          <section className="diff-head" aria-label="Tournament list">
            <p className="small muted">
              {index === 0 ? 'Closest list' : `${placeLabel(index + 1)} closest list`} ({index + 1} of {ranked.length}) · shares{' '}
              {overlap(deck.cards, ref.standing.cards!)} of {MAIN_DECK_SIZE} cards with your deck
            </p>
            <strong>{listLabel(ref)}</strong>
            <span className="muted small">
              {ref.standing.player} ·{' '}
              <Link to={`/tournaments/${ref.event.id}${listIndex >= 0 ? `?list=${listIndex}` : ''}`} onClick={onClose}>
                Open on the Tournaments page
              </Link>
            </span>
            <div className="diff-pager">
              <button type="button" className="btn ghost small" onClick={() => setIndex(index - 1)} disabled={index === 0}>
                ‹ Closer
              </button>
              <button type="button" className="btn ghost small" onClick={() => setIndex(index + 1)} disabled={index >= ranked.length - 1}>
                Next closest ›
              </button>
            </div>
          </section>

          <h3>Changes</h3>
          {lines.length === 0 ? (
            <p className="ok small">Your deck matches this list.</p>
          ) : (
            <ul className="list">
              {lines.map((l) => row(l.id, l.delta, `You run ${l.ours}, the list runs ${l.theirs}`, `d-${l.id}`))}
            </ul>
          )}
        </>
      )}

      {leader && (
        <>
          <h3>Staples you're missing</h3>
          {missing.length === 0 ? (
            <p className="muted small">
              {ref ? `Your deck runs every card in at least ${percent(STAPLE_SHARE)} of this Leader's top lists.` : 'No top lists to find staples in.'}
            </p>
          ) : (
            <ul className="list">
              {missing.map((s) => row(s.id, s.copies, `In ${percent(s.share)} of top lists · usually ×${s.copies}`, `s-${s.id}`))}
            </ul>
          )}
        </>
      )}

      {message && (
        <p className="issues small" role="status">
          {message}
        </p>
      )}
    </Modal>
  );
}
