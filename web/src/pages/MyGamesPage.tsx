// My games (ticket #129): log games by hand and compare your matchups with the meta.
// iOS: OnePieceTCG/OnePieceTCG/Views/MyGamesView.swift; Android: ui/decks/MyGamesScreen.kt.
import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { Icon } from '../components/Icon';
import { CardImage, Empty, Modal, PageHeader } from '../components/ui';
import {
  DATE_RANGE_NAMES,
  DATE_RANGES,
  filterGames,
  gameRecord,
  lastLogged,
  MAX_NOTE_LENGTH,
  MIN_META_GAMES,
  MIN_MY_GAMES,
  myMatchups,
  rangeStart,
  VENUE_NAMES,
  VENUES,
  VERDICT_MARGIN,
  type DateRange,
  type Venue,
  type Verdict,
} from '../lib/gameLog';
import { META_SIZE, metaLeaders, type MatchupSplit } from '../lib/matchups';
import { percent } from '../lib/playRates';
import type { Card } from '../lib/types';
import { useStore } from '../state/Store';
import { BackButton } from './CardPage';
import { LeaderPicker } from './LeaderPicker';

/** Today on the user's clock, YYYY-MM-DD. */
const today = () => new Date().toLocaleDateString('en-CA');

const VERDICT_LABEL: Record<Verdict, string> = { better: 'Better', worse: 'Worse', even: 'Even' };

function RateCell({ split, lowBelow }: { split: MatchupSplit | null; lowBelow: number }) {
  if (!split || split.winRate === null) return <td className="mu-cell muted">–</td>;
  const tone = split.winRate >= 0.55 ? 'good' : split.winRate <= 0.45 ? 'bad' : '';
  const low = split.games < lowBelow;
  return (
    <td className={`mu-cell ${tone}${low ? ' low' : ''}`} title={`${split.wins}–${split.games - split.wins} in ${split.games} games`}>
      <strong>{percent(split.winRate)}</strong>
      <span className="muted small">{split.games}</span>
    </td>
  );
}

function LeaderLabel({ id }: { id: string }) {
  const { cardsById } = useStore();
  const card = cardsById.get(id);
  return (
    <span className="mu-opp">
      {card && <CardImage card={card} size="sm" />}
      <span className="list-text">
        <span className="mu-opp-name">{card?.name ?? id}</span>
        <span className="muted small">{id}</span>
      </span>
    </span>
  );
}

