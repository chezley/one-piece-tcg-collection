import { useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { CardImage, Chip, COLOR_SWATCH, ColorDots, Empty, Modal, PageHeader } from '../components/ui';
import {
  setLinks,
  sourceName,
  cardList,
  countdownLabel,
  filterCardList,
  filterColors,
  revealLabel,
  spoilerAsCard,
  todayISO,
  upcomingSets,
  type SpoilerEntry,
  type SpoilerImage,
  type SpoilerSet,
} from '../lib/spoilers';
import { useStore } from '../state/Store';
import { BackButton } from './CardPage';
import { CREDITS } from '../lib/legal';
import { Credit } from './LegalPages';

function formatDate(day: string): string {
  const d = new Date(`${day}T12:00:00Z`);
  return Number.isNaN(d.getTime()) ? day : d.toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' });
}

/**
 * Product art, mirrored onto our own host at deploy time (Bandai's server
 * blocks its images on other sites); nothing is shown until it's mirrored.
 */
function SpoilerPicture({ image, alt, className }: { image: SpoilerImage | null | undefined; alt: string; className?: string }) {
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
                      <span className="muted small">
                        {revealLabel(s)}
                        {s.revealURL ? " · Bandai's reveal site is open" : ''}
                      </span>
                    </span>
                  </span>
                  <span className="spoiler-countdown">{countdownLabel(s.releaseDate, today)}</span>
                </Link>
              </li>
            ))}
          </ul>
          <p className="muted small">
            From Bandai's official site, plus unofficial spoilers tracked by Card Kaizoku and OPTCG.GG (marked "via Card Kaizoku" or
            "via OPTCG.GG"). Each set links to
            Bandai's reveal site and card list as soon as they open.
          </p>
          <Credit>{CREDITS.spoilers}</Credit>
        </>
      )}
    </div>
  );
}

type CardListView = 'list' | 'grid';

/** One upcoming set: dates, contents, Bandai's highlights, art and links, and its card list. */
export function SpoilerSetPage() {
  const { id } = useParams();
  const { spoilers } = useStore();
  const set = spoilers.sets.find((s) => s.id === id);
  const [query, setQuery] = useState('');
  const [color, setColor] = useState<string | null>(null);
  const [view, setView] = useState<CardListView>('list');
  const [open, setOpen] = useState<SpoilerEntry | null>(null);
  const entries = useMemo(() => (set ? cardList(set) : []), [set]);
  const shown = useMemo(() => filterCardList(entries, query, color), [entries, query, color]);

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
        <div className="button-row">
          {setLinks(set).map((l, i) => (
            <a key={l.url} className={`btn small${i === 0 ? ' primary' : ''}`} href={l.url} target="_blank" rel="noreferrer">
              {l.label} ↗
            </a>
          ))}
        </div>
        {!set.revealURL && <p className="muted small">Bandai hasn't opened a reveal site for {set.code} yet; it's linked here once it does.</p>}
      </section>

      {set.images.length > 0 && (
        <div className="spoiler-gallery">
          {set.images.map((img) => (
            <SpoilerPicture key={img.id} image={img} alt={`${set.code} ${set.name}`} />
          ))}
        </div>
      )}

      <h2>Card list</h2>
      {entries.length === 0 ? (
        <Empty title="No cards revealed yet">
          Cards appear here as soon as Bandai shows them on its reveal site or card list for {set.code}.
        </Empty>
      ) : (
        <>
          <div className="toolbar">
            <input
              className="search"
              type="search"
              placeholder="Name, number, trait or effect"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              aria-label="Search the card list"
            />
          </div>
          <div className="chips">
            <Chip active={view === 'list'} onClick={() => setView('list')}>
              List
            </Chip>
            <Chip active={view === 'grid'} onClick={() => setView('grid')}>
              Grid
            </Chip>
            <span className="chip-sep" aria-hidden="true" />
            {filterColors(set).map((c) => (
              <Chip key={c} tint={COLOR_SWATCH[c]} active={color === c} onClick={() => setColor(color === c ? null : c)}>
                {c}
              </Chip>
            ))}
          </div>
          <p className="muted count">{revealLabel(set)}</p>
          {shown.length === 0 ? (
            <Empty title="No cards match">Try a different search or color.</Empty>
          ) : view === 'list' ? (
            <ul className="list">
              {shown.map((e) => (
                <li key={e.id}>
                  <button type="button" className="list-row list-button" onClick={() => setOpen(e)}>
                    <span className="list-main">
                      <EntryArt entry={e} set={set} size="sm" />
                      <span className="list-text">
                        <strong>{e.name}</strong>
                        <span className="muted small">{entrySummary(e)}</span>
                      </span>
                    </span>
                    {e.card && <ColorDots colors={e.card.colors} />}
                  </button>
                </li>
              ))}
            </ul>
          ) : (
            <div className="card-grid">
              {shown.map((e) => (
                <button key={e.id} type="button" className="grid-card spoiler-card" onClick={() => setOpen(e)}>
                  <EntryArt entry={e} set={set} size="md" />
                  <span className="grid-name">{e.name}</span>
                  <span className="grid-meta">
                    {e.id}
                    {e.card ? ` · ${e.card.rarity}` : ''}
                  </span>
                </button>
              ))}
            </div>
          )}
        </>
      )}
      {open && <SpoilerCardModal entry={open} set={set} onClose={() => setOpen(null)} />}
    </div>
  );
}

