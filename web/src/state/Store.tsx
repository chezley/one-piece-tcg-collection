import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { addOwnedCopies, setOwnedQuantity, totalsByCard, totalsByPrinting } from '../lib/collection';
import { addableCopies, additionViolation, describeViolation } from '../lib/deckRules';
import { banRefusal, deckFormat, describeRefusal } from '../lib/banList';
import { blocksFromCatalog, setCardBlocks } from '../lib/rotation';
import { parseBinderArt, withBinderArt, type BinderArt } from '../lib/binder';
import { steppedArtCopies, withArt, withoutArtCopies } from '../lib/printings';
import { EMPTY_PRICES, withLinks, type LinksFile, type PriceDataset } from '../lib/prices';
import { DEFAULT_MARKETPLACE, MARKETPLACES, type Marketplace } from '../lib/quickBuy';
import { EMPTY_SPOILERS, type SpoilerDataset } from '../lib/spoilers';
import { normalizeGame, sortGames, type LoggedGame } from '../lib/gameLog';
import { uniqueDeckName } from '../lib/deckNames';
import { EMPTY_TOURNAMENTS, type TournamentDataset } from '../lib/tournaments';
import {
  EMPTY_PLAY_RATES,
  type Card,
  type Catalog,
  type Deck,
  type DeckFormat,
  type OwnedCard,
  type PlayRateDataset,
} from '../lib/types';
import { loadAllUserData, readUserData, storedSchemaVersion, type KeyValueStorage, type RecoveredData } from './migrate';
import { KEYS, load, requestPersistentStorage, save } from './storage';
import { useCloudSync, type SyncControl } from './sync';
import type { SyncData } from '../lib/sync';

export type Theme = 'system' | 'light' | 'dark';

interface DataState {
  status: 'loading' | 'ready' | 'error';
  catalog: Catalog;
  cardsById: Map<string, Card>;
  playRates: PlayRateDataset;
  /** Minimum price per printing (empty when unavailable). */
  prices: PriceDataset;
  /** Tournament results for the Tournaments tab (empty when unavailable). */
  tournaments: TournamentDataset;
  /** Upcoming sets and their revealed cards for Spoilers (empty when unavailable). */
  spoilers: SpoilerDataset;
  /** Card IDs with mirrored art in `art/<ID>.webp` (see tools/fetch_card_art.py). */
  artIds: Set<string>;
}

interface StoreValue extends DataState {
  owned: OwnedCard[];
  ownedTotals: Map<string, number>;
  /** Printing ID (the card ID for the standard art) -> copies owned. */
  ownedByPrinting: Map<string, number>;
  /** Sets the copies of one printing of a card (`printing`: printing ID; omit for the standard art). */
  setOwnedQuantity: (cardId: string, quantity: number, printing?: string) => void;
  /** Adds (or, when negative, removes) copies of one printing, standard art by default. */
  addOwnedCopies: (cardId: string, delta: number, printing?: string) => void;
  replaceCollection: (owned: OwnedCard[]) => void;
  /** Applies a change to the collection (graded copies: lib/grading.ts). */
  editCollection: (change: (owned: OwnedCard[]) => OwnedCard[]) => void;

  /** The art picked for each card's binder pocket (Collection → Binder). */
  binderArt: BinderArt;
  /** Picks the art a card's binder pocket shows; the standard art clears the pick. */
  setBinderArt: (cardId: string, printing: string) => void;
  replaceBinderArt: (art: BinderArt) => void;

