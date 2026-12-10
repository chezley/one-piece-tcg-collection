import { useEffect, useMemo, useRef, useState } from 'react';
import { CardImage, Empty, Modal, PageHeader } from '../components/ui';
import { randomSeed } from '../lib/handOdds';
import {
  addResult,
  apply,
  averageGrade,
  canActivate,
  cannotPlay,
  canPractice,
  decide,
  describeAction,
  describeBucket,
  donOnField,
  gradeRound,
  handBucket,
  hasSimulatedDonEffect,
  newRound,
  parseHistory,
  playCost,
  practiceRules,
  statsSummary,
  trashChoices,
  type DonCost,
  type PracticeAction,
  type PracticeHistory,
  type PracticeRules,
  type PracticeStats,
  type PracticeState,
  type RoundGrade,
} from '../lib/practice';
import { sendPracticeResult } from '../lib/practiceStats';
import type { Card, Deck } from '../lib/types';
import { useStore } from '../state/Store';
import { KEYS, load, save } from '../state/storage';

/**
 * Practice: keep or mulligan an opening hand from one of your decks, play
 * turns 1–3 yourself, then get a grade. Logic in lib/practice.ts. Same as the
 * iOS app's `PracticeView` and Android's `PracticeScreen`.
 */
export function PracticePage() {
  const { decks, cardsById } = useStore();
  const playable = useMemo(
    () =>
      decks
        .map((deck) => ({ deck, leader: deck.leaderId ? cardsById.get(deck.leaderId) ?? null : null, size: Object.values(deck.cards).reduce((s, n) => s + n, 0) }))
        .filter((d) => canPractice(d.leader, d.size))
        .sort((a, b) => b.deck.updatedAt.localeCompare(a.deck.updatedAt)),
    [decks, cardsById],
  );
  const [deckId, setDeckId] = useState<string | null>(null);
  const chosen = playable.find((d) => d.deck.id === deckId) ?? playable[0] ?? null;
  const [history, setHistory] = useState<PracticeHistory>(() => parseHistory(load<unknown>(KEYS.practice, null)));
  const [round, setRound] = useState<{ deck: Deck; rules: PracticeRules; state: PracticeState } | null>(null);

  const start = (deck: Deck, leader: Card) => {
    const lines = Object.entries(deck.cards)
      .map(([id, count]) => ({ card: cardsById.get(id), count }))
      .filter((l): l is { card: Card; count: number } => !!l.card && l.count > 0);
    const rules = practiceRules(leader, lines);
    setRound({ deck, rules, state: newRound(rules, randomSeed()) });
  };

  const record = (grade: RoundGrade, deck: Deck) => {
    const next = addResult(history, { date: new Date().toISOString(), deckName: deck.name, leaderId: deck.leaderId ?? '', total: grade.total, grade: grade.grade });
    setHistory(next);
    save(KEYS.practice, next);
  };

  if (round) {
    return (
      <RoundView
        key={round.state.seed}
        deck={round.deck}
        rules={round.rules}
        initial={round.state}
        onFinish={record}
        onAgain={() => {
          const leader = round.rules.leader as Card;
          start(round.deck, leader);
        }}
        onQuit={() => setRound(null)}
      />
    );
  }

  return (
    <div className="page practice">
      <PageHeader title="Practice" />
      <p className="muted">
        Keep or mulligan an opening hand from one of your decks, play your first three turns, and get graded against the best possible line.
      </p>
      {playable.length === 0 ? (
        <Empty title="No deck to practice with">Build a deck with a Leader and at least 13 cards on the Decks tab first.</Empty>
      ) : (
        <section className="practice-setup">
          <label className="select">
            Deck
            <select value={chosen?.deck.id ?? ''} onChange={(e) => setDeckId(e.target.value)}>
              {playable.map((d) => (
                <option key={d.deck.id} value={d.deck.id}>
                  {d.deck.name} · {d.leader?.name}
                </option>
              ))}
            </select>
          </label>
          <button type="button" className="btn primary" onClick={() => chosen?.leader && start(chosen.deck, chosen.leader)}>
            Deal a hand
          </button>
        </section>
      )}
      <EffectsNote />
      <HistoryPanel history={history} />
    </div>
  );
}

function EffectsNote() {
  return <p className="muted small">Card effects aren't simulated, except effects that set DON!! as active (marked DON!!).</p>;
}

