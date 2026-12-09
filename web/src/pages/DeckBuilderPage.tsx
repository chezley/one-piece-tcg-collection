import { useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ActionMenu, CardImage, Chip, ColorDots, Empty, PageHeader, Stepper, useIncremental } from '../components/ui';
import { additionViolation, BULK_COPIES, describeViolation, isEligible, MAIN_DECK_SIZE, totalCards, validateDeck } from '../lib/deckRules';
import { artSplit, artSummary, baseIdOf, chosenPrinting, printingLabel } from '../lib/printings';
import { leaderStats, percent, playRate, sortByPlayRate } from '../lib/playRates';
import { MARKETPLACES } from '../lib/quickBuy';
import { matchesQuery } from '../lib/search';
import { MAIN_DECK_CATEGORIES, type Card, type CardPlayRate } from '../lib/types';
import { useStore } from '../state/Store';
import { BackButton } from './CardPage';
import { ArtPicker } from './ArtPicker';
import { LeaderPicker } from './LeaderPicker';
import { useQuickBuy } from './QuickBuy';
import { TestHand } from './TestHand';
import { HealthCheck } from './HealthCheck';
import { DeckDiff } from './DeckDiff';
import { BAN_LIST_URL, banRefusal, bansAddedBy, banViolations, DECK_FORMAT_NAMES, deckFormat, describeBan, describeRefusal, formatChangeRefusal, type BanViolation } from '../lib/banList';
import { CREDITS } from '../lib/legal';
import { Credit } from './LegalPages';

type CategoryFilter = 'All' | 'Character' | 'Event' | 'Stage';

function CardRow({
  card,
  rate,
  copies,
  canAdd,
  onAdd,
  onRemove,
  onAddMany,
  onRemoveMany,
  printing,
  artNote,
  onPickArt,
}: {
  card: Card;
  /** The deck's main art; shown, with a picker, only in the deck list. */
  printing?: string;
  /** What the art button says: "SP", "2× Standard · 1× TR · 1× SP"; null for "Choose art". */
  artNote?: string | null;
  onPickArt?: () => void;
  rate: CardPlayRate | null;
  copies: number;
  canAdd: boolean;
  onAdd: () => void;
  onRemove: () => void;
  /** Add / remove BULK_COPIES (4) at once, capped by the rules. */
  onAddMany: () => void;
  onRemoveMany: () => void;
}) {
  const details = [card.id, card.category, card.cost !== null && `Cost ${card.cost}`, card.power, card.counter !== null && `+${card.counter}`]
    .filter((x) => x !== null && x !== false && x !== '')
    .join(' · ');
  const tone = rate ? (rate.rate >= 0.75 ? 'high' : rate.rate >= 0.35 ? 'mid' : 'low') : '';
  return (
    <li className="list-row">
      <Link to={`/card/${card.id}`} className="list-main">
        <CardImage card={card} size="sm" printing={printing} />
        <span className="list-text">
          <strong>{card.name}</strong>
          <span className="muted small">
            <ColorDots colors={card.colors} /> {details}
          </span>
          {rate ? (
            <span className="small rate-line">
              <span className={`badge ${tone}`}>{percent(rate.rate)}</span>
              <span className="muted">×{rate.avgCopies.toFixed(1)}</span>
              {rate.simRate !== null && <span className="muted">Sim {percent(rate.simRate)}</span>}
              {rate.tournamentRate !== null && <span className="muted">Tourn. {percent(rate.tournamentRate)}</span>}
            </span>
          ) : (
            <span className="small faint">Not played</span>
          )}
        </span>
      </Link>
      <div className="row-controls">
        <Stepper label={card.name} value={copies} canIncrement={canAdd} onDecrement={onRemove} onIncrement={onAdd} />
        <div className="bulk-steps" role="group" aria-label={`${card.name}, ${BULK_COPIES} at a time`}>
          <button type="button" className="btn ghost small" onClick={onRemoveMany} disabled={copies === 0} aria-label={`Remove ${BULK_COPIES} ${card.name}`}>
            −{BULK_COPIES}
          </button>
          <button type="button" className="btn ghost small" onClick={onAddMany} disabled={!canAdd} aria-label={`Add ${BULK_COPIES} ${card.name}`}>
            +{BULK_COPIES}
          </button>
        </div>
        {onPickArt && card.variants.length > 0 && (
          <button type="button" className="btn ghost small art-btn" onClick={onPickArt} aria-label={`Choose art for ${card.name}`}>
            {artNote ?? 'Choose art'}
          </button>
        )}
      </div>
    </li>
  );
}