  decks: Deck[];
  /** New deck in `format` (default tournament); callers check the Leader against the ban list first (`banRefusal`). */
  createDeck: (leader: Card, format?: DeckFormat) => Deck;
  /** Saves a new deck with these main-deck cards (already checked against the rules, see `buildDeckImport`). */
  importDeck: (name: string, leaderId: string, cards: Record<string, number>, format?: DeckFormat) => Deck;
  updateDeck: (id: string, change: Partial<Pick<Deck, 'name' | 'leaderId' | 'cards' | 'art' | 'artCopies' | 'format'>>) => void;
  /** Picks the art (printing) the deck uses for every copy of one of its cards. */
  setDeckArt: (deckId: string, cardId: string, printingId: string) => void;
  /** Moves one copy of a deck card from its main art to `printingId` (delta 1) or back (-1). */
  stepDeckArt: (deckId: string, card: Card, printingId: string, delta: 1 | -1) => void;
  deleteDeck: (id: string) => void;
  /** Adds up to `copies` (default 1), as many as the rules (and, in tournament decks, the ban list) allow; returns why none could be added, or null. */
  addToDeck: (deckId: string, card: Card, copies?: number) => string | null;
  /** Removes up to `copies` (default 1). */
  removeFromDeck: (deckId: string, cardId: string, copies?: number) => void;
  replaceDecks: (decks: Deck[]) => void;

  /** Games logged in My games, newest first (lib/gameLog.ts). */
  games: LoggedGame[];
  /** Logs a game (the ID and logged time are filled in). */
  logGame: (game: Omit<LoggedGame, 'id' | 'loggedAt'>) => void;
  deleteGame: (id: string) => void;
  replaceGames: (games: LoggedGame[]) => void;

  /** Saved data that couldn't be read at startup and was kept aside (see migrate.ts). */
  recovered: RecoveredData[];
  dismissRecovered: (key: string) => void;

  theme: Theme;
  setTheme: (theme: Theme) => void;

  /** Marketplace Quick buy opens, chosen in Settings. */
  marketplace: Marketplace;
  setMarketplace: (market: Marketplace) => void;
  /** Quick buy leaves out copies already in the collection. */
  quickBuyOnlyMissing: boolean;
  setQuickBuyOnlyMissing: (on: boolean) => void;

  /** Sync across devices while signed in (state/sync.ts). */
  sync: SyncControl;
}

const StoreContext = createContext<StoreValue | null>(null);

const EMPTY_CATALOG: Catalog = { sets: [], cards: [] };

const THEMES: readonly Theme[] = ['system', 'light', 'dark'];

/** localStorage, or null where the browser blocks it (reading `window.localStorage` itself can throw). */
function browserStorage(): KeyValueStorage | null {
  try {
    return window.localStorage;
  } catch {
    return null;
  }
}

const NO_STORAGE: KeyValueStorage = { getItem: () => null, setItem: () => {}, length: 0, key: () => null };

/**
 * Saves `value` under `key` whenever it changes, but never the value it was
 * loaded with: that is already stored, and when the stored data couldn't be
 * read the app starts empty, and writing that empty value would replace the
 * user's data. Nothing is saved at all when `writable` is false.
 */
function usePersisted(key: string, value: unknown, writable: boolean) {
  const loaded = useRef(value);
  useEffect(() => {
    if (writable && value !== loaded.current) save(key, value);
  }, [key, value, writable]);
}

function newId(): string {
  return typeof crypto !== 'undefined' && 'randomUUID' in crypto
    ? crypto.randomUUID()
    : `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`;
}

