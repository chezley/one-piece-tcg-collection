import { useMemo, useState } from 'react';
import { CardImage, Modal } from '../components/ui';
import { LOW_SAMPLE_GAMES } from '../lib/matchups';
import { ANSWER_LABELS, matchupPrep, PREP_OPPONENTS, type Answer, type PrepCard } from '../lib/matchupPrep';
import { percent } from '../lib/playRates';
import type { Card } from '../lib/types';
import { useStore } from '../state/Store';
import { WinCell } from './MatchupsPage';

function prepCard(c: Card): PrepCard {
  return { id: c.id, category: c.category, cost: c.cost, power: c.power, effect: c.effect, trigger: c.trigger };
}

function answerText(a: Answer, name: string): string {
  return `${name} · ${ANSWER_LABELS[a.kind]}${a.restedOnly ? ' (if rested)' : ''}`;
}

/**
 * Matchup prep: the Leaders this deck is most likely to face, its record
 * against each, their key cards and which cards in the deck can deal with
 * them. Logic in lib/matchupPrep.ts. Same as the iOS app's `MatchupPrepView`
 * and Android's `MatchupPrepSheet`.
 */
export function MatchupPrep({ leader, cards, onClose }: { leader: Card; cards: Record<string, number>; onClose: () => void }) {
  const { playRates, cardsById } = useStore();
  const rows = useMemo(() => {
    const lookup = (id: string) => {
      const c = cardsById.get(id);
      return c ? prepCard(c) : undefined;
    };
    return matchupPrep(playRates, leader.id, [leader.id, ...Object.keys(cards)], lookup);
  }, [playRates, cardsById, leader.id, cards]);
  const [open, setOpen] = useState<string | null>(rows[0]?.opponent ?? null);
  const nameOf = (id: string) => cardsById.get(id)?.name ?? id;

  return (
    <Modal title="Matchup prep" onClose={onClose}>
      {rows.length === 0 ? (
        <p className="muted">No play-rate data yet. The daily refresh adds tournament and OPTCGSim results.</p>
      ) : (
        <>
          <p className="muted small">
            The {rows.length === PREP_OPPONENTS ? `${PREP_OPPONENTS} most played` : 'most played'} Leaders{playRates.set ? ` in ${playRates.set}` : ''}, your
            record against them, their key cards and the cards in this deck that can deal with each.
          </p>
          <ul className="list mu-list prep-list">
            {rows.map((row) => {
              const opp = cardsById.get(row.opponent);
              const expanded = open === row.opponent;
              const overall = row.record.overall;
              return (
                <li key={row.opponent}>
                  <button type="button" className="list-row list-button" aria-expanded={expanded} onClick={() => setOpen(expanded ? null : row.opponent)}>
                    <span className="list-main">
                      {opp && <CardImage card={opp} size="sm" />}
                      <span className="list-text">
                        <strong>{opp?.name ?? row.opponent}</strong>
                        <span className="muted small">
                          {row.opponent} · {percent(row.playShare)} of play
                        </span>
                      </span>
                    </span>
                    <span className="muted small leader-lists">
                      {overall.winRate === null ? (
                        <span>No games yet</span>
                      ) : (
                        <>
                          <span>
                            <strong className="mu-wr">{percent(overall.winRate)}</strong> wins
                          </span>
                          <span>{overall.games} games</span>
                        </>
                      )}
                    </span>
                    <span className={`mu-chevron${expanded ? ' open' : ''}`} aria-hidden="true">
                      ›
                    </span>
                  </button>
                  {expanded && (
                    <div className="mu-detail">
                      {(row.record.first || row.record.second) && (
                        <table className="mu-table prep-record">
                          <thead>
                            <tr>
                              <th scope="col">Overall</th>
                              <th scope="col">Going 1st</th>
                              <th scope="col">Going 2nd</th>
                            </tr>
                          </thead>
                          <tbody>
                            <tr>
                              <WinCell split={overall} />
                              <WinCell split={row.record.first} />
                              <WinCell split={row.record.second} />
                            </tr>
                          </tbody>
                        </table>
                      )}
                      {overall.winRate !== null && overall.games < LOW_SAMPLE_GAMES && (
                        <p className="muted small">Only {overall.games} games on record: treat the win rate with care.</p>
                      )}
                      <h3 className="prep-heading">Their key cards</h3>
                      {row.threats.length === 0 ? (
                        <p className="muted small">No decklists for this Leader yet.</p>
                      ) : (
                        <ul className="prep-threats">
                          {row.threats.map((t) => {
                            const c = cardsById.get(t.cardId);
                            return (
                              <li key={t.cardId} className="prep-threat">
                                {c && <CardImage card={c} size="sm" />}
                                <div className="list-text">
                                  <strong>{c?.name ?? t.cardId}</strong>
                                  <span className="muted small">
                                    {[c?.category, c?.cost != null ? `cost ${c.cost}` : null, c?.power != null ? `${c.power} power` : null].filter(Boolean).join(' · ')}
                                  </span>
                                  <span className="muted small">
                                    In {percent(t.rate)} of {row.lists} lists · {t.avgCopies.toFixed(1)} copies
                                  </span>
                                  {!t.answerable ? (
                                    <span className="muted small">Event: nothing to remove</span>
                                  ) : t.answers.length === 0 ? (
                                    <span className="small prep-none">No answer found in your deck</span>
                                  ) : (
                                    <span className="prep-answers">
                                      {t.answers.map((a) => (
                                        <span key={a.cardId} className={`prep-answer small${a.restedOnly ? ' rested' : ''}`}>
                                          {answerText(a, nameOf(a.cardId))}
                                        </span>
                                      ))}
                                    </span>
                                  )}
                                </div>
                              </li>
                            );
                          })}
                        </ul>
                      )}
                    </div>
                  )}
                </li>
              );
            })}
          </ul>
          <p className="muted small mu-note">
            Answers are a hint from simple rules over the card text (K.O., return to hand, bottom of deck, trash and rest effects by
            cost and power; Blockers against Rush). Conditions on your side (Leader, Life, DON!!) aren’t checked, and effects with
            limits the rules can’t read are left out.
          </p>
        </>
      )}
    </Modal>
  );
}
