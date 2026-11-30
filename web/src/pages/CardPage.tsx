import { Link, useNavigate, useParams } from 'react-router-dom';
import { Icon } from '../components/Icon';
import { CardImage, ColorDots, Empty, PageHeader, Stepper } from '../components/ui';
import { quantityOf } from '../lib/collection';
import { percent } from '../lib/playRates';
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

export function CardPage() {
  const { id = '' } = useParams();
  const { cardsById, catalog, owned, addOwned, setOwnedQuantity, playRates } = useStore();
  const card = cardsById.get(id);
  if (!card) {
    return (
      <div className="page">
        <PageHeader title="Card" back={<BackButton />} />
        <Empty title="Card not found">{id} isn't in the catalog.</Empty>
      </div>
    );
  }
  const set = catalog.sets.find((s) => s.code === card.set);
  const total = quantityOf(owned, card.id);
  // Leaders: show how many sampled decklists use it; others: the Leaders that play it most.
  const leaderSample = playRates.leaders[card.id];
  const playedWith = Object.entries(playRates.leaders)
    .map(([leaderId, stats]) => ({ leaderId, rate: stats.cards[card.id]?.rate ?? 0, decks: stats.decks }))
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
          <CardImage card={card} size="lg" />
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

          {(leaderSample || playedWith.length > 0) && (
            <section className="panel">
              <h2>Play rates</h2>
              {leaderSample ? (
                <p className="muted">
                  {leaderSample.decks} sampled decklists with this Leader ({playRates.from} – {playRates.to}).
                </p>
              ) : (
                playedWith.map((x) => {
                  const leader = cardsById.get(x.leaderId);
                  return (
                    <div className="row" key={x.leaderId}>
                      <Link to={`/card/${x.leaderId}`}>{leader?.name ?? x.leaderId}</Link>
                      <span className="muted">
                        {percent(x.rate)} of {x.decks} lists
                      </span>
                    </div>
                  );
                })
              )}
            </section>
          )}

          {(card.variants.length > 0 || card.products.length > 0) && (
            <section className="panel">
              {card.variants.length > 0 && <p className="muted">Parallel printings: {card.variants.join(', ')}</p>}
              {card.products.length > 0 && <p className="muted">Released in: {card.products.join(', ')}</p>}
            </section>
          )}
        </div>
      </div>
    </div>
  );
}
