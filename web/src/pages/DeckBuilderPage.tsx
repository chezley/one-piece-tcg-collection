import { cleanDeckName, deckNameError } from '../lib/deckNames';
import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { setCardTrail, useListNav, usePageKeys } from '../components/Shortcuts';
import { ActionMenu, CardImage, Chip, ColorDots, Empty, PageHeader, RarityChips, Stepper, useIncremental } from '../components/ui';
import { additionViolation, BULK_COPIES, describeViolation, isEligible, MAIN_DECK_SIZE, totalCards, validateDeck } from '../lib/deckRules';
import { artSplit, artSummary, chosenPrinting, printingLabel } from '../lib/printings';
import { leaderStats, percent, playRate, sortByPlayRate } from '../lib/playRates';
import { MARKETPLACES } from '../lib/quickBuy';
import { matchesQuery, matchesRarities, raritiesIn } from '../lib/search';
import { MAIN_DECK_CATEGORIES, type Card, type CardPlayRate } from '../lib/types';
import { useStore } from '../state/Store';
import { KEYS, load, save } from '../state/storage';
import { BackButton } from './CardPage';
import { ArtPicker } from './ArtPicker';
import { useQuickBuy } from './QuickBuy';
import { TestHand } from './TestHand';
import { HealthCheck } from './HealthCheck';
import { DeckDiff } from './DeckDiff';
import { MatchupPrep } from './MatchupPrep';
import { DeckImage } from './DeckImage';
import { deckGridOrder } from '../lib/deckImage';
import {
  BAN_LIST_URL,
  banRefusal,
  bansAddedBy,
  banViolations,
  brokenRules,
  DECK_FORMAT_NAMES,
  deckFormat,
  describeBan,
  formatChangeRefusal,
  violationLabel,
  type BanViolation,
} from '../lib/banList';
import { ROTATION_URL } from '../lib/rotation';
import { CREDITS } from '../lib/legal';
import { canRedo, canUndo, EMPTY_HISTORY, recordChange, redo, sameSnapshot, snapshotOf, undo, undoKey, type DeckSnapshot, type UndoHistory } from '../lib/deckUndo';
import { modKey, platformOf } from '../lib/shortcuts';
import { Credit } from './LegalPages';

type CategoryFilter = 'All' | 'Character' | 'Event' | 'Stage';

const platform = platformOf(typeof navigator === 'undefined' ? '' : navigator.userAgent);

/** How the deck column shows the deck: a compact grid of pictures (fits a whole deck on screen) or detailed rows. */
type DeckView = 'grid' | 'list';
const savedDeckView = (): DeckView => (load<unknown>(KEYS.deckView, 'grid') === 'list' ? 'list' : 'grid');