export function StoreProvider({ children }: { children: ReactNode }) {
  const [data, setData] = useState<DataState>({
    status: 'loading',
    catalog: EMPTY_CATALOG,
    cardsById: new Map(),
    playRates: EMPTY_PLAY_RATES,
    prices: EMPTY_PRICES,
    tournaments: EMPTY_TOURNAMENTS,
    spoilers: EMPTY_SPOILERS,
    artIds: new Set(),
  });
  const [userData] = useState(() => loadAllUserData(browserStorage() ?? NO_STORAGE));
  const [owned, setOwned] = useState<OwnedCard[]>(userData.collection.value);
  const [decks, setDecks] = useState<Deck[]>(userData.decks.value);
  const [games, setGames] = useState<LoggedGame[]>(userData.games.value);
  const [binderArt, setBinderArtMap] = useState<BinderArt>(() => parseBinderArt(load<unknown>(KEYS.binderArt, {})) ?? {});
  const [recovered, setRecovered] = useState<RecoveredData[]>(() =>
    [userData.collection.recovered, userData.decks.recovered, userData.games.recovered].filter((r): r is RecoveredData => r !== null),
  );
  const [theme, setTheme] = useState<Theme>(() => {
    const saved = load<unknown>(KEYS.theme, 'system');
    return THEMES.includes(saved as Theme) ? (saved as Theme) : 'system';
  });
  const [marketplace, setMarketplace] = useState<Marketplace>(() => {
    const saved = load<string | null>(KEYS.marketplace, null);
    return saved && saved in MARKETPLACES ? (saved as Marketplace) : DEFAULT_MARKETPLACE;
  });
  const [quickBuyOnlyMissing, setQuickBuyOnlyMissing] = useState<boolean>(() => load<unknown>(KEYS.quickBuyOnlyMissing, false) === true);

  useEffect(() => {
    void requestPersistentStorage();
  }, []);

  useEffect(() => {
    let cancelled = false;
    Promise.all([
      fetch('data/catalog.json').then((r) => (r.ok ? (r.json() as Promise<Catalog>) : Promise.reject(r.status))),
      // The deck builder still works without play rates.
      fetch('data/playrates.json')
        .then((r) => (r.ok ? (r.json() as Promise<PlayRateDataset>) : EMPTY_PLAY_RATES))
        .catch(() => EMPTY_PLAY_RATES),
      // Prices are optional too: cards just show none.
      fetch('data/prices.json')
        .then((r) => (r.ok ? (r.json() as Promise<PriceDataset>) : EMPTY_PRICES))
        .catch(() => EMPTY_PRICES),
      // Buy links per art are optional: the buy button searches instead.
      fetch('data/links.json')
        .then((r) => (r.ok ? (r.json() as Promise<LinksFile>) : null))
        .catch(() => null),
      // Tournament results are optional: the tab says there are none yet.
      fetch('data/tournaments.json')
        .then((r) => (r.ok ? (r.json() as Promise<TournamentDataset>) : EMPTY_TOURNAMENTS))
        .catch(() => EMPTY_TOURNAMENTS),
      // Spoilers are optional too: the page says nothing is announced yet.
      fetch('data/spoilers.json')
        .then((r) => (r.ok ? (r.json() as Promise<SpoilerDataset>) : EMPTY_SPOILERS))
        .catch(() => EMPTY_SPOILERS),
      // Card art is optional: without it (e.g. local dev) cards show as colored tiles.
      fetch('art/index.json')
        .then((r) => (r.ok ? (r.json() as Promise<string[]>) : []))
        .catch(() => [] as string[]),
    ])
      .then(([catalog, playRates, prices, links, tournaments, spoilers, art]) => {
        if (cancelled) return;
        setCardBlocks(blocksFromCatalog(catalog.cards));
        setData({
          status: 'ready',
          catalog,
          cardsById: new Map(catalog.cards.map((c) => [c.id, c])),
          playRates,
          prices: withLinks(prices && typeof prices.prices === 'object' ? prices : EMPTY_PRICES, links),
          tournaments: tournaments && Array.isArray(tournaments.events) ? tournaments : EMPTY_TOURNAMENTS,
          spoilers: spoilers && Array.isArray(spoilers.sets) ? spoilers : EMPTY_SPOILERS,
          artIds: new Set(Array.isArray(art) ? art : []),
        });
      })
      .catch(() => !cancelled && setData((d) => ({ ...d, status: 'error' })));
    return () => {
      cancelled = true;
    };
  }, []);

  usePersisted(KEYS.collection, owned, userData.collection.writable);
  usePersisted(KEYS.decks, decks, userData.decks.writable);
  usePersisted(KEYS.games, games, userData.games.writable);
  usePersisted(KEYS.binderArt, binderArt, true);
  useEffect(() => {
    save(KEYS.marketplace, marketplace);
  }, [marketplace]);
  useEffect(() => {
    save(KEYS.quickBuyOnlyMissing, quickBuyOnlyMissing);
  }, [quickBuyOnlyMissing]);
  useEffect(() => {
    save(KEYS.theme, theme);
    if (theme === 'system') document.documentElement.removeAttribute('data-theme');
    else document.documentElement.setAttribute('data-theme', theme);
  }, [theme]);

  // Keep tabs in sync when the collection changes in another window.
  // Data that doesn't read cleanly is ignored rather than replacing this tab's.
  useEffect(() => {
    const onStorage = (e: StorageEvent) => {
      if (e.key === KEYS.binderArt) {
        let art: BinderArt | null = null;
        try {
          art = parseBinderArt(e.newValue === null ? {} : JSON.parse(e.newValue));
        } catch {
          // Unreadable: keep this tab's.
        }
        if (art) setBinderArtMap(art);
        return;
      }
      if (e.key !== KEYS.collection && e.key !== KEYS.decks && e.key !== KEYS.games) return;
      const storage = browserStorage();
      if (!storage || e.newValue === null) return;
      const version = storedSchemaVersion(storage);
      if (e.key === KEYS.collection) {
        const value = readUserData('collection', version, e.newValue);
        if (value) setOwned(value);
      } else if (e.key === KEYS.games) {
        const value = readUserData('games', version, e.newValue);
        if (value) setGames(value);
      } else {
        const value = readUserData('decks', version, e.newValue);
        if (value) setDecks(value);
      }
    };
    window.addEventListener('storage', onStorage);
    return () => window.removeEventListener('storage', onStorage);
  }, []);

  const syncData = useMemo<SyncData>(
    () => ({ collection: owned, decks, games, settings: { marketplace, quickBuyOnlyMissing }, binderArt }),
    [owned, decks, games, marketplace, quickBuyOnlyMissing, binderArt],
  );
  const applySynced = useCallback((next: SyncData) => {
    setOwned(next.collection);
    setDecks(next.decks);
    setGames(next.games);
    if (next.settings.marketplace in MARKETPLACES) setMarketplace(next.settings.marketplace as Marketplace);
    setQuickBuyOnlyMissing(next.settings.quickBuyOnlyMissing);
    setBinderArtMap(next.binderArt);
  }, []);
  const sync = useCloudSync({
    data: syncData,
    apply: applySynced,
    writable: userData.collection.writable && userData.decks.writable && userData.games.writable,
  });

  const touch = (deck: Deck, change: Partial<Deck>): Deck => ({ ...deck, ...change, updatedAt: new Date().toISOString() });

  // Deck names are unique (lib/deckNames.ts): a taken name gets " (2)", " (3)"…
  const decksRef = useRef(decks);
  decksRef.current = decks;

  const createDeck = useCallback((leader: Card, format: DeckFormat = 'tournament') => {
    const now = new Date().toISOString();
    const deck: Deck = { id: newId(), name: uniqueDeckName(decksRef.current, leader.name), leaderId: leader.id, cards: {}, createdAt: now, updatedAt: now };
    if (format === 'casual') deck.format = 'casual';
    decksRef.current = [deck, ...decksRef.current];
    setDecks((ds) => [deck, ...ds]);
    return deck;
  }, []);

  const importDeck = useCallback<StoreValue['importDeck']>((name, leaderId, cards, format = 'tournament') => {
    const now = new Date().toISOString();
    const deck: Deck = { id: newId(), name: uniqueDeckName(decksRef.current, name), leaderId, cards: { ...cards }, createdAt: now, updatedAt: now };
    if (format === 'casual') deck.format = 'casual';
    decksRef.current = [deck, ...decksRef.current];
    setDecks((ds) => [deck, ...ds]);
    return deck;
  }, []);

  const updateDeck = useCallback<StoreValue['updateDeck']>((id, change) => {
    setDecks((ds) => ds.map((d) => (d.id === id ? touch(d, change) : d)));
  }, []);

  const setDeckArt = useCallback<StoreValue['setDeckArt']>((deckId, cardId, printingId) => {
    setDecks((ds) =>
      ds.map((d) => (d.id === deckId ? touch(d, { art: withArt(d.art, cardId, printingId), artCopies: withoutArtCopies(d.artCopies, cardId) }) : d)),
    );
  }, []);

  const stepDeckArt = useCallback<StoreValue['stepDeckArt']>((deckId, card, printingId, delta) => {
    setDecks((ds) =>
      ds.map((d) => {
        if (d.id !== deckId) return d;
        const count = d.leaderId === card.id ? 1 : d.cards[card.id] ?? 0;
        return touch(d, { artCopies: steppedArtCopies(d, card, count, printingId, delta) });
      }),
    );
  }, []);

  const deleteDeck = useCallback((id: string) => setDecks((ds) => ds.filter((d) => d.id !== id)), []);

  const addToDeck = useCallback<StoreValue['addToDeck']>(
    (deckId, card, copies = 1) => {
      const deck = decks.find((d) => d.id === deckId);
      if (!deck) return 'Deck not found.';
      const leader = deck.leaderId ? data.cardsById.get(deck.leaderId) ?? null : null;
      const violation = additionViolation(card, deck.cards, leader);
      if (violation) return describeViolation(violation);
      const banned = banRefusal(deckFormat(deck), card.id, deck.leaderId, Object.keys(deck.cards));
      if (banned) return describeRefusal(banned, (id) => data.cardsById.get(id)?.name);
      const n = addableCopies(card, deck.cards, leader, copies);
      if (n <= 0) return null;
      setDecks((ds) =>
        ds.map((d) => (d.id === deckId ? touch(d, { cards: { ...d.cards, [card.id]: (d.cards[card.id] ?? 0) + n } }) : d)),
      );
      return null;
    },
    [decks, data.cardsById],
  );

  const removeFromDeck = useCallback((deckId: string, cardId: string, copies = 1) => {
    setDecks((ds) =>
      ds.map((d) => {
        if (d.id !== deckId || !d.cards[cardId] || copies <= 0) return d;
        const cards = { ...d.cards, [cardId]: d.cards[cardId] - copies };
        if (cards[cardId] <= 0) delete cards[cardId];
        return touch(d, { cards });
      }),
    );
  }, []);

  const logGame = useCallback<StoreValue['logGame']>((game) => {
    const logged = normalizeGame({ ...game, id: newId(), loggedAt: new Date().toISOString() });
    setGames((gs) => sortGames([logged, ...gs]));
  }, []);

  const deleteGame = useCallback((id: string) => setGames((gs) => gs.filter((g) => g.id !== id)), []);

  const value = useMemo<StoreValue>(
    () => ({
      ...data,
      owned,
      ownedTotals: totalsByCard(owned),
      ownedByPrinting: totalsByPrinting(owned),
      setOwnedQuantity: (cardId, quantity, printing) => setOwned((o) => setOwnedQuantity(o, cardId, quantity, printing)),
      addOwnedCopies: (cardId, delta, printing) => setOwned((o) => addOwnedCopies(o, cardId, delta, printing)),
      replaceCollection: setOwned,
      editCollection: (change) => setOwned(change),
      binderArt,
      setBinderArt: (cardId, printing) => setBinderArtMap((art) => withBinderArt(art, cardId, printing)),
      replaceBinderArt: setBinderArtMap,
      decks,
      createDeck,
      importDeck,
      updateDeck,
      setDeckArt,
      stepDeckArt,
      deleteDeck,
      addToDeck,
      removeFromDeck,
      replaceDecks: setDecks,
      games,
      logGame,
      deleteGame,
      replaceGames: (gs) => setGames(sortGames(gs)),
      recovered,
      dismissRecovered: (key) => setRecovered((rs) => rs.filter((r) => r.key !== key)),
      theme,
      setTheme,
      marketplace,
      setMarketplace,
      quickBuyOnlyMissing,
      setQuickBuyOnlyMissing,
      sync,
    }),
    [data, owned, binderArt, decks, games, recovered, theme, marketplace, quickBuyOnlyMissing, sync, createDeck, importDeck, updateDeck, setDeckArt, stepDeckArt, deleteDeck, addToDeck, removeFromDeck, logGame, deleteGame],
  );

  return <StoreContext.Provider value={value}>{children}</StoreContext.Provider>;
}

export function useStore(): StoreValue {
  const store = useContext(StoreContext);
  if (!store) throw new Error('useStore must be used inside StoreProvider');
  return store;
}