/** "OP19-001 · L · Leader · Life 5 · 5000" for full cards, the number and Bandai's caption for reveal-only ones. */
function entrySummary(e: SpoilerEntry): string {
  const c = e.card;
  if (!c) return [e.id, e.reveal?.caption ?? 'On the reveal site'].join(' · ');
  const source = sourceName(c);
  return [e.id, c.rarity, c.category, c.life !== null ? `Life ${c.life}` : c.cost !== null ? `Cost ${c.cost}` : null, c.power, source && `via ${source}`]
    .filter((x) => x !== null && x !== '')
    .join(' · ');
}

/** Card art: the card list's art for full cards, the reveal site's art otherwise. */
function EntryArt({ entry, set, size }: { entry: SpoilerEntry; set: SpoilerSet; size: 'sm' | 'md' | 'lg' }) {
  const { artIds } = useStore();
  if (entry.card && (artIds.has(entry.card.id) || !entry.reveal?.image)) return <CardImage card={spoilerAsCard(entry.card, set)} size={size} />;
  const image = entry.reveal?.image;
  return (
    <div className={`card-img card-img-${size} spoiler-reveal-art`}>
      {image && artIds.has(image.id) ? (
        <img src={`art/${image.id}.webp`} alt={entry.name} loading="lazy" />
      ) : (
        <div className="card-tile" role="img" aria-label={entry.name}>
          <span />
          {size !== 'sm' && <span className="tile-name">{entry.name}</span>}
          <span />
        </div>
      )}
    </div>
  );
}

function SpoilerCardModal({ entry, set, onClose }: { entry: SpoilerEntry; set: SpoilerSet; onClose: () => void }) {
  const card = entry.card;
  const stats: [string, string | number | null][] = card
    ? [
        ['Number', card.id],
        ['Rarity', card.rarity],
        ['Category', card.category],
        ['Colors', card.colors.join(' / ')],
        [card.life !== null ? 'Life' : 'Cost', card.life ?? card.cost],
        ['Power', card.power],
        ['Counter', card.counter],
        ['Attribute', card.attribute],
        ['Types', card.traits.join(' / ')],
      ]
    : [['Number', entry.id]];
  return (
    <Modal title={entry.name} onClose={onClose} wide>
      <div className="detail">
        <div className="detail-art">
          <EntryArt entry={entry} set={set} size="lg" />
        </div>
        <div className="detail-info">
          {entry.reveal?.caption && <p className="spoiler-description">{entry.reveal.caption}</p>}
          <dl className="stats">
            {stats
              .filter(([, v]) => v !== null && v !== '')
              .map(([k, v]) => (
                // Types can be long ("Fish-Man / East Blue / Arlong Pirates"): give it a full row so it reads in one line.
                <div key={k} className={k === 'Types' ? 'stat-wide' : undefined}>
                  <dt>{k}</dt>
                  <dd>{v}</dd>
                </div>
              ))}
          </dl>
          {card?.effect && (
            <>
              <h2>Effect</h2>
              <p className="effect">{card.effect}</p>
            </>
          )}
          {card?.trigger && (
            <>
              <h2>Trigger</h2>
              <p className="effect">{card.trigger}</p>
            </>
          )}
          {!card && <p className="muted small">Full card text comes once Bandai adds {set.code} to its card list.</p>}
          {card?.source && (
            <p className="muted small">
              Unofficial spoiler from {sourceName(card)}, mostly from Bandai's Japanese reveals; details can change before release.{' '}
              {card.sourceURL && (
                <a href={card.sourceURL} target="_blank" rel="noreferrer">
                  See it on {sourceName(card)} ↗
                </a>
              )}
            </p>
          )}
          {entry.reveal && set.revealURL && (
            <p className="small">
              <a href={set.revealURL} target="_blank" rel="noreferrer">
                See it on Bandai's reveal site ↗
              </a>
            </p>
          )}
        </div>
      </div>
    </Modal>
  );
}
