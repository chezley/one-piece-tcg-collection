import { useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { CardImage, Chip, COLOR_SWATCH, Empty, Modal, PageHeader } from '../components/ui';
import {
  countdownLabel,
  filterSpoilerCards,
  revealLabel,
  spoilerAsCard,
  todayISO,
  upcomingSets,
  type SpoilerCard,
  type SpoilerImage,
  type SpoilerSet,
} from '../lib/spoilers';
import { COLORS } from '../lib/types';
import { useStore } from '../state/Store';
import { BackButton } from './CardPage';

function formatDate(day: string): string {
  const d = new Date(`${day}T12:00:00Z`);
  return Number.isNaN(d.getTime()) ? day : d.toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' });
}

/**
 * Product art, mirrored onto our own host at deploy time (Bandai's server
 * blocks its images on other sites); nothing is shown until it's mirrored.
 */
function SpoilerPicture({ image, alt, className }: { image: SpoilerImage | undefined; alt: string; className?: string }) {
  const { artIds } = useStore();
  const [failed, setFailed] = useState(false);
  if (!image || !artIds.has(image.id) || failed) return null;
  return <img className={className} src={`art/${image.id}.webp`} alt={alt} loading="lazy" onError={() => setFailed(true)} />;
}

/** The upcoming sets for the Browse banner and the Spoilers page. */
export function useUpcomingSets(): SpoilerSet[] {
  const { spoilers } = useStore();
  const today = todayISO();
  return useMemo(() => upcomingSets(spoilers.sets, today), [spoilers.sets, today]);
}

/** Browse's link to Spoilers, naming the next release. */
export function SpoilersBanner() {
  const sets = useUpcomingSets();
  const next = sets[0];
  if (!next) return null;
  return (
    <Link to="/spoilers" className="spoiler-banner">
      <span className="spoiler-banner-tag">Spoilers</span>
      <span className="list-text">
        <strong>
          Next: {next.code} {next.name}
        </strong>
        <span className="muted small">
          {countdownLabel(next.releaseDate, todayISO())} · {sets.length} upcoming {sets.length === 1 ? 'set' : 'sets'}
        </span>
      </span>
      <span className="mu-chevron" aria-hidden="true">
        ›
      </span>
    </Link>
  );
}

/** Spoilers: every set Bandai has announced, soonest first. */
export function SpoilersPage() {
  const sets = useUpcomingSets();
  const today = todayISO();
  return (
    <div className="page">
      <PageHeader title="Spoilers" back={<BackButton />} />
      {sets.length === 0 ? (
        <Empty title="No upcoming sets announced">The daily refresh adds new sets as soon as Bandai announces them.</Empty>
      ) : (
        <>
          <ul className="list">
            {sets.map((s) => (
              <li key={s.code}>
                <Link to={`/spoilers/${s.id}`} className="list-row">
                  <span className="list-main">
                    <span className="spoiler-thumb">
                      <SpoilerPicture image={s.images[0]} alt="" />
                    </span>
                    <span className="list-text">
                      <strong>
                        {s.code} · {s.name}
                      </strong>
                      <span className="muted small">
                        {s.kind} · {formatDate(s.releaseDate)}
                      </span>
                      <span className="muted small">{revealLabel(s)}</span>
                    </span>
                  </span>
                  <span className="spoiler-countdown">{countdownLabel(s.releaseDate, today)}</span>
                </Link>
              </li>
            ))}
          </ul>
          <p className="muted small">
            From Bandai's official product pages. Cards show up here as soon as Bandai's card list carries the set, usually shortly
            before release.
          </p>
        </>
      )}
    </div>
  );
}

/** One upcoming set: dates, contents, Bandai's highlights and art, and its revealed cards. */
export function SpoilerSetPage() {
  const { id } = useParams();
  const { spoilers } = useStore();
  const set = spoilers.sets.find((s) => s.id === id);
  const [query, setQuery] = useState('');
  const [color, setColor] = useState<string | null>(null);
  const [open, setOpen] = useState<SpoilerCard | null>(null);
  const cards = useMemo(() => (set ? filterSpoilerCards(set.cards, query, color) : []), [set, query, color]);

  if (!set) {
    return (
      <div className="page">
        <PageHeader title="Spoilers" back={<BackButton />} />
        <Empty title="Set not found">It may have been released: look for it in Browse.</Empty>
      </div>
    );
  }
  const today = todayISO();
  const facts: [string, string | null][] = [
    ['Release', `${formatDate(set.releaseDate)} (${countdownLabel(set.releaseDate, today).toLowerCase()})`],
    ['Pre-release', set.preReleaseDate ? formatDate(set.preReleaseDate) : null],
    ['Type', set.kind],
    ['Price', set.price],
    ['Contents', set.contents],
  ];

  return (
    <div className="page">
      <PageHeader title={`${set.code} ${set.name}`} back={<BackButton />} />
      <section className="panel">
        {set.description && <p className="spoiler-description">{set.description}</p>}
        <dl className="stats">
          {facts
            .filter(([, v]) => v)
            .map(([k, v]) => (
              <div key={k}>
                <dt>{k}</dt>
                <dd>{v}</dd>
              </div>
            ))}
        </dl>
        {set.highlights.length > 0 && (
          <ul className="spoiler-highlights">
            {set.highlights.map((h) => (
              <li key={h}>{h}</li>
            ))}
          </ul>
        )}
        <p className="muted small">
          <a href={set.url} target="_blank" rel="noreferrer">
            Official product page ↗
          </a>
        </p>
      </section>

      {set.images.length > 0 && (
        <div className="spoiler-gallery">
          {set.images.map((img) => (
            <SpoilerPicture key={img.id} image={img} alt={`${set.code} ${set.name}`} />
          ))}
        </div>
      )}

      <h2>Revealed cards</h2>
      {set.cards.length === 0 ? (
        <Empty title="No cards revealed yet">Cards appear here as soon as Bandai's card list carries {set.code}.</Empty>
      ) : (
        <>
          <div className="toolbar">
            <input
              className="search"
              type="search"
              placeholder="Name, number, trait or effect"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              aria-label="Search revealed cards"
            />
          </div>
          <div className="chips">
            {COLORS.map((c) => (
              <Chip key={c} tint={COLOR_SWATCH[c]} active={color === c} onClick={() => setColor(color === c ? null : c)}>
                {c}
              </Chip>
            ))}
          </div>
          <p className="muted count">{revealLabel(set)}</p>
          {cards.length === 0 ? (
            <Empty title="No cards match">Try a different search or color.</Empty>
          ) : (
            <div className="card-grid">
              {cards.map((c) => (
                <button key={c.id} type="button" className="grid-card spoiler-card" onClick={() => setOpen(c)}>
                  <CardImage card={spoilerAsCard(c, set)} />
                  <span className="grid-name">{c.name}</span>
                  <span className="grid-meta">
                    {c.id} · {c.rarity}
                  </span>
                </button>
              ))}
            </div>
          )}
        </>
      )}
      {open && <SpoilerCardModal card={open} set={set} onClose={() => setOpen(null)} />}
    </div>
  );
}

function SpoilerCardModal({ card, set, onClose }: { card: SpoilerCard; set: SpoilerSet; onClose: () => void }) {
  const stats: [string, string | number | null][] = [
    ['Number', card.id],
    ['Rarity', card.rarity],
    ['Category', card.category],
    ['Colors', card.colors.join(' / ')],
    [card.life !== null ? 'Life' : 'Cost', card.life ?? card.cost],
    ['Power', card.power],
    ['Counter', card.counter],
    ['Attribute', card.attribute],
    ['Types', card.traits.join(' / ')],
  ];
  return (
    <Modal title={card.name} onClose={onClose}>
      <div className="detail">
        <div className="detail-art">
          <CardImage card={spoilerAsCard(card, set)} size="lg" />
        </div>
        <div className="detail-info">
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
          {card.effect && (
            <>
              <h2>Effect</h2>
              <p className="effect">{card.effect}</p>
            </>
          )}
          {card.trigger && (
            <>
              <h2>Trigger</h2>
              <p className="effect">{card.trigger}</p>
            </>
          )}
        </div>
      </div>
    </Modal>
  );
}