function HistoryPanel({ history }: { history: PracticeHistory }) {
  if (history.rounds === 0) return null;
  return (
    <section className="practice-history" aria-label="Your practice">
      <h2>Your practice</h2>
      <div className="tiles practice-tiles">
        <div className="tile"><span className="muted">Rounds</span><span className="tile-value">{history.rounds}</span></div>
        <div className="tile"><span className="muted">Average grade</span><span className="tile-value">{averageGrade(history)}</span></div>
        <div className="tile"><span className="muted">Streak (B or better)</span><span className="tile-value">{history.streak}</span></div>
        <div className="tile"><span className="muted">Best streak</span><span className="tile-value">{history.bestStreak}</span></div>
      </div>
      <ul className="list">
        {history.recent.map((r, i) => (
          <li key={i} className="list-row practice-result">
            <span className={`grade grade-${r.grade}`}>{r.grade}</span>
            <span>{r.deckName}</span>
            <span className="muted small">{r.total} · {new Date(r.date).toLocaleDateString()}</span>
          </li>
        ))}
      </ul>
    </section>
  );
}

/** A choice of cards to trash for an effect's cost. */
interface Pending {
  title: string;
  choices: string[][];
  onPick: (trash: string[] | null) => void;
  allowSkip: boolean;
}

function RoundView({
  deck,
  rules,
  initial,
  onFinish,
  onAgain,
  onQuit,
}: {
  deck: Deck;
  rules: PracticeRules;
  initial: PracticeState;
  onFinish: (grade: RoundGrade, deck: Deck) => void;
  onAgain: () => void;
  onQuit: () => void;
}) {
  const [s, setS] = useState(initial);
  const [pending, setPending] = useState<Pending | null>(null);
  const card = (id: string) => rules.cards.get(id) as Card | undefined;
  const grade = useMemo(() => (s.phase === 'done' ? gradeRound(rules, s) : null), [rules, s]);
  const recorded = useRef(false);
  /** How other players decided with hands like this one: undefined while loading, null if unavailable. */
  const [crowd, setCrowd] = useState<PracticeStats | null | undefined>(undefined);
  const bucket = useMemo(() => handBucket(rules, s.original.slice(0, 5), s.goingFirst), [rules, s.original, s.goingFirst]);
  useEffect(() => {
    if (grade && !recorded.current) {
      recorded.current = true;
      onFinish(grade, deck);
      if (bucket) sendPracticeResult(bucket, !s.mulliganed, grade.total).then(setCrowd);
      else setCrowd(null);
    }
  }, [grade, deck, onFinish, bucket, s.mulliganed]);

  const act = (a: PracticeAction) => setS((cur) => apply(rules, cur, a));
  const trashTitle = (cost: DonCost) =>
    `Trash ${cost.trash} ${cost.trashEvent ? 'Event' : cost.trashTrait ? `{${cost.trashTrait}} card` : 'card'}${cost.trash > 1 ? 's' : ''} from your hand?`;

  const play = (id: string) => {
    const cost = playCost(rules, id);
    if (!cost || (cost.trash === 0 && !cost.restDon)) return act({ type: 'play', card: id, pay: true, trash: [] });
    const rest = [...s.hand];
    rest.splice(rest.indexOf(id), 1);
    const choices = cost.trash > 0 ? trashChoices(rules, rest, cost) : [[]];
    setPending({
      title: cost.trash > 0 ? trashTitle(cost) : `Rest ${cost.restDon} DON!! for its effect?`,
      choices,
      allowSkip: true,
      onPick: (trash) => act({ type: 'play', card: id, pay: trash !== null, trash: trash ?? [] }),
    });
  };

  const activate = (source: string, ability: number, cost: DonCost | null) => {
    if (!cost || cost.trash === 0) return act({ type: 'activate', source, ability, trash: [] });
    setPending({ title: trashTitle(cost), choices: trashChoices(rules, s.hand, cost), allowSkip: false, onPick: (trash) => trash && act({ type: 'activate', source, ability, trash }) });
  };

  const effectButtons = (source: string, abilities: PracticeRules['leaderAbilities']) =>
    abilities.map((ab, i) =>
      ab.timing === 'activateMain' ? (
        <button key={i} type="button" className="btn small" disabled={!canActivate(rules, s, source, i)} onClick={() => activate(source, i, ab.cost)}>
          Use effect
        </button>
      ) : null,
    );

  const turnOrder = s.goingFirst ? 'Going first' : 'Going second';

  return (
    <div className="page practice">
      <PageHeader title="Practice">
        <button type="button" className="btn ghost" onClick={onQuit}>
          {s.phase === 'done' ? 'Done' : 'Quit'}
        </button>
      </PageHeader>
      <p className="small">
        <strong>{deck.name}</strong> <span className="muted">· {rules.leader.name} · {turnOrder}</span>
      </p>

      {s.phase === 'decide' && (
        <section aria-label="Opening hand">
          <h2>Keep or mulligan?</h2>
          <p className="muted small">{turnOrder}: you'll have {s.goingFirst ? '1, 3 and 5' : '2, 4 and 6'} DON!! on turns 1–3. A mulligan shuffles the hand back and gives you a new one, which you must keep.</p>
          <div className="hand-cards">
            {s.hand.map((id, i) => (
              <PracticeCardView key={i} card={card(id)} />
            ))}
          </div>
          <div className="hand-actions">
            <button type="button" className="btn primary" onClick={() => setS(decide(rules, s, true))}>Keep</button>
            <button type="button" className="btn" onClick={() => setS(decide(rules, s, false))}>Mulligan</button>
          </div>
        </section>
      )}

      {s.phase === 'play' && (
        <section aria-label={`Turn ${s.turn}`}>
          <div className="practice-status">
            <h2>Turn {s.turn} of 3</h2>
            <span className="don-count" aria-label="DON!!">
              <strong>{s.donActive}</strong> active DON!! · {s.donRested} rested · {s.donDeck} in DON!! deck
            </span>
            <span className="muted small">
              {rules.life} Life · {deckInUseLeft(s)} in deck · {s.boardCost} cost on board
            </span>
          </div>
          {s.mulliganed && s.turn === 1 && <p className="muted small">You mulliganed: this is your new hand.</p>}
          <h3>Your board</h3>
          <div className="practice-board">
            <SlotView label="Leader" card={rules.leader as Card} actions={effectButtons('leader', rules.leaderAbilities)} />
            {s.stage && <SlotView label="Stage" card={card(s.stage.id)} rested={s.stage.rested} actions={effectButtons('stage', rules.abilities.get(s.stage.id) ?? [])} />}
            {s.characters.map((c, i) => {
              const first = s.characters.findIndex((x) => x.id === c.id) === i;
              return <SlotView key={i} card={card(c.id)} rested={c.rested} actions={first ? effectButtons(c.id, rules.abilities.get(c.id) ?? []) : null} />;
            })}
          </div>
          <h3>Your hand</h3>
          <div className="hand-cards">
            {s.hand.map((id, i) => {
              const why = cannotPlay(rules, s, id);
              return (
                <button key={i} type="button" className="practice-hand-card" disabled={why !== null} title={why ?? 'Play this card'} onClick={() => play(id)}>
                  <PracticeCardView card={card(id)} note={why ?? undefined} />
                </button>
              );
            })}
          </div>
          <div className="hand-actions">
            <button type="button" className="btn primary" onClick={() => act({ type: 'endTurn' })}>
              {s.turn >= 3 ? 'Finish and see your grade' : `End turn ${s.turn}`}
            </button>
          </div>
          <EffectsNote />
          {s.log.length > 0 && (
            <details className="practice-log">
              <summary>What you did</summary>
              <ol>
                {s.log.map((l, i) => (
                  <li key={i}>Turn {l.turn}: {describeAction(rules, l.action)}</li>
                ))}
              </ol>
            </details>
          )}
        </section>
      )}

      {s.phase === 'done' && grade && <Results rules={rules} state={s} grade={grade} bucket={bucket} crowd={crowd} onAgain={onAgain} onQuit={onQuit} />}

      {pending && (
        <Modal title={pending.title} onClose={() => setPending(null)}>
          <div className="hand-actions practice-choices">
            {pending.choices.map((trash, i) => (
              <button
                key={i}
                type="button"
                className="btn"
                onClick={() => {
                  pending.onPick(trash);
                  setPending(null);
                }}
              >
                {trash.length ? `Trash ${trash.map((id) => card(id)?.name ?? id).join(' and ')}` : 'Pay and use the effect'}
              </button>
            ))}
            {pending.allowSkip && (
              <button
                type="button"
                className="btn ghost"
                onClick={() => {
                  pending.onPick(null);
                  setPending(null);
                }}
              >
                Play without its effect
              </button>
            )}
          </div>
        </Modal>
      )}
    </div>
  );
}