function LogGameForm({ onClose }: { onClose: () => void }) {
  const { decks, games, playRates, cardsById, logGame } = useStore();
  const last = useMemo(() => lastLogged(games), [games]);
  const playable = useMemo(() => decks.filter((d) => d.leaderId), [decks]);
  // Start from the deck and venue of the last game logged.
  const [deckId, setDeckId] = useState<string | null>(() =>
    last?.deckId && playable.some((d) => d.id === last.deckId) ? last.deckId : playable[0]?.id ?? null,
  );
  const [ownLeader, setOwnLeader] = useState<string | null>(() => (last && !last.deckId ? last.leaderId : null));
  const [opponent, setOpponent] = useState<string | null>(null);
  const [won, setWon] = useState<boolean | null>(null);
  const [wentFirst, setWentFirst] = useState<boolean | null>(null);
  const [venue, setVenue] = useState<Venue>(last?.venue ?? 'locals');
  const [date, setDate] = useState(today);
  const [note, setNote] = useState('');
  const [picking, setPicking] = useState<'own' | 'opponent' | null>(null);
  const meta = useMemo(() => metaLeaders(playRates, META_SIZE), [playRates]);

  const deck = deckId ? playable.find((d) => d.id === deckId) : undefined;
  const leaderId = deck?.leaderId ?? ownLeader;
  const ready = leaderId && opponent && won !== null && wentFirst !== null && /^\d{4}-\d{2}-\d{2}$/.test(date);
  const save = () => {
    if (!ready) return;
    logGame({ date, leaderId, deckId: deck?.id, opponentId: opponent, won, wentFirst, venue, note });
    onClose();
  };
  const opponentCard = opponent ? cardsById.get(opponent) : undefined;
  const pick = (leader: Card) => {
    if (picking === 'own') {
      setDeckId(null);
      setOwnLeader(leader.id);
    } else setOpponent(leader.id);
    setPicking(null);
  };

  return (
    <Modal title="Log a game" onClose={onClose}>
      <div className="game-form">
        <div className="game-field">
          <span>Your deck</span>
          <div className="row game-deck">
            <select
              aria-label="Your deck"
              value={deck ? deck.id : ''}
              onChange={(e) => {
                if (e.target.value === '') {
                  setDeckId(null);
                  if (!ownLeader) setPicking('own');
                } else {
                  setDeckId(e.target.value);
                  setOwnLeader(null);
                }
              }}
            >
              {playable.map((d) => (
                <option key={d.id} value={d.id}>
                  {d.name}
                </option>
              ))}
              <option value="">{ownLeader ? `${cardsById.get(ownLeader)?.name ?? ownLeader} (no saved deck)` : 'No saved deck'}</option>
            </select>
            <button type="button" className="btn" onClick={() => setPicking('own')}>
              Another Leader…
            </button>
          </div>
        </div>

        <div className="game-field">
          <span>Opponent's Leader</span>
          <div className="game-opponents">
            {meta.map((l) => {
              const card = cardsById.get(l.id);
              return (
                <button
                  key={l.id}
                  type="button"
                  className={`game-opponent${opponent === l.id ? ' active' : ''}`}
                  aria-pressed={opponent === l.id}
                  title={card?.name ?? l.id}
                  onClick={() => setOpponent(l.id)}
                >
                  {card ? <CardImage card={card} size="sm" /> : l.id}
                </button>
              );
            })}
            <button type="button" className="btn" onClick={() => setPicking('opponent')}>
              Other…
            </button>
          </div>
          {opponent && <span className="muted small">vs {opponentCard?.name ?? opponent} ({opponent})</span>}
        </div>

        <div className="segmented" role="group" aria-label="Result">
          <button type="button" className={won === true ? 'active' : ''} aria-pressed={won === true} onClick={() => setWon(true)}>Won</button>
          <button type="button" className={won === false ? 'active' : ''} aria-pressed={won === false} onClick={() => setWon(false)}>Lost</button>
        </div>
        <div className="segmented" role="group" aria-label="Turn order">
          <button type="button" className={wentFirst === true ? 'active' : ''} aria-pressed={wentFirst === true} onClick={() => setWentFirst(true)}>Went first</button>
          <button type="button" className={wentFirst === false ? 'active' : ''} aria-pressed={wentFirst === false} onClick={() => setWentFirst(false)}>Went second</button>
        </div>
        <div className="segmented" role="group" aria-label="Where">
          {VENUES.map((v) => (
            <button key={v} type="button" className={venue === v ? 'active' : ''} aria-pressed={venue === v} onClick={() => setVenue(v)}>
              {VENUE_NAMES[v]}
            </button>
          ))}
        </div>
        <label className="game-field">
          <span>Date</span>
          <input type="date" value={date} max={today()} onChange={(e) => setDate(e.target.value)} />
        </label>
        <label className="game-field">
          <span>Note (optional)</span>
          <textarea rows={2} maxLength={MAX_NOTE_LENGTH} value={note} onChange={(e) => setNote(e.target.value)} />
        </label>
        <button type="button" className="btn primary" disabled={!ready} onClick={save}>
          Save game
        </button>
      </div>
      {picking && <LeaderPicker onPick={pick} onClose={() => setPicking(null)} />}
    </Modal>
  );
}

