import { useMemo, useRef, useState } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { Icon } from '../components/Icon';
import { cardTrail, usePageKeys } from '../components/Shortcuts';
import { adjacentCard, copyDelta } from '../lib/shortcuts';
import { CardImage, Chip, ColorDots, Empty, PageHeader, Stepper } from '../components/ui';
import { printingOfEntry, printingSplits, quantitiesByPrinting, quantityOf, splitSummary } from '../lib/collection';
import { rawQuantityOf } from '../lib/grading';
import { GradedCopies } from './GradedCopies';
import { printingLabel, printingsOf, printingTitle } from '../lib/printings';
import { MARKETPLACES, productUrl } from '../lib/quickBuy';
import { appearances, leaderStats, percent, sortByPlayRate, winRate } from '../lib/playRates';
import { RARITY_LABELS } from '../lib/search';
import { useStore } from '../state/Store';
import { PriceLines, PrintingCaption } from './ArtPicker';
import { CREDITS } from '../lib/legal';
import { PriceChart } from '../components/PriceChart';
import { formatPercent, printingHistory } from '../lib/priceHistory';
import { formatPrice } from '../lib/prices';
import { usePriceHistory } from '../state/usePriceHistory';
import { Credit } from './LegalPages';

/** Days the card page's price chart covers. */
const CARD_CHART_DAYS = 90;

/**
 * The shown art's lowest price over the last 90 days on the marketplace
 * picked in Settings (TCGplayer when Cardmarket has none). Same as the iOS
 * app's `CardPriceHistoryView`.
 */
function CardPriceHistory({ printing }: { printing: string }) {
  const { marketplace } = useStore();
  const file = usePriceHistory();
  const history = useMemo(() => (file ? printingHistory(file, printing, marketplace, CARD_CHART_DAYS) : null), [file, printing, marketplace]);
  if (!history) return null;
  const priced = history.points.filter((p) => p.value !== null);
  if (priced.length < 2) return null;
  const from = priced[0];
  const to = priced[priced.length - 1];
  const change = to.value! - from.value!;
  return (
    <div className="card-price-history">
      <p className="small muted">
        Since {from.date}: {formatPrice(from.value!, history.currency)} → {formatPrice(to.value!, history.currency)}
        {change !== 0 && ` (${formatPercent((change / from.value!) * 100)})`}
        {history.market !== marketplace && ' · TCGplayer'}
      </p>
      <PriceChart points={history.points} currency={history.currency} label="Lowest price" height={100} />
    </div>
  );
}

export function BackButton() {
  const navigate = useNavigate();
  return (
    <button type="button" className="btn ghost back" onClick={() => navigate(-1)} aria-label="Back">
      <Icon name="back" />
    </button>
  );
}

/** "62% · Tourn. 70% · Sim 55%": overall rate plus the tournament / OPTCGSim split. */
function RateSplit({ rate, tournament, sim, suffix }: { rate: number; tournament: number | null; sim: number | null; suffix?: string }) {
  return (
    <span className="muted small rate-split">
      <strong>{percent(rate)}</strong>
      {suffix && ` ${suffix}`}
      {tournament !== null && ` · Tourn. ${percent(tournament)}`}
      {sim !== null && ` · Sim ${percent(sim)}`}
    </span>
  );
}