function deckInUseLeft(s: PracticeState): number {
  return (s.mulliganed ? s.reshuffled : s.original).length - s.next;
}

function SlotView({ label, card, rested = false, actions }: { label?: string; card: Card | undefined; rested?: boolean; actions?: React.ReactNode }) {
  if (!card) return null;
  return (
    <figure className={`hand-card practice-slot${rested ? ' rested' : ''}`}>
      <PracticeCardView card={card} note={label ?? (rested ? 'Rested' : undefined)} />
      {actions}
    </figure>
  );
}

function PracticeCardView({ card, note }: { card: Card | undefined; note?: string }) {
  if (!card) return null;
  return (
    <span className="practice-card">
      <CardImage card={card} size="md" />
      {hasSimulatedDonEffect(card) && <span className="don-badge" title="Its DON!! effect is simulated">DON!!</span>}
      <span className="small practice-card-name">
        {note ? <strong>{note}</strong> : null}
        <span>{card.name}</span>
      </span>
    </span>
  );
}

function Results({
  rules,
  state,
  grade,
  bucket,
  crowd,
  onAgain,
  onQuit,
}: {
  rules: PracticeRules;
  state: PracticeState;
  grade: RoundGrade;
  bucket: string | null;
  crowd: PracticeStats | null | undefined;
  onAgain: () => void;
  onQuit: () => void;
}) {
  const card = (id: string) => rules.cards.get(id) as Card | undefined;
  const kept = !state.mulliganed;
  const verdict =
    grade.verdict === 'close'
      ? 'A close call: keeping and mulliganing were both fine.'
      : grade.verdict === 'right'
        ? kept
          ? 'Right call: the hand was better than this deck’s average hand.'
          : 'Right call: the hand was worse than this deck’s average hand.'
        : kept
          ? 'A mulligan was better: the hand was worse than this deck’s average hand.'
          : 'Keeping was better: the hand was better than this deck’s average hand.';
  const turns = [1, 2, 3].map((t) => ({
    turn: t,
    steps: grade.best.actions.filter((a) => a.turn === t && a.action.type !== 'endTurn').map((a) => describeAction(rules, a.action)),
  }));
  return (
    <section aria-label="Your grade" className="practice-results">
      <div className="practice-grade">
        <span className={`grade big grade-${grade.grade}`}>{grade.grade}</span>
        <div>
          <strong>{grade.total} / 100</strong>
          <p className="muted small">40% your Keep/Mulligan choice, 60% how you played.</p>
        </div>
      </div>

      <h3>Keep or mulligan: {grade.decisionScore} / 100</h3>
      <p>{verdict}</p>
      <p className="muted small">
        Your first hand scored {grade.handScore.toFixed(1)}; this deck's average hand scores {grade.averageScore.toFixed(1)}. (Score: the cost of Characters and Stages it can play on curve, plus counters and searchers, minus extra cards costing 5 or more.)
      </p>
      <div className="practice-crowd" aria-live="polite">
        <h4>How other players decided</h4>
        {bucket && <p className="muted small">Hands like this: {describeBucket(bucket)}.</p>}
        {crowd === undefined ? (
          <p className="muted small">Loading…</p>
        ) : crowd === null ? (
          <p className="muted small">Other players’ choices aren’t available right now.</p>
        ) : (
          statsSummary(crowd, kept).map((line, i) => <p key={i} className={i === 0 ? undefined : 'small'}>{line}</p>)
        )}
      </div>
      <h4>{kept ? 'If you had mulliganed, you would have drawn' : 'The hand you sent back'} <span className="muted small">(scores {grade.otherScore.toFixed(1)})</span></h4>
      <div className="hand-cards">
        {grade.otherHand.map((id, i) => (
          <PracticeCardView key={i} card={card(id)} />
        ))}
      </div>

      <h3>Your play: {grade.playScore} / 100</h3>
      <p>
        You put <strong>{grade.boardCost}</strong> cost of Characters and Stages on the board. The best line with the same draws puts <strong>{grade.best.boardCost}</strong>.
      </p>
      <h4>The best line</h4>
      <ol className="practice-best">
        {turns.map((t) => (
          <li key={t.turn}>
            <strong>Turn {t.turn}:</strong> {t.steps.length ? t.steps.join(', ') : 'nothing to play'}
          </li>
        ))}
      </ol>
      <p className="muted small">DON!! on the field at the end: {donOnField(state)}.</p>
      <div className="hand-actions">
        <button type="button" className="btn primary" onClick={onAgain}>Play again</button>
        <button type="button" className="btn" onClick={onQuit}>Change deck</button>
      </div>
    </section>
  );
}