/** Your logged games: record, matchups next to the meta's, and the list of games. */
export function MyGamesPage() {
  const { games, decks, playRates, cardsById, deleteGame } = useStore();
  const [logging, setLogging] = useState(false);
  const [deckId, setDeckId] = useState<string>('');
  const [range, setRange] = useState<DateRange>('all');

  const filtered = useMemo(
    () => filterGames(games, { deckId: deckId || null, from: rangeStart(range, today(), playRates.from) }),
    [games, deckId, range, playRates.from],
  );
  const record = useMemo(() => gameRecord(filtered), [filtered]);
  const rows = useMemo(() => myMatchups(filtered, playRates), [filtered, playRates]);
  const severalLeaders = new Set(filtered.map((g) => g.leaderId)).size > 1;
  const deckNames = new Map(decks.map((d) => [d.id, d.name]));
  const loggedDecks = decks.filter((d) => games.some((g) => g.deckId === d.id));

  return (
    <div className="page">
      <PageHeader title="My games" back={<BackButton />}>
        <button type="button" className="btn primary" onClick={() => setLogging(true)}>
          <Icon name="plus" size={18} /> Log a game
        </button>
      </PageHeader>
      {games.length === 0 ? (
        <Empty title="No games logged yet">
          Log your games from locals, Regionals or OPTCGSim to see your win rate per matchup next to the meta's.
        </Empty>
      ) : (
        <>
          <div className="row game-filters">
            <select value={deckId} onChange={(e) => setDeckId(e.target.value)} aria-label="Deck">
              <option value="">All decks</option>
              {loggedDecks.map((d) => (
                <option key={d.id} value={d.id}>
                  {d.name}
                </option>
              ))}
            </select>
            <select value={range} onChange={(e) => setRange(e.target.value as DateRange)} aria-label="Dates">
              {DATE_RANGES.filter((r) => r !== 'set' || playRates.from).map((r) => (
                <option key={r} value={r}>
                  {r === 'set' && playRates.set ? `This set (${playRates.set})` : DATE_RANGE_NAMES[r]}
                </option>
              ))}
            </select>
          </div>

          <section className="panel">
            <dl className="stats">
              <div>
                <dt>Games</dt>
                <dd>
                  {record.overall.games} ({record.overall.wins}–{record.overall.games - record.overall.wins})
                </dd>
              </div>
              <div>
                <dt>Win rate</dt>
                <dd>{record.overall.winRate === null ? '–' : percent(record.overall.winRate)}</dd>
              </div>
              <div>
                <dt>Going first</dt>
                <dd>{record.first.winRate === null ? '–' : `${percent(record.first.winRate)} of ${record.first.games}`}</dd>
              </div>
              <div>
                <dt>Going second</dt>
                <dd>{record.second.winRate === null ? '–' : `${percent(record.second.winRate)} of ${record.second.games}`}</dd>
              </div>
            </dl>
          </section>

          {rows.length > 0 && (
            <section className="panel">
              <h2>My matchups</h2>
              <table className="mu-table">
                <thead>
                  <tr>
                    <th scope="col">vs</th>
                    <th scope="col">You</th>
                    <th scope="col">Meta</th>
                    <th scope="col">You vs meta</th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((row) => (
                    <tr key={`${row.leaderId}|${row.opponentId}`}>
                      <th scope="row">
                        {severalLeaders && (
                          <span className="muted small game-own">{cardsById.get(row.leaderId)?.name ?? row.leaderId} vs</span>
                        )}
                        <LeaderLabel id={row.opponentId} />
                      </th>
                      <RateCell split={row.overall} lowBelow={MIN_MY_GAMES} />
                      <RateCell split={row.meta} lowBelow={MIN_META_GAMES} />
                      <td className={`mu-cell${row.verdict === 'better' ? ' good' : row.verdict === 'worse' ? ' bad' : ''}`}>
                        <strong>{row.verdict ? VERDICT_LABEL[row.verdict] : '–'}</strong>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <p className="muted small mu-note">
                Meta: the same Leaders' games in this set's tournaments and OPTCGSim events (<Link to="/matchups">Matchups</Link>).
                Better or worse: at least {Math.round(VERDICT_MARGIN * 100)} points apart, once you have {MIN_MY_GAMES} games and the meta {MIN_META_GAMES}.
              </p>
            </section>
          )}

          <section className="panel">
            <h2>Games</h2>
            {filtered.length === 0 ? (
              <p className="muted">No games for these filters.</p>
            ) : (
              <ul className="list">
                {filtered.map((g) => (
                  <li key={g.id} className="list-row game-row">
                    <span className={`game-result ${g.won ? 'good' : 'bad'}`}>{g.won ? 'W' : 'L'}</span>
                    <span className="list-text">
                      <strong>
                        {cardsById.get(g.leaderId)?.name ?? g.leaderId} vs {cardsById.get(g.opponentId)?.name ?? g.opponentId}
                      </strong>
                      <span className="muted small">
                        {g.date} · {g.wentFirst ? 'First' : 'Second'} · {VENUE_NAMES[g.venue]}
                        {g.deckId && deckNames.has(g.deckId) ? ` · ${deckNames.get(g.deckId)}` : ''}
                      </span>
                      {g.note && <span className="small">{g.note}</span>}
                    </span>
                    <button
                      type="button"
                      className="btn ghost"
                      aria-label="Delete game"
                      onClick={() => window.confirm('Delete this game?') && deleteGame(g.id)}
                    >
                      Delete
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </section>
        </>
      )}
      <p className="faint small">
        Games are saved on this device and in your backup file. OPTCGSim has no way to export your games, so log them here by hand.
      </p>
      {logging && <LogGameForm onClose={() => setLogging(false)} />}
    </div>
  );
}
