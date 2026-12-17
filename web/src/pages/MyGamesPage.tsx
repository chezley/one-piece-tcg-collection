// My games (ticket #129): log games by hand and compare your matchups with the meta.
// Friends (ticket #191): log a game against a friend and see your head-to-head score.
// iOS: OnePieceTCG/OnePieceTCG/Views/MyGamesView.swift; Android: ui/decks/MyGamesScreen.kt.
import { useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Icon } from '../components/Icon';
import { CardImage, Empty, Modal, PageHeader } from '../components/ui';
import {
  DATE_RANGE_NAMES,
  DATE_RANGES,
  deckChoiceLabel,
  loggableDecks,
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
import {
  formatFriendCode,
  friendErrorMessage,
  friendName,
  gamesAgainst,
  headToHead,
  inviteLink,
  MAX_FRIEND_NAME,
  matchGames,
  parseFriendCode,
  scoreLine,
  type Friend,
  type FriendGame,
} from '../lib/friends';
import { META_SIZE, metaLeaders, type MatchupSplit } from '../lib/matchups';
import { percent } from '../lib/playRates';
import type { Card } from '../lib/types';
import { useStore } from '../state/Store';
import { ApiError } from '../state/account';
import { friendsApi, useFriends, type FriendsState } from '../state/friends';
import { FriendQrCode, FriendQrScanner } from '../components/FriendQr';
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

function LogGameForm({ friends, onClose }: { friends: Friend[]; onClose: () => void }) {
  const { decks, games, playRates, cardsById, logGame } = useStore();
  const last = useMemo(() => lastLogged(games), [games]);
  // Only complete decks (a Leader and 50 cards) can be picked.
  const playable = useMemo(() => loggableDecks(decks), [decks]);
  const [friendId, setFriendId] = useState('');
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
    logGame({ date, leaderId, deckId: deck?.id, opponentId: opponent, friendId: friendId || undefined, won, wentFirst, venue, note });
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
                  {deckChoiceLabel(d)}
                </option>
              ))}
              <option value="">{ownLeader ? `${cardsById.get(ownLeader)?.name ?? ownLeader} (no saved deck)` : 'No saved deck'}</option>
            </select>
            <button type="button" className="btn" onClick={() => setPicking('own')}>
              Another Leader…
            </button>
          </div>
          {decks.length > playable.length && (
            <span className="muted small">Only complete decks (a Leader and 50 cards) are listed.</span>
          )}
        </div>

        {friends.length > 0 && (
          <label className="game-field">
            <span>Opponent (optional)</span>
            <select aria-label="Opponent" value={friendId} onChange={(e) => setFriendId(e.target.value)}>
              <option value="">Not a friend</option>
              {friends.map((f) => (
                <option key={f.id} value={f.id}>
                  {friendName(f)}
                </option>
              ))}
            </select>
          </label>
        )}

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

function errorText(e: unknown): string {
  return friendErrorMessage(e instanceof ApiError ? e.code : 'failed');
}

