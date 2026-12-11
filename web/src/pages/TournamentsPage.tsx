import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { CardImage, Chip, ColorDots, Empty, PageHeader, useIncremental } from '../components/ui';
import { DECK_FORMAT_NAMES, DECK_FORMATS, importRefusal } from '../lib/banList';
import { totalCards } from '../lib/deckRules';
import {
  buildDeckImport,
  currentFormat,
  eventsInFormat,
  filterEvents,
  flagEmoji,
  GROUPS,
  importedDeckName,
  kindLabel,
  sourceName,
  listCount,
  placeLabel,
  recordLabel,
  winnerOf,
  type TournamentEvent,
  type TournamentGroup,
  type TournamentStanding,
} from '../lib/tournaments';
import type { Card, DeckFormat } from '../lib/types';
import { useStore } from '../state/Store';
import { BackButton } from './CardPage';
import { CREDITS } from '../lib/legal';
import { Credit } from './LegalPages';

function formatDate(day: string): string {
  const d = new Date(`${day}T12:00:00Z`);
  return Number.isNaN(d.getTime()) ? day : d.toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' });
}

/** "Tournaments" tab: recent official Bandai events, ChinoizeCups, big online events and community events. */
export function TournamentsPage() {
  const { tournaments, cardsById } = useStore();
  const [params, setParams] = useSearchParams();
  const query = params.get('q') ?? '';
  const group = (GROUPS.some((g) => g.id === params.get('group')) ? params.get('group') : 'all') as TournamentGroup;
  const setFilter = (change: { q?: string; group?: TournamentGroup }) => {
    const next = { q: query, group, ...change };
    const p = new URLSearchParams();
    if (next.q) p.set('q', next.q);
    if (next.group !== 'all') p.set('group', next.group);
    setParams(p, { replace: true });
  };
  const format = useMemo(() => currentFormat(tournaments.events), [tournaments.events]);
  const formatEvents = useMemo(() => eventsInFormat(tournaments.events, format), [tournaments.events, format]);
  const events = useMemo(
    () => filterEvents(formatEvents, group, query, (id) => cardsById.get(id)?.name),
    [formatEvents, group, query, cardsById],
  );
  const { visible, more, sentinel } = useIncremental(events, 40);

  return (
    <div className="page">
      <PageHeader title="Tournaments" />
      <div className="toolbar sticky">
        <input
          className="search"
          type="search"
          placeholder="Event, country, player or Leader"
          value={query}
          onChange={(e) => setFilter({ q: e.target.value })}
          aria-label="Search tournaments"
        />
      </div>
      <div className="chips" role="group" aria-label="Event type">
        {GROUPS.map((g) => (
          <Chip key={g.id} active={group === g.id} onClick={() => setFilter({ group: g.id })}>
            {g.label}
          </Chip>
        ))}
      </div>
      {formatEvents.length === 0 ? (
        <Empty title="No tournament results yet">The daily refresh adds official Bandai events and ChinoizeCups.</Empty>
      ) : events.length === 0 ? (
        <Empty title="No matching tournaments">Try another search or event type.</Empty>
      ) : (
        <>
          <ul className="list">
            {visible.map((e) => (
              <li key={e.id}>
                <EventRow event={e} cardsById={cardsById} />
              </li>
            ))}
          </ul>
          {more && <div ref={sentinel} className="sentinel" />}
          <p className="muted small">
            {format ? `Only events played in the current format (${format}) are shown. ` : ''}Results from Limitless TCG, OPTCG.GG and Bandai TCG+: official events (Japan's included), store-run Regionals and
            community events with the top players' decklists; ChinoizeCups often publish only each player's Leader. Open an event to see its decklists and import
            one into your decks.
          </p>
          <Credit>{CREDITS.tournaments}</Credit>
        </>
      )}
    </div>
  );
}

function EventRow({ event, cardsById }: { event: TournamentEvent; cardsById: Map<string, Card> }) {
  const winner = winnerOf(event);
  const leader = winner ? cardsById.get(winner.leader) : undefined;
  const lists = listCount(event);
  return (
    <Link to={`/tournaments/${event.id}`} className="list-row">
      <span className="list-main">
        {leader ? <CardImage card={leader} size="sm" /> : <span className="card-img card-img-sm" />}
        <span className="list-text">
          <strong>
            {flagEmoji(event.country)} {event.name}
          </strong>
          <span className="muted small">
            {formatDate(event.date)} · {kindLabel(event.kind)}
            {event.format ? ` · ${event.format}` : ''}
            {event.players ? ` · ${event.players} players` : ''}
          </span>
          {winner && (
            <span className="muted small">
              🏆 {winner.player} · {leader?.name ?? winner.leader}
            </span>
          )}
        </span>
      </span>
      <span className="muted small tourney-lists">{lists > 0 ? `${lists} lists` : 'Leaders only'}</span>
    </Link>
  );
}

/** One event's top placings; each published decklist can be opened and imported into Decks. */
export function TournamentPage() {
  const { id } = useParams();
  const { tournaments, cardsById } = useStore();
  const event = tournaments.events.find((e) => e.id === id);
  // `?list=N` opens placing N's decklist (the deck builder's "Compare with tournament lists" links here).
  const [params] = useSearchParams();
  const [open, setOpen] = useState<number | null>(() => {
    const n = Number(params.get('list') ?? '');
    return params.get('list') !== null && Number.isInteger(n) && n >= 0 ? n : null;
  });

  if (!event) {
    return (
      <div className="page">
        <PageHeader title="Tournament" back={<BackButton />} />
        <Empty title="Tournament not found">It may have dropped out of the results window.</Empty>
      </div>
    );
  }

  return (
    <div className="page">
      <PageHeader title={event.name} back={<BackButton />} />
      <p className="muted small">
        {flagEmoji(event.country)} {formatDate(event.date)} · {kindLabel(event.kind)}
        {event.format ? ` · ${event.format}` : ''}
        {event.players ? ` · ${event.players} players` : ''} ·{' '}
        <a href={event.url} target="_blank" rel="noreferrer">
          Full results on {sourceName(event.url)} ↗
        </a>
      </p>
      <ol className="list">
        {event.standings.map((s, i) => {
          const leader = cardsById.get(s.leader);
          const hasList = !!s.cards && Object.keys(s.cards).length > 0;
          const expanded = open === i;
          return (
            <li key={`${s.place}-${s.player}-${i}`}>
              <button
                type="button"
                className="list-row list-button"
                aria-expanded={hasList ? expanded : undefined}
                disabled={!hasList}
                onClick={() => setOpen(expanded ? null : i)}
              >
                <span className="tourney-place muted">{placeLabel(s.place)}</span>
                <span className="list-main">
                  {leader && <CardImage card={leader} size="sm" />}
                  <span className="list-text">
                    <strong>{s.player}</strong>
                    <span className="muted small">
                      {leader && <ColorDots colors={leader.colors} />} {leader?.name ?? s.leader}
                      {s.record ? ` · ${recordLabel(s.record)}` : ''}
                    </span>
                  </span>
                </span>
                {hasList ? (
                  <span className={`mu-chevron${expanded ? ' open' : ''}`} aria-hidden="true">
                    ›
                  </span>
                ) : (
                  <span className="muted small">No list</span>
                )}
              </button>
              {expanded && hasList && <Decklist event={event} standing={s} />}
            </li>
          );
        })}
      </ol>
    </div>
  );
}

const CATEGORY_ORDER = ['Character', 'Event', 'Stage'];

function Decklist({ event, standing }: { event: TournamentEvent; standing: TournamentStanding }) {
  const { cardsById, importDeck } = useStore();
  const navigate = useNavigate();
  const leader = cardsById.get(standing.leader);
  const result = useMemo(() => buildDeckImport(standing, (id) => cardsById.get(id)), [standing, cardsById]);
  const entries = Object.entries(standing.cards ?? {})
    .map(([id, count]) => ({ id, count, card: cardsById.get(id) }))
    .sort((a, b) => {
      const ca = CATEGORY_ORDER.indexOf(a.card?.category ?? ''), cb = CATEGORY_ORDER.indexOf(b.card?.category ?? '');
      if (ca !== cb) return (ca < 0 ? 9 : ca) - (cb < 0 ? 9 : cb);
      const costA = a.card?.cost ?? 99, costB = b.card?.cost ?? 99;
      return costA !== costB ? costA - costB : a.id.localeCompare(b.id);
    });
  const skipped = result ? totalCards(result.skipped) : 0;
  const [choosing, setChoosing] = useState(false);

  // The user picks Competitive or Casual; a list that breaks the ban list or Standard rotation can only be Casual, so nothing is dropped.
  const onImport = (format: DeckFormat) => {
    if (!result || !leader || importRefusal(format, result.leaderId, Object.keys(result.cards))) return;
    const deck = importDeck(importedDeckName(event, standing, leader.name), result.leaderId, result.cards, format);
    navigate(`/decks/${deck.id}`);
  };

  return (
    <div className="mu-detail">
      <div className="tourney-import">
        <span className="muted small">
          {totalCards(standing.cards ?? {})} cards + Leader
          {skipped > 0 && ` · ${skipped} can't be imported (not in the card list yet or against deck rules)`}
        </span>
        <button type="button" className="btn primary" onClick={() => setChoosing(true)} disabled={!result || !leader}>
          Import to my decks
        </button>
      </div>
      {choosing && result && (
        <ImportChoice
          refusal={(f) => importRefusal(f, result.leaderId, Object.keys(result.cards))}
          onPick={onImport}
          onClose={() => setChoosing(false)}
        />
      )}
      <ul className="tourney-cards">
        {entries.map(({ id, count, card }) => (
          <li key={id}>
            <span className="tourney-count">{count}×</span>
            {card ? (
              <Link to={`/card/${id}`} className="tourney-card">
                <CardImage card={card} size="sm" />
                <span className="list-text">
                  <span>{card.name}</span>
                  <span className="muted small">
                    {id} · {card.category}
                    {card.cost !== null ? ` · ${card.cost}` : ''}
                  </span>
                </span>
              </Link>
            ) : (
              <span className="muted">{id} (not in the card list yet)</span>
            )}
          </li>
        ))}
      </ul>
    </div>
  );
}

/** Asks whether an imported list becomes a Competitive or a Casual deck (iOS and Android: a confirmation dialog). */
function ImportChoice({
  refusal,
  onPick,
  onClose,
}: {
  refusal: (format: DeckFormat) => string | null;
  onPick: (format: DeckFormat) => void;
  onClose: () => void;
}) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);
  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="choice-sheet" role="dialog" aria-modal="true" aria-labelledby="import-choice-title" onClick={(e) => e.stopPropagation()}>
        <div className="choice-group">
          <div className="choice-head">
            <strong id="import-choice-title">Import to which decks?</strong>
            <span className="muted small">Competitive follows the ban list and Standard rotation. Casual allows anything.</span>
          </div>
          {DECK_FORMATS.map((f) => {
            const why = refusal(f);
            return (
              <button key={f} type="button" className="choice" disabled={!!why} onClick={() => onPick(f)}>
                {DECK_FORMAT_NAMES[f]}
                {why && <span className="small">{why}</span>}
              </button>
            );
          })}
        </div>
        <button type="button" className="choice choice-cancel" onClick={onClose} autoFocus>
          Cancel
        </button>
      </div>
    </div>
  );
}