/** One card of the deck's grid view: its picture with the copy count, and − / + underneath. */
function DeckTile({
  card,
  copies,
  printing,
  canAdd,
  onAdd,
  onRemove,
}: {
  card: Card;
  copies: number;
  printing: string;
  canAdd: boolean;
  onAdd: () => void;
  onRemove: () => void;
}) {
  return (
    <li className="deck-tile" data-nav-item data-card-id={card.id}>
      <Link to={`/card/${card.id}`} className="deck-tile-art" title={card.name}>
        <CardImage card={card} printing={printing} />
        <span className="deck-tile-count" aria-label={`${copies} copies`}>×{copies}</span>
      </Link>
      <div className="deck-tile-steps">
        <button type="button" onClick={onRemove} aria-label={`Remove one ${card.name}`} data-key-remove>−</button>
        <button type="button" onClick={onAdd} disabled={!canAdd} aria-label={`Add one ${card.name}`} data-key-add>+</button>
      </div>
    </li>
  );
}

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
    <li className="list-row" data-nav-item data-card-id={card.id}>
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
  const [rarities, setRarities] = useState<string[]>([]);
  const [showUnplayed, setShowUnplayed] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [artFor, setArtFor] = useState<Card | null>(null);
  const [testingHand, setTestingHand] = useState(false);
  const [checkingHealth, setCheckingHealth] = useState(false);
  const [comparing, setComparing] = useState(false);
  const [prepping, setPrepping] = useState(false);
  const [sharingImage, setSharingImage] = useState(false);
  const [deckView, setDeckViewState] = useState<DeckView>(savedDeckView);
  const setDeckView = (v: DeckView) => {
    setDeckViewState(v);
    save(KEYS.deckView, v);
  };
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
  const inCategory = (c: Card) => (category === 'All' || c.category === category) && matchesRarities(c, rarities);
  const poolRarities = useMemo(() => raritiesIn(pool), [pool]);
  const filteredPool = useMemo(
    () => pool.filter((c) => inCategory(c) && !(hidesUnplayed && !rateOf(c)) && matchesQuery(c, query)),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [pool, category, rarities, hidesUnplayed, query],
  );
  const unplayedCount = pool.filter((c) => inCategory(c) && !rateOf(c)).length;
  const { visible, more, sentinel } = useIncremental(filteredPool);

  // Keyboard: j / k / arrows move through the pool and the deck, + / − add or remove one, h opens Test hand.
  const columns = useRef<HTMLDivElement>(null);
  useListNav(columns);
  usePageKeys((e) => {
    if (e.key !== 'h' || !deck || Object.keys(deck.cards).length === 0) return false;
    setTestingHand(true);
    return true;
  });

  // Undo / redo (⌘Z, ⌘⇧Z or Ctrl+Y, and the header buttons): what each change of cards or arts
  // actually did to this deck (lib/deckUndo.ts), kept while the builder is open.
  const [history, setHistory] = useState<UndoHistory>(EMPTY_HISTORY);
  const snapshot = useMemo(() => (deck ? snapshotOf(deck) : null), [deck]);
  const seen = useRef<DeckSnapshot | null>(null);
  /** Why the deck is about to change: an edit made here (recorded), an undo / redo (not), else it changed elsewhere. */
  const pending = useRef<'edit' | 'restore' | null>(null);
  useEffect(() => {
    setHistory(EMPTY_HISTORY);
    seen.current = null;
  }, [id]);
  useEffect(() => {
    const before = seen.current;
    seen.current = snapshot;
    const cause = pending.current;
    pending.current = null;
    if (!before || !snapshot || sameSnapshot(before, snapshot)) return;
    if (cause === 'edit') setHistory((h) => recordChange(h, before, snapshot));
    // Changed on another device or tab: undoing past it would throw that change away.
    else if (cause === null) setHistory(EMPTY_HISTORY);
  }, [snapshot]);
  const edit = (change: () => void) => {
    pending.current = 'edit';
    change();
  };
  const step = (kind: 'undo' | 'redo'): boolean => {
    if (!deck || !snapshot) return false;
    const next = kind === 'undo' ? undo(history, snapshot) : redo(history, snapshot);
    if (!next) return false;
    pending.current = 'restore';
    setHistory(next.history);
    updateDeck(deck.id, { cards: next.restore.cards, art: next.restore.art, artCopies: next.restore.artCopies });
    setError(kind === 'undo' ? 'Undone.' : 'Redone.');
    return true;
  };
  usePageKeys(
    (e) => {
      const mod = platform === 'mac' ? e.metaKey && !e.ctrlKey : e.ctrlKey && !e.metaKey;
      const kind = undoKey(e.key, mod, e.shiftKey, e.altKey);
      return kind ? step(kind) : false;
    },
    { modifiers: true },
  );

  const deckCardIds = deck ? Object.keys(deck.cards).join(',') : '';
  useEffect(() => {
    setCardTrail([...new Set([...filteredPool.map((c) => c.id), ...deckCardIds.split(',').filter(Boolean)])]);
  }, [filteredPool, deckCardIds]);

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
  const banNotice = (vs: BanViolation[]) => (vs.length ? `${violationLabel(vs)}: ${vs.map((v) => describeBan(v, cardName)).join(' ')}` : null);
  const broken = brokenRules(bans);
  // Competitive (tournament) decks refuse banned and rotated-out cards (addToDeck says why); casual decks add them with a notice.
  const add = (card: Card, copies = 1) => {
    const newBans = bansAddedBy(card.id, deck.leaderId, Object.keys(deck.cards));
    pending.current = 'edit';
    const refusal = addToDeck(deck.id, card, copies);
    if (refusal) pending.current = null;
    setError(refusal ?? banNotice(newBans));
  };
  const switchFormat = () => {
    const refusal = formatChangeRefusal(otherFormat, deck.leaderId, Object.keys(deck.cards));
    if (refusal) return setError(refusal);
    updateDeck(deck.id, { format: otherFormat });
    setError(`Moved to ${DECK_FORMAT_NAMES[otherFormat]} decks.`);
  };
  const remove = (card: Card, copies = 1) => {
    edit(() => removeFromDeck(deck.id, card.id, copies));
    setError(null);
  };
  const canAdd = (card: Card) =>
    additionViolation(card, deck.cards, leader) === null && !banRefusal(format, card.id, deck.leaderId, Object.keys(deck.cards));
  const row = (card: Card, copies: number, inDeck = false) => (
    <CardRow
      key={card.id}
      card={card}
      rate={rateOf(card)}
      copies={copies}
      canAdd={canAdd(card)}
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
        <div className="undo-buttons" role="group" aria-label="Undo and redo">
          <button type="button" className="btn ghost small" onClick={() => step('undo')} disabled={!canUndo(history)} aria-label="Undo" title={`Undo (${modKey(platform)}${platform === 'mac' ? '' : '+'}Z)`} aria-keyshortcuts={platform === 'mac' ? 'Meta+Z' : 'Control+Z'}>
            ↶
          </button>
          <button type="button" className="btn ghost small" onClick={() => step('redo')} disabled={!canRedo(history)} aria-label="Redo" title={platform === 'mac' ? 'Redo (⌘⇧Z)' : 'Redo (Ctrl+Y)'} aria-keyshortcuts={platform === 'mac' ? 'Meta+Shift+Z' : 'Control+Y'}>
            ↷
          </button>
        </div>
        <ActionMenu label="Deck actions">
          <button type="button" className="btn ghost small" onClick={() => {
            const name = window.prompt('Deck name', deck.name);
            if (name === null) return;
            const problem = deckNameError(decks, name, deck.id);
            if (problem) setError(problem);
            else updateDeck(deck.id, { name: cleanDeckName(name) });
          }}>Rename</button>
          <button type="button" className="btn ghost small" onClick={switchFormat}>Move to {DECK_FORMAT_NAMES[otherFormat]}</button>
          <button type="button" className="btn ghost small" onClick={() => quickBuy(deck, leader, deckLines).then(setError)} disabled={!leader && !deckLines.length}>
            Quick buy · {MARKETPLACES[marketplace].name}
          </button>
          <button type="button" className="btn ghost small" onClick={() => setTestingHand(true)} disabled={!deckLines.length}>Test hand</button>
          <button type="button" className="btn ghost small" onClick={() => setPrepping(true)} disabled={!leader}>Matchup prep</button>
          {/* Health check and tournament comparison are for Competitive decks only (owner's call). */}
          {format === 'tournament' && (
            <>
              <button type="button" className="btn ghost small" onClick={() => setCheckingHealth(true)} disabled={!deckLines.length}>Health check</button>
              <button type="button" className="btn ghost small" onClick={() => setComparing(true)} disabled={!leader}>Compare with tournament lists</button>
            </>
          )}
          <button type="button" className="btn ghost small" onClick={exportList} disabled={!deckLines.length}>Copy list</button>
          <button type="button" className="btn ghost small" onClick={() => setSharingImage(true)} disabled={!leader && !deckLines.length}>Share as image</button>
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
              ? `This ${DECK_FORMAT_NAMES.tournament} deck breaks ${broken}: remove these cards or move it to ${DECK_FORMAT_NAMES.casual}`
              : `Not tournament legal: this deck breaks ${broken}`}
          </strong>
          <ul>{bans.map((v) => <li key={describeBan(v)}>{describeBan(v, cardName)}</li>)}</ul>
          {bans.some((v) => v.kind !== 'rotated') && <a className="small" href={BAN_LIST_URL} target="_blank" rel="noreferrer">Official banned cards list</a>}
          {bans.some((v) => v.kind === 'rotated') && (
            <a className="small" href={ROTATION_URL} target="_blank" rel="noreferrer">Standard rotation (block numbers)</a>
          )}
          {format === 'tournament' && (
            <button type="button" className="btn ghost small" onClick={switchFormat}>Move to {DECK_FORMAT_NAMES.casual}</button>
          )}
        </div>
      )}

      <div className="segmented phone-only" role="tablist">
        <button role="tab" aria-selected={tab === 'pool'} className={tab === 'pool' ? 'active' : ''} onClick={() => setTab('pool')}>Card pool</button>
        <button role="tab" aria-selected={tab === 'deck'} className={tab === 'deck' ? 'active' : ''} onClick={() => setTab('deck')}>Deck ({count})</button>
      </div>

      <div ref={columns} className={`builder-columns${deckView === 'grid' && deckLines.length ? ' grid-view' : ''}`}>
        <section className={`builder-col${tab === 'pool' ? ' shown' : ''}`}>
          <h2 className="desktop-only">Card pool</h2>
          <input className="search" type="search" placeholder="Name, number or type" value={query} onChange={(e) => setQuery(e.target.value)} aria-label="Search the card pool" />
          <div className="chips">
            {(['All', 'Character', 'Event', 'Stage'] as CategoryFilter[]).map((c) => (
              <Chip key={c} active={category === c} onClick={() => setCategory(c)}>{c}</Chip>
            ))}
          </div>
          <RarityChips options={poolRarities} selected={rarities} onChange={setRarities} />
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
            <>
              <div className="segmented compact" role="tablist" aria-label="Deck view">
                <button role="tab" aria-selected={deckView === 'grid'} className={deckView === 'grid' ? 'active' : ''} onClick={() => setDeckView('grid')}>Grid</button>
                <button role="tab" aria-selected={deckView === 'list'} className={deckView === 'list' ? 'active' : ''} onClick={() => setDeckView('list')}>List</button>
              </div>
              {deckView === 'grid' ? (
                <ul className="deck-grid">
                  {deckGridOrder(deckLines).map((l) => (
                    <DeckTile
                      key={l.card.id}
                      card={l.card}
                      copies={l.count}
                      printing={chosenPrinting(deck, l.card)}
                      canAdd={canAdd(l.card)}
                      onAdd={() => add(l.card)}
                      onRemove={() => remove(l.card)}
                    />
                  ))}
                </ul>
              ) : (
                <ul className="list">{deckLines.map((l) => row(l.card, l.count, true))}</ul>
              )}
            </>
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
            edit(() => setDeckArt(deck.id, artFor.id, printing));
            setArtFor(null);
          }}
          onStep={(printing, delta) => edit(() => stepDeckArt(deck.id, artFor, printing, delta))}
        />
      )}

      {checkingHealth && format === 'tournament' && <HealthCheck leader={leader} cards={deck.cards} onClose={() => setCheckingHealth(false)} />}

      {comparing && format === 'tournament' && <DeckDiff deck={deck} leader={leader} onClose={() => setComparing(false)} />}

      {prepping && leader && <MatchupPrep leader={leader} cards={deck.cards} onClose={() => setPrepping(false)} />}

      {sharingImage && <DeckImage deck={deck} leader={leader} deckLines={deckLines} onClose={() => setSharingImage(false)} />}

      {testingHand && <TestHand leader={leader} deckLines={deckLines} onClose={() => setTestingHand(false)} />}
    </div>
  );
}