export function CardPage() {
  const { id = '' } = useParams();
  const { cardsById, catalog, owned, setOwnedQuantity, playRates, prices, marketplace } = useStore();
  const card = cardsById.get(id);
  // The Collection page opens a card on the printing of the row that was tapped.
  const linkedPrinting = (useLocation().state as { printing?: string } | null)?.printing;
  // Which printing the big image shows; reset when navigating to another card.
  const [shown, setShown] = useState<{ cardId: string; printing: string } | null>(null);
  // Keyboard: ← / → step through the list the card was opened from, + / − add or remove a copy of the art shown.
  const navigate = useNavigate();
  const stepCopies = useRef<((delta: 1 | -1) => void) | null>(null);
  usePageKeys((e) => {
    if (e.key === 'ArrowLeft' || e.key === 'ArrowRight') {
      const next = adjacentCard(cardTrail(), id, e.key === 'ArrowRight' ? 1 : -1);
      if (!next) return false;
      navigate(`/card/${next}`, { replace: true });
      return true;
    }
    const delta = copyDelta(e.key);
    if (delta === null || !stepCopies.current) return false;
    stepCopies.current(delta);
    return true;
  });
  if (!card) {
    return (
      <div className="page">
        <PageHeader title="Card" back={<BackButton />} />
        <Empty title="Card not found">{id} isn't in the catalog.</Empty>
      </div>
    );
  }
  const set = catalog.sets.find((s) => s.code === card.set);
  const printings = printingsOf(card);
  const shownPrinting =
    shown?.cardId === card.id ? shown.printing : linkedPrinting && printings.includes(linkedPrinting) ? linkedPrinting : card.id;
  const total = quantityOf(owned, card.id);
  // Copies per printing: the collection panel edits the printing being shown.
  const byPrinting = quantitiesByPrinting(owned, card.id);
  const split = printingSplits(owned).get(card.id);
  // The stepper edits raw copies; graded copies (slabs) have their own list.
  const shownCopies = rawQuantityOf(owned, card.id, shownPrinting);
  const hasGraded = owned.some((o) => o.grading && o.cardId === card.id);
  // The best slab of the printing shown, as a badge on the big image.
  const bestGrading = owned
    .filter((o) => o.grading && o.cardId === card.id && printingOfEntry(o) === shownPrinting)
    .map((o) => o.grading!)
    .sort((a, b) => b.grade - a.grade || Number(!!b.blackLabel) - Number(!!a.blackLabel))[0];
  const showPrinting = (printing: string) => setShown({ cardId: card.id, printing });
  stepCopies.current = (delta) => setOwnedQuantity(card.id, Math.max(0, shownCopies + delta), shownPrinting);
  // Leaders: show how many sampled decklists use it; others: the Leaders that play it most.
  // All appearances (incl. leader-only events) vs. full decklists (card play rates only).
  const leaderAll = playRates.leaders[card.id];
  const leaderSample = leaderStats(playRates, card.id);
  const leaderWinRate = leaderAll ? winRate(leaderAll) : null;
  // For a Leader: the cards its sampled decklists run most.
  const topCards = leaderSample
    ? sortByPlayRate(playRates, Object.keys(leaderSample.cards), card.id)
        .slice(0, 8)
        .flatMap((cid) => {
          const c = cardsById.get(cid);
          return c ? [{ card: c, rate: leaderSample.cards[cid] }] : [];
        })
    : [];
  const isLeader = card.category === 'Leader';
  const playedWith = Object.entries(playRates.leaders)
    .map(([leaderId, stats]) => ({ leaderId, stats, rate: stats.cards[card.id]?.rate ?? 0, decks: stats.decks }))
    .filter((x) => x.rate > 0 && x.decks >= 5)
    .sort((a, b) => b.rate - a.rate)
    .slice(0, 5);

  const stats: Array<[string, string | number | null]> = [
    ['Category', card.category],
    ['Colors', card.colors.join(' / ')],
    [card.category === 'Leader' ? 'Life' : 'Cost', card.category === 'Leader' ? card.life : card.cost],
    ['Power', card.power],
    ['Counter', card.counter !== null ? `+${card.counter}` : null],
    ['Attribute', card.attribute],
    ['Rarity', RARITY_LABELS[card.rarity] ?? card.rarity],
    ['Set', set ? `${set.code} · ${set.name}` : card.set],
  ];

  return (
    <div className="page">
      <PageHeader title={card.name} back={<BackButton />} />
      <div className="detail">
        <div className="detail-art">
          <CardImage card={card} size="lg" printing={shownPrinting} grading={bestGrading} />
          {printings.length > 1 && <p className="muted small detail-art-label">{printingTitle(shownPrinting, card)} · {shownPrinting}</p>}
          <p className="detail-art-label detail-prices"><PriceLines printing={shownPrinting} /></p>
          <CardPriceHistory printing={shownPrinting} />
        </div>
        <div className="detail-info">
          <p className="detail-sub">
            <ColorDots colors={card.colors} /> {card.id}
            {card.traits.length > 0 && <> · {card.traits.join(' / ')}</>}
          </p>

          <section className="panel">
            <h2>In your collection · {total}</h2>
            {printings.length > 1 && (
              <>
                {split && <p className="split-total">{splitSummary(split)}</p>}
                <div className="chips" role="group" aria-label="Printing to edit">
                  {printings.map((printing) => (
                    <Chip key={printing} active={printing === shownPrinting} onClick={() => showPrinting(printing)}>
                      {printingLabel(printing, card)}
                      {(byPrinting.get(printing) ?? 0) > 0 && <span className="badge">{byPrinting.get(printing)}</span>}
                    </Chip>
                  ))}
                </div>
              </>
            )}
            <div className="buy-row">
              <a
                className="btn primary small"
                href={productUrl(marketplace, shownPrinting, prices.links)}
                target="_blank"
                rel="noopener noreferrer"
                title={`Open ${printings.length > 1 ? `the ${printingLabel(shownPrinting, card)} art` : 'this card'} on ${MARKETPLACES[marketplace].name}. Pick the marketplace in Settings.`}
              >
                <Icon name="cart" size={18} />
                Buy on {MARKETPLACES[marketplace].name}
              </a>
            </div>
            <div className="row">
              <span>
                {printings.length > 1 ? `${printingLabel(shownPrinting, card)} ${hasGraded ? 'raw copies' : 'copies'}` : hasGraded ? 'Raw copies' : 'Copies'}
              </span>
              <Stepper
                label={printings.length > 1 ? `${printingLabel(shownPrinting, card)} copy` : 'copy'}
                value={shownCopies}
                onDecrement={() => setOwnedQuantity(card.id, shownCopies - 1, shownPrinting)}
                onIncrement={() => setOwnedQuantity(card.id, shownCopies + 1, shownPrinting)}
              />
            </div>
            <GradedCopies card={card} printing={shownPrinting} />
          </section>

          <section className="panel">
            <dl className="stats">
              {stats
                .filter(([, v]) => v !== null && v !== '')
                .map(([k, v]) => (
                  <div key={k}>
                    <dt>{k}</dt>
                    <dd>{v}</dd>
                  </div>
                ))}
            </dl>
          </section>

          {card.effect && (
            <section className="panel">
              <h2>Effect</h2>
              <p className="effect">{card.effect}</p>
              {card.trigger && (
                <>
                  <h2>Trigger</h2>
                  <p className="effect">{card.trigger}</p>
                </>
              )}
            </section>
          )}

          {isLeader && (
            <section className="panel">
              <h2>Play rates</h2>
              {leaderAll && appearances(playRates, card.id) > 0 && (
                <p className="muted">
                  Played {appearances(playRates, card.id)} times: {leaderAll.tournamentEntries ?? leaderAll.tournamentDecks} tournament ·{' '}
                  {leaderAll.simEntries ?? leaderAll.simDecks} OPTCGSim
                  {leaderWinRate !== null && <> · {percent(leaderWinRate)} game win rate</>} ({playRates.from} – {playRates.to})
                </p>
              )}
              {leaderSample ? (
                <>
                  <p className="muted">
                    Card play rates from {leaderSample.decks} full decklists: {leaderSample.tournamentDecks} tournament ·{' '}
                    {leaderSample.simDecks} OPTCGSim
                  </p>
                  <h2>Most-played cards</h2>
                  {topCards.map(({ card: c, rate }) => (
                    <div className="row" key={c.id}>
                      <Link to={`/card/${c.id}`}>{c.name}</Link>
                      <RateSplit rate={rate.rate} tournament={rate.tournamentRate} sim={rate.simRate} />
                    </div>
                  ))}
                </>
              ) : (
                <p className="muted">
                  {!playRates.from
                    ? 'Play-rate data is not available.'
                    : leaderAll
                      ? 'No full decklists for this Leader yet (only events that publish Leaders), so there are no card play rates.'
                      : `No tournament or OPTCGSim decklists for this Leader between ${playRates.from} and ${playRates.to}.`}
                </p>
              )}
            </section>
          )}

          {!isLeader && playedWith.length > 0 && (
            <section className="panel">
              <h2>Most played with</h2>
              {playedWith.map((x) => {
                const leader = cardsById.get(x.leaderId);
                const rate = x.stats.cards[card.id];
                return (
                  <div className="row" key={x.leaderId}>
                    <Link to={`/card/${x.leaderId}`}>{leader?.name ?? x.leaderId}</Link>
                    <RateSplit rate={rate.rate} tournament={rate.tournamentRate} sim={rate.simRate} suffix={`of ${x.decks} lists`} />
                  </div>
                );
              })}
            </section>
          )}

          {printings.length > 1 && (
            <section className="panel">
              <h2>Alternate arts · {printings.length - 1}</h2>
              <p className="muted small">Tap one to see it bigger and edit how many copies of it you own. Pick the art a deck uses in the deck builder.</p>
              <div className="art-grid" role="radiogroup" aria-label={`Printings of ${card.name}`}>
                {printings.map((printing) => (
                  <button
                    key={printing}
                    type="button"
                    role="radio"
                    aria-checked={printing === shownPrinting}
                    className={`art-option${printing === shownPrinting ? ' selected' : ''}`}
                    onClick={() => {
                      showPrinting(printing);
                      // On phones the big image is above the fold: bring it into view.
                      if (!window.matchMedia('(min-width: 900px)').matches) {
                        document.querySelector('.detail-art')?.scrollIntoView({ behavior: 'smooth', block: 'center' });
                      }
                    }}
                  >
                    <CardImage card={card} printing={printing} size="md" />
                    <PrintingCaption card={card} printing={printing} />
                    {(byPrinting.get(printing) ?? 0) > 0 && <span className="small owned-note">Owned {byPrinting.get(printing)}</span>}
                  </button>
                ))}
              </div>
            </section>
          )}

          {card.products.length > 0 && (
            <section className="panel">
              <p className="muted">Released in: {card.products.join(', ')}</p>
            </section>
          )}
          <Credit>{CREDITS.catalog}</Credit>
          <Credit>{marketplace === 'cardmarket' && prices.cardmarket ? CREDITS.pricesCardmarket : CREDITS.pricesTcgplayer}</Credit>
          <Credit>{CREDITS.playRates}</Credit>
        </div>
      </div>
    </div>
  );
}