/** Add a friend by code, invite link or QR code; your own code, invite link, QR code and name. */
function AddFriendModal({ state, initialCode, onChanged, onClose }: {
  state: Extract<FriendsState, { status: 'ready' }>;
  initialCode: string;
  onChanged: () => void;
  onClose: () => void;
}) {
  const { overview } = state;
  const [input, setInput] = useState(initialCode);
  const [name, setName] = useState(overview.name ?? '');
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [scanning, setScanning] = useState(false);
  const [scanNote, setScanNote] = useState<string | null>(null);
  const [showQr, setShowQr] = useState(false);
  const code = parseFriendCode(input);

  const run = async (action: () => Promise<string>) => {
    setBusy(true);
    try {
      setMessage(await action());
      onChanged();
    } catch (e) {
      setMessage(errorText(e));
    } finally {
      setBusy(false);
    }
  };
  const add = (friendCode: string) =>
    run(async () => {
      const { friend } = await friendsApi.add(friendCode);
      setInput('');
      return `${friendName(friend)} is now your friend.`;
    });
  const copy = (text: string, what: string) =>
    navigator.clipboard?.writeText(text).then(() => setMessage(`${what} copied.`), () => setMessage(`Couldn't copy the ${what.toLowerCase()}.`));

  return (
    <Modal title="Friends" onClose={onClose}>
      <div className="game-form">
        <label className="game-field">
          <span>Friend code or invite link</span>
          <input value={input} placeholder="ABCD-EFGH" onChange={(e) => setInput(e.target.value)} autoFocus />
        </label>
        <div className="row">
          <button type="button" className="btn primary" disabled={!code || busy} onClick={() => add(code!)}>
            Add friend
          </button>
          <button type="button" className="btn" disabled={busy} onClick={() => { setMessage(null); setScanNote(null); setScanning(!scanning); }}>
            <Icon name="camera" size={16} /> {scanning ? 'Stop scanning' : 'Scan QR code'}
          </button>
        </div>
        {scanning && (
          <>
            <FriendQrScanner
              onCode={(scanned) => {
                setScanning(false);
                setScanNote(null);
                setInput(formatFriendCode(scanned));
                add(scanned);
              }}
              onOther={() => setScanNote(friendErrorMessage('not_a_friend_code'))}
            />
            {scanNote && <p className="small" role="alert">{scanNote}</p>}
          </>
        )}
        {!scanning && message && <p className="small" role="status">{message}</p>}

        <div className="game-field">
          <span>Your friend code</span>
          <div className="row">
            <strong className="friend-code">{formatFriendCode(overview.code)}</strong>
            <button type="button" className="btn" onClick={() => copy(overview.code, 'Code')}>Copy code</button>
            <button type="button" className="btn" onClick={() => copy(inviteLink(overview.code, window.location.origin), 'Invite link')}>Copy invite link</button>
            <button type="button" className="btn" aria-expanded={showQr} onClick={() => setShowQr(!showQr)}>
              {showQr ? 'Hide QR code' : 'Show QR code'}
            </button>
            <button
              type="button"
              className="btn ghost"
              disabled={busy}
              onClick={() => window.confirm('Make a new code? Your old code and invite links stop working. Your friends stay.') &&
                run(async () => {
                  await friendsApi.newCode();
                  return 'You have a new friend code.';
                })}
            >
              New code
            </button>
          </div>
          {showQr && <FriendQrCode code={overview.code} />}
        </div>

        <label className="game-field">
          <span>Your name for friends</span>
          <div className="row">
            <input value={name} maxLength={MAX_FRIEND_NAME} placeholder="e.g. Nami" onChange={(e) => setName(e.target.value)} />
            <button
              type="button"
              className="btn"
              disabled={busy || name.trim() === (overview.name ?? '')}
              onClick={() => run(async () => {
                const saved = await friendsApi.setName(name.trim() || null);
                setName(saved.name ?? '');
                return 'Name saved.';
              })}
            >
              Save
            </button>
          </div>
        </label>
        <p className="muted small">
          Friends see this name and the games you log against them (day, Leaders, result and who went first), never your notes,
          decks or other games. See the <Link to="/privacy">privacy policy</Link>.
        </p>
      </div>
    </Modal>
  );
}

/** Head-to-head score with one friend, from both players' logs. */
function FriendModal({ friend, onRemoved, onClose }: { friend: Friend; onRemoved: () => void; onClose: () => void }) {
  const { games, cardsById } = useStore();
  const [theirs, setTheirs] = useState<FriendGame[] | null>(null);
  const [problem, setProblem] = useState<string | null>(null);
  useEffect(() => {
    let cancelled = false;
    friendsApi.games(friend.id).then(
      (gs) => !cancelled && setTheirs(gs),
      (e) => {
        if (cancelled) return;
        setTheirs([]);
        setProblem(`Couldn't load ${friendName(friend)}'s games, so only yours count for now. ${errorText(e)}`);
      },
    );
    return () => {
      cancelled = true;
    };
  }, [friend]);
  const matched = useMemo(() => matchGames(gamesAgainst(games, friend.id), theirs ?? []), [games, friend.id, theirs]);
  const h2h = useMemo(() => headToHead(matched), [matched]);
  const name = (id: string) => cardsById.get(id)?.name ?? id;

  return (
    <Modal title={friendName(friend)} onClose={onClose}>
      {theirs === null ? (
        <p className="muted">Loading…</p>
      ) : (
        <>
          {problem && <p className="small">{problem}</p>}
          <dl className="stats">
            <div>
              <dt>Score (you–them)</dt>
              <dd>{scoreLine(h2h.overall)}</dd>
            </div>
            <div>
              <dt>Win rate</dt>
              <dd>{h2h.overall.winRate === null ? '–' : percent(h2h.overall.winRate)}</dd>
            </div>
          </dl>
          {h2h.disputed > 0 && (
            <p className="muted small">
              {h2h.disputed} {h2h.disputed === 1 ? 'game doesn’t' : 'games don’t'} count: you both logged the same result.
            </p>
          )}
          {h2h.matchups.length > 0 ? (
            <table className="mu-table">
              <thead>
                <tr>
                  <th scope="col">Your Leader</th>
                  <th scope="col">Their Leader</th>
                  <th scope="col">Score</th>
                </tr>
              </thead>
              <tbody>
                {h2h.matchups.map((m) => (
                  <tr key={`${m.leaderId}|${m.opponentId}`}>
                    <th scope="row"><LeaderLabel id={m.leaderId} /></th>
                    <td><LeaderLabel id={m.opponentId} /></td>
                    <td className="mu-cell"><strong>{scoreLine(m.record)}</strong></td>
                  </tr>
                ))}
              </tbody>
            </table>
          ) : (
            <p className="muted">No games against {friendName(friend)} yet. Pick them as the opponent when you log a game.</p>
          )}
          {matched.length > 0 && (
            <ul className="list">
              {matched.slice(0, 50).map((g, i) => (
                <li key={`${g.date}|${g.loggedAt}|${i}`} className="list-row game-row">
                  <span className={`game-result ${g.disputed ? '' : g.won ? 'good' : 'bad'}`}>{g.disputed ? '?' : g.won ? 'W' : 'L'}</span>
                  <span className="list-text">
                    <strong>{name(g.leaderId)} vs {name(g.opponentId)}</strong>
                    <span className="muted small">
                      {g.date} · {g.wentFirst ? 'First' : 'Second'} · {g.source === 'both' ? 'Logged by both' : g.source === 'mine' ? 'Logged by you' : `Logged by ${friendName(friend)}`}
                    </span>
                  </span>
                </li>
              ))}
            </ul>
          )}
          <p className="muted small">A game you both logged (same day, same Leaders) counts once. Their games count once their app has synced.</p>
          <button
            type="button"
            className="btn ghost"
            onClick={() => window.confirm(`Remove ${friendName(friend)} from your friends? Your logged games stay.`) &&
              friendsApi.remove(friend.id).then(onRemoved, (e) => setProblem(errorText(e)))}
          >
            Remove friend
          </button>
        </>
      )}
    </Modal>
  );
}

