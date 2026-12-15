import { useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { Icon } from '../components/Icon';
import { CardImage, ColorDots, Empty, PageHeader } from '../components/ui';
import { banRefusal, banViolations, DECK_FORMAT_NAMES, DECK_FORMATS, deckFormat, describeRefusal, violationLabel } from '../lib/banList';
import { MAIN_DECK_SIZE, totalCards } from '../lib/deckRules';
import type { DeckFormat } from '../lib/types';
import { useStore } from '../state/Store';
import { LeaderPicker } from './LeaderPicker';

export function DecksPage() {
  const { decks, cardsById, createDeck, deleteDeck } = useStore();
  const [picking, setPicking] = useState(false);
  const navigate = useNavigate();
  // The tab lives in the URL (?format=casual) so Back from a deck returns to the same tab.
  const [params, setParams] = useSearchParams();
  const format: DeckFormat = params.get('format') === 'casual' ? 'casual' : 'tournament';
  const inTab = decks.filter((d) => deckFormat(d) === format);
  const sorted = [...inTab].sort((a, b) => b.updatedAt.localeCompare(a.updatedAt));
  const countIn = (f: DeckFormat) => decks.filter((d) => deckFormat(d) === f).length;

  return (
    <div className="page">
      <PageHeader title="Decks">
        <Link to="/matchups" className="btn">
          Matchups
        </Link>
        <Link to="/games" className="btn">
          My games
        </Link>
        <button type="button" className="btn primary" onClick={() => setPicking(true)}>
          <Icon name="plus" size={18} /> New deck
        </button>
      </PageHeader>
      <div className="segmented" role="tablist" aria-label="Deck type">
        {DECK_FORMATS.map((f) => (
          <button
            key={f}
            role="tab"
            aria-selected={format === f}
            className={format === f ? 'active' : ''}
            onClick={() => setParams(f === 'tournament' ? {} : { format: f }, { replace: true })}
          >
            {DECK_FORMAT_NAMES[f]} ({countIn(f)})
          </button>
        ))}
      </div>
      <p className="muted small">
        {format === 'tournament'
          ? 'Competitive decks follow the official ban list and Standard rotation: banned cards, banned pairs and rotated-out cards can\'t be added.'
          : 'Casual decks are for fun: anything goes, and banned or rotated-out cards only show a warning.'}
      </p>
      {sorted.length === 0 ? (
        <Empty title={`No ${DECK_FORMAT_NAMES[format].toLowerCase()} decks yet`}>Pick a Leader to start a 50-card deck.</Empty>
      ) : (
        <ul className="list">
          {sorted.map((deck) => {
            const leader = deck.leaderId ? cardsById.get(deck.leaderId) : undefined;
            const count = totalCards(deck.cards);
            const issue = violationLabel(banViolations(deck.leaderId, Object.keys(deck.cards)));
            return (
              <li key={deck.id} className="list-row">
                <Link to={`/decks/${deck.id}`} className="list-main">
                  {leader && <CardImage card={leader} size="sm" />}
                  <span className="list-text">
                    <strong>
                      {deck.name}
                      {issue && (
                        <span className="banned-tag" title="Breaks the official ban list or Standard rotation">
                          {issue} cards
                        </span>
                      )}
                    </strong>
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
          refusal={(leader) => {
            const v = banRefusal(format, leader.id, null, []);
            return v ? { label: violationLabel([v]) ?? 'Banned', message: describeRefusal(v) } : null;
          }}
          onPick={(leader) => {
            setPicking(false);
            navigate(`/decks/${createDeck(leader, format).id}`);
          }}
        />
      )}
    </div>
  );
}
