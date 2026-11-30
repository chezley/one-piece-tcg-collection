import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Icon } from '../components/Icon';
import { CardImage, ColorDots, Empty, PageHeader } from '../components/ui';
import { MAIN_DECK_SIZE, totalCards } from '../lib/deckRules';
import { useStore } from '../state/Store';
import { LeaderPicker } from './LeaderPicker';

export function DecksPage() {
  const { decks, cardsById, createDeck, deleteDeck } = useStore();
  const [picking, setPicking] = useState(false);
  const navigate = useNavigate();
  const sorted = [...decks].sort((a, b) => b.updatedAt.localeCompare(a.updatedAt));

  return (
    <div className="page">
      <PageHeader title="Decks">
        <Link to="/matchups" className="btn">
          Matchups
        </Link>
        <button type="button" className="btn primary" onClick={() => setPicking(true)}>
          <Icon name="plus" size={18} /> New deck
        </button>
      </PageHeader>
      {sorted.length === 0 ? (
        <Empty title="No decks yet">Pick a Leader to start a 50-card deck.</Empty>
      ) : (
        <ul className="list">
          {sorted.map((deck) => {
            const leader = deck.leaderId ? cardsById.get(deck.leaderId) : undefined;
            const count = totalCards(deck.cards);
            return (
              <li key={deck.id} className="list-row">
                <Link to={`/decks/${deck.id}`} className="list-main">
                  {leader && <CardImage card={leader} size="sm" />}
                  <span className="list-text">
                    <strong>{deck.name}</strong>
                    {leader && (
                      <span className="muted small">
                        <ColorDots colors={leader.colors} /> {leader.id} · {leader.colors.join('/')}
                      </span>
                    )}
                  </span>
                </Link>
                <span className={`deck-count${count === MAIN_DECK_SIZE ? ' complete' : ''}`}>
                  {count}/{MAIN_DECK_SIZE}
                </span>
                <button
                  type="button"
                  className="btn ghost small"
                  onClick={() => window.confirm(`Delete "${deck.name}"?`) && deleteDeck(deck.id)}
                  aria-label={`Delete ${deck.name}`}
                >
                  Delete
                </button>
              </li>
            );
          })}
        </ul>
      )}
      {picking && (
        <LeaderPicker
          onClose={() => setPicking(false)}
          onPick={(leader) => {
            setPicking(false);
            navigate(`/decks/${createDeck(leader).id}`);
          }}
        />
      )}
    </div>
  );
}