/** Friends: who they are, and a way to add more. Needs an account. */
function FriendsPanel({ state, friends, onAdd, onOpen }: {
  state: FriendsState;
  friends: Friend[];
  onAdd: () => void;
  onOpen: (f: Friend) => void;
}) {
  const { games } = useStore();
  if (state.status === 'loading') return null;
  return (
    <section className="panel">
      <div className="row">
        <h2>Friends</h2>
        {state.status === 'ready' && (
          <button type="button" className="btn" onClick={onAdd}>
            <Icon name="plus" size={16} /> Add friend
          </button>
        )}
      </div>
      {state.status === 'signedOut' ? (
        <p className="muted small">
          <Link to="/settings">Sign in</Link> to add friends, log games against them and keep head-to-head scores.
        </p>
      ) : state.status === 'error' && friends.length === 0 ? (
        <p className="muted small">Couldn't reach your friends list. {friendErrorMessage(state.code)}</p>
      ) : friends.length === 0 ? (
        <p className="muted small">Add a friend with their friend code, or send them your invite link.</p>
      ) : (
        <ul className="list">
          {friends.map((f) => {
            const n = gamesAgainst(games, f.id).length;
            return (
              <li key={f.id} className="list-row">
                <span className="list-text">
                  <strong>{friendName(f)}</strong>
                  <span className="muted small">{n === 1 ? '1 game logged by you' : `${n} games logged by you`}</span>
                </span>
                <button type="button" className="btn" onClick={() => onOpen(f)}>Head to head</button>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}

/** Your logged games: record, matchups next to the meta's, and the list of games. */
export function MyGamesPage() {
  const { games, decks, playRates, cardsById, deleteGame } = useStore();
  const [logging, setLogging] = useState(false);
  const friendsData = useFriends();
  const [params, setParams] = useSearchParams();
  const invited = parseFriendCode(params.get('friend') ?? '');
  const [adding, setAdding] = useState(false);
  const [openFriend, setOpenFriend] = useState<Friend | null>(null);
  const friendNames = new Map(friendsData.friends.map((f) => [f.id, friendName(f)]));
  const closeAdd = () => {
    setAdding(false);
    if (params.has('friend')) {
      params.delete('friend');
      setParams(params, { replace: true });
    }
  };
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
      <FriendsPanel state={friendsData.state} friends={friendsData.friends} onAdd={() => setAdding(true)} onOpen={setOpenFriend} />
      {friendsData.state.status === 'signedOut' && invited && (
        <p className="small">A friend invited you. <Link to="/settings">Sign in</Link>, then open their invite link again to add them.</p>
      )}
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
                        {g.friendId ? ` · vs ${friendNames.get(g.friendId) ?? 'a former friend'}` : ''}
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
        Games are saved on this device and in your backup file (and synced while you're signed in). OPTCGSim has no way to export your games, so log them here by hand.
      </p>
      {logging && <LogGameForm friends={friendsData.friends} onClose={() => setLogging(false)} />}
      {(adding || invited) && friendsData.state.status === 'ready' && (
        <AddFriendModal state={friendsData.state} initialCode={invited ?? ''} onChanged={() => void friendsData.reload()} onClose={closeAdd} />
      )}
      {openFriend && (
        <FriendModal
          friend={openFriend}
          onClose={() => setOpenFriend(null)}
          onRemoved={() => {
            setOpenFriend(null);
            void friendsData.reload();
          }}
        />
      )}
    </div>
  );
}