export function DeckBuilderPage() {
  const { id = '' } = useParams();
  const { decks, catalog, cardsById, playRates, addToDeck, removeFromDeck, updateDeck, setDeckArt, stepDeckArt, marketplace } = useStore();
  const deck = decks.find((d) => d.id === id);
  const leader = deck?.leaderId ? cardsById.get(deck.leaderId) ?? null : null;

  const [tab, setTab] = useState<'pool' | 'deck'>('pool');
  const [query, setQuery] = useState('');
  const [category, setCategory] = useState<CategoryFilter>('All');
  const [showUnplayed, setShowUnplayed] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [changingLeader, setChangingLeader] = useState(false);
  const [artFor, setArtFor] = useState<Card | null>(null);
  const [testingHand, setTestingHand] = useState(false);
  const [checkingHealth, setCheckingHealth] = useState(false);
  const [comparing, setComparing] = useState(false);
  const quickBuy = useQuickBuy();

  const stats = leader ? leaderStats(playRates, leader.id) : null;
  const pool = useMemo(() => {
    if (!leader) return [];
    const eligible = catalog.cards.filter((c) => isEligible(c, leader));
    const byId = new Map(eligible.map((c) => [c.id, c]));
    return sortByPlayRate(playRates, [...byId.keys()], leader.id).map((cid) => byId.get(cid)!);
  }, [leader, catalog.cards, playRates]);

  const hidesUnplayed = !!stats && !showUnplayed;
  const rateOf = (c: Card) => (leader ? playRate(playRates, c.id, leader.id) : null);
  const inCategory = (c: Card) => category === 'All' || c.category === category;
  const filteredPool = useMemo(
    () => pool.filter((c) => inCategory(c) && !(hidesUnplayed && !rateOf(c)) && matchesQuery(c, query)),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [pool, category, hidesUnplayed, query],
  );
  const unplayedCount = pool.filter((c) => inCategory(c) && !rateOf(c)).length;
  const { visible, more, sentinel } = useIncremental(filteredPool);

  if (!deck) {
    return (
      <div className="page">
        <PageHeader title="Deck" back={<BackButton />} />
        <Empty title="Deck not found">It may have been deleted.</Empty>
      </div>
    );
  }

  const count = totalCards(deck.cards);
  const complete = count === MAIN_DECK_SIZE;
  const deckIds = leader ? sortByPlayRate(playRates, Object.keys(deck.cards), leader.id) : Object.keys(deck.cards).sort();
  const deckLines = deckIds.flatMap((cid) => {
    const card = cardsById.get(cid);
    return card ? [{ card, count: deck.cards[cid] }] : [];
  });
  const issues = validateDeck(leader, deckLines);
  const breakdown = MAIN_DECK_CATEGORIES.map((cat) => [cat, deckLines.filter((l) => l.card.category === cat).reduce((s, l) => s + l.count, 0)] as const)
    .filter(([, n]) => n > 0)
    .map(([cat, n]) => `${n} ${cat}s`)
    .join(' · ');

  const format = deckFormat(deck);
  const otherFormat = format === 'tournament' ? 'casual' : 'tournament';
  const cardName = (cid: string) => cardsById.get(cid)?.name;
  const bans = banViolations(deck.leaderId, Object.keys(deck.cards));
  const banNotice = (vs: BanViolation[]) => (vs.length ? `Banned: ${vs.map((v) => describeBan(v, cardName)).join(' ')}` : null);
  // Competitive (tournament) decks refuse banned cards (addToDeck says why); casual decks add them with a notice.
  const add = (card: Card, copies = 1) => {
    const newBans = bansAddedBy(card.id, deck.leaderId, Object.keys(deck.cards));
    setError(addToDeck(deck.id, card, copies) ?? banNotice(newBans));
  };
  const switchFormat = () => {
    const refusal = formatChangeRefusal(otherFormat, deck.leaderId, Object.keys(deck.cards));
    if (refusal) return setError(refusal);
    updateDeck(deck.id, { format: otherFormat });
    setError(`Moved to ${DECK_FORMAT_NAMES[otherFormat]} decks.`);
  };
  /** The main-deck cards kept when switching to `l`: those still eligible with it. */
  const cardsKeptWith = (l: Card) =>
    Object.fromEntries(Object.entries(deck.cards).filter(([cid]) => {
      const c = cardsById.get(cid);
      return c && isEligible(c, l);
    }));
  const remove = (card: Card, copies = 1) => {
    removeFromDeck(deck.id, card.id, copies);
    setError(null);
  };
  const row = (card: Card, copies: number, inDeck = false) => (
    <CardRow
      key={card.id}
      card={card}
      rate={rateOf(card)}
      copies={copies}
      canAdd={additionViolation(card, deck.cards, leader) === null && !banRefusal(format, card.id, deck.leaderId, Object.keys(deck.cards))}
      onAdd={() => add(card)}
      onRemove={() => remove(card)}
      onAddMany={() => add(card, BULK_COPIES)}
      onRemoveMany={() => remove(card, BULK_COPIES)}
      printing={inDeck ? chosenPrinting(deck, card) : undefined}
      artNote={inDeck ? artSummary(artSplit(deck, card, copies), card) : undefined}
      onPickArt={inDeck ? () => setArtFor(card) : undefined}
    />
  );

  const exportList = () => {
    const text = [leader ? `1x${leader.id}` : '', ...deckLines.map((l) => `${l.count}x${l.card.id}`)].filter(Boolean).join('\n');
    navigator.clipboard?.writeText(text).then(
      () => setError('Deck list copied to the clipboard.'),
      () => setError("Couldn't copy the deck list."),
    );
  };

  return (
    <div className="page builder">
      <PageHeader title={deck.name} back={<BackButton />}>
        <ActionMenu label="Deck actions">
          <button type="button" className="btn ghost small" onClick={() => {
            const name = window.prompt('Deck name', deck.name);
            if (name?.trim()) updateDeck(deck.id, { name: name.trim() });
          }}>Rename</button>
          <button type="button" className="btn ghost small" onClick={() => setChangingLeader(true)}>Change Leader</button>
          <button type="button" className="btn ghost small" onClick={switchFormat}>Move to {DECK_FORMAT_NAMES[otherFormat]}</button>
          <button type="button" className="btn ghost small" onClick={() => quickBuy(deck, leader, deckLines).then(setError)} disabled={!leader && !deckLines.length}>
            Quick buy · {MARKETPLACES[marketplace].name}
          </button>
          <button type="button" className="btn ghost small" onClick={() => setTestingHand(true)} disabled={!deckLines.length}>Test hand</button>
          <button type="button" className="btn ghost small" onClick={() => setCheckingHealth(true)} disabled={!deckLines.length}>Health check</button>
          <button type="button" className="btn ghost small" onClick={() => setComparing(true)} disabled={!leader}>Compare with tournament lists</button>
          <button type="button" className="btn ghost small" onClick={exportList} disabled={!deckLines.length}>Copy list</button>
        </ActionMenu>
      </PageHeader>

      {leader ? (
        <section className="panel builder-head">
          <Link to={`/card/${leader.id}`}><CardImage card={leader} size="sm" printing={chosenPrinting(deck, leader)} /></Link>
          <div className="builder-head-text">
            <strong>
              {leader.name}
              {leader.variants.length > 0 && (
                <button type="button" className="btn ghost small art-btn" onClick={() => setArtFor(leader)} aria-label={`Choose art for ${leader.name}`}>
                  {chosenPrinting(deck, leader) !== leader.id ? printingLabel(chosenPrinting(deck, leader), leader) : 'Choose art'}
                </button>
              )}
            </strong>
            <span className="muted small"><ColorDots colors={leader.colors} /> {leader.colors.join('/')} · {leader.id} · {DECK_FORMAT_NAMES[format]} deck</span>
            <span className={complete ? 'ok' : ''}>
              {count}/{MAIN_DECK_SIZE} cards + Leader = {count + 1}/{MAIN_DECK_SIZE + 1}
            </span>
            <div className="bar"><div style={{ width: `${(count / MAIN_DECK_SIZE) * 100}%` }} className={complete ? 'ok-bg' : ''} /></div>
            <span className="muted small">
              {stats
                ? `Play rates from ${stats.decks} decklists (${stats.simDecks} OPTCGSim, ${stats.tournamentDecks} tournament) · ${playRates.from} – ${playRates.to}`
                : 'No tournament or OPTCGSim decklists for this Leader yet — cards are sorted by number.'}
            </span>
            <Credit>{CREDITS.playRates}</Credit>
          </div>
        </section>
      ) : (
        <Empty title="This deck has no Leader yet" />
      )}

      {bans.length > 0 && (
        <div className="issues banned" role="alert">
          <strong>
            {format === 'tournament'
              ? `This ${DECK_FORMAT_NAMES.tournament} deck breaks the ban list: remove these cards or move it to ${DECK_FORMAT_NAMES.casual}`
              : 'Not tournament legal: this deck breaks the ban list'}
          </strong>
          <ul>{bans.map((v) => <li key={describeBan(v)}>{describeBan(v, cardName)}</li>)}</ul>
          <a className="small" href={BAN_LIST_URL} target="_blank" rel="noreferrer">Official banned cards list</a>
          {format === 'tournament' && (
            <button type="button" className="btn ghost small" onClick={switchFormat}>Move to {DECK_FORMAT_NAMES.casual}</button>
          )}
        </div>
      )}

      <div className="segmented phone-only" role="tablist">
        <button role="tab" aria-selected={tab === 'pool'} className={tab === 'pool' ? 'active' : ''} onClick={() => setTab('pool')}>Card pool</button>
        <button role="tab" aria-selected={tab === 'deck'} className={tab === 'deck' ? 'active' : ''} onClick={() => setTab('deck')}>Deck ({count})</button>
      </div>

      <div className="builder-columns">
        <section className={`builder-col${tab === 'pool' ? ' shown' : ''}`}>
          <h2 className="desktop-only">Card pool</h2>
          <input className="search" type="search" placeholder="Name, number or type" value={query} onChange={(e) => setQuery(e.target.value)} aria-label="Search the card pool" />
          <div className="chips">
            {(['All', 'Character', 'Event', 'Stage'] as CategoryFilter[]).map((c) => (
              <Chip key={c} active={category === c} onClick={() => setCategory(c)}>{c}</Chip>
            ))}
          </div>
          {stats && (
            <label className="toggle">
              <input type="checkbox" checked={showUnplayed} onChange={(e) => setShowUnplayed(e.target.checked)} />
              Show {unplayedCount} cards without play rate
            </label>
          )}
          <p className="muted small">
            {filteredPool.length} {hidesUnplayed ? 'played cards' : 'cards'} · sorted by play rate
          </p>
          <ul className="list">{visible.map((c) => row(c, deck.cards[c.id] ?? 0))}</ul>
          {more && <div ref={sentinel} className="sentinel" />}
        </section>

        <section className={`builder-col${tab === 'deck' ? ' shown' : ''}`}>
          <h2 className="desktop-only">Deck ({count})</h2>
          {issues.length > 0 && (
            <div className="issues">
              <strong>To finish this deck</strong>
              <ul>{issues.map((v) => <li key={describeViolation(v)}>{describeViolation(v)}</li>)}</ul>
            </div>
          )}
          {breakdown && <p className="muted small">{breakdown}</p>}
          {deckLines.length === 0 ? (
            <p className="muted">No cards yet — add some from the card pool.</p>
          ) : (
            <ul className="list">{deckLines.map((l) => row(l.card, l.count, true))}</ul>
          )}
        </section>
      </div>

      {error && (
        <button type="button" className="toast" onClick={() => setError(null)}>
          {error}
        </button>
      )}

      {artFor && (
        <ArtPicker
          card={artFor}
          deck={deck}
          count={artFor.id === leader?.id ? 1 : deck.cards[artFor.id] ?? 0}
          onClose={() => setArtFor(null)}
          onPick={(printing) => {
            setDeckArt(deck.id, artFor.id, printing);
            setArtFor(null);
          }}
          onStep={(printing, delta) => stepDeckArt(deck.id, artFor, printing, delta)}
        />
      )}

      {checkingHealth && <HealthCheck leader={leader} cards={deck.cards} onClose={() => setCheckingHealth(false)} />}

      {comparing && <DeckDiff deck={deck} leader={leader} onClose={() => setComparing(false)} />}

      {testingHand && <TestHand leader={leader} deckLines={deckLines} onClose={() => setTestingHand(false)} />}

      {changingLeader && (
        <LeaderPicker
          onClose={() => setChangingLeader(false)}
          refusal={(l) => {
            const v = banRefusal(format, l.id, null, Object.keys(cardsKeptWith(l)));
            return v ? describeRefusal(v, cardName) : null;
          }}
          onPick={(l) => {
            setChangingLeader(false);
            // Keep only the cards that are still legal with the new Leader.
            const cards = cardsKeptWith(l);
            const art = Object.fromEntries(Object.entries(deck.art ?? {}).filter(([cid]) => cid in cards));
            const artCopies = Object.fromEntries(Object.entries(deck.artCopies ?? {}).filter(([p]) => baseIdOf(p) in cards));
            updateDeck(deck.id, { leaderId: l.id, cards, art, artCopies });
            setError(banNotice(bansAddedBy(l.id, null, Object.keys(cards))));
          }}
        />
      )}
    </div>
  );
}
