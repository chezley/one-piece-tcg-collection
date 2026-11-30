import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { Icon } from '../components/Icon';
import { CardImage, ColorDots, Empty, PageHeader, Stepper } from '../components/ui';
import { quantityOf } from '../lib/collection';
import { printingLabel, printingsOf } from '../lib/printings';
import { appearances, leaderStats, percent, sortByPlayRate, winRate } from '../lib/playRates';
import { RARITY_LABELS } from '../lib/search';
import { CONDITIONS } from '../lib/types';
import { useStore } from '../state/Store';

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
  const { cardsById, catalog, owned, addOwned, setOwnedQuantity, playRates } = useStore();
  const card = cardsById.get(id);
  // Which printing the big image shows; reset when navigating to another card.
  const [shown, setShown] = useState<{ cardId: string; printing: string } | null>(null);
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
  const shownPrinting = shown?.cardId === card.id ? shown.printing : card.id;
  const total = quantityOf(owned, card.id);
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
          <CardImage card={card} size="lg" printing={shownPrinting} />
          {printings.length > 1 && <p className="muted small detail-art-label">{printingLabel(shownPrinting)} · {shownPrinting}</p>}
        </div>
        <div className="detail-info">
          <p className="detail-sub">
            <ColorDots colors={card.colors} /> {card.id}
            {card.traits.length > 0 && <> · {card.traits.join(' / ')}</>}
          </p>

          <section className="panel">
            <h2>In your collection · {total}</h2>
            {CONDITIONS.map((condition) => {
              const q = quantityOf(owned, card.id, condition);
              return (
                <div className="row" key={condition}>
                  <span>{condition}</span>
                  <Stepper
                    label={`${condition} copy`}
                    value={q}
                    onDecrement={() => setOwnedQuantity(card.id, condition, q - 1)}
                    onIncrement={() => addOwned(card.id, condition)}
                  />
                </div>
              );
            })}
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
              <p className="muted small">Tap one to see it bigger. Pick the art a deck uses in the deck builder.</p>
              <div className="art-grid" role="radiogroup" aria-label={`Printings of ${card.name}`}>
                {printings.map((printing) => (
                  <button
                    key={printing}
                    type="button"
                    role="radio"
                    aria-checked={printing === shownPrinting}
                    className={`art-option${printing === shownPrinting ? ' selected' : ''}`}
                    onClick={() => {
                      setShown({ cardId: card.id, printing });
                      // On phones the big image is above the fold: bring it into view.
                      if (!window.matchMedia('(min-width: 900px)').matches) {
                        document.querySelector('.detail-art')?.scrollIntoView({ behavior: 'smooth', block: 'center' });
                      }
                    }}
                  >
                    <CardImage card={card} printing={printing} size="md" />
                    <span className="small">{printingLabel(printing)}</span>
                    <span className="faint small">{printing}</span>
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
        </div>
      </div>
    </div>
  );
}
