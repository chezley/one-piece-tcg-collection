import { useMemo, useState } from 'react';
import { CardImage, ColorDots, Empty, PageHeader } from '../components/ui';
import { hasTurnOrderData, LOW_SAMPLE_GAMES, matchupRows, META_SIZE, metaLeaders, type MatchupSplit, MIN_PLAY_SHARE, PRIOR_GAMES } from '../lib/matchups';
import { percent } from '../lib/playRates';
import { useStore } from '../state/Store';
import { BackButton } from './CardPage';
import { CREDITS } from '../lib/legal';
import { Credit } from './LegalPages';

/** Green when the row's Leader is favoured, red when it isn't; muted when the sample is small. */
export function WinCell({ split }: { split: MatchupSplit | null }) {
  if (!split || split.winRate === null) return <td className="mu-cell muted">–</td>;
  const tone = split.winRate >= 0.55 ? 'good' : split.winRate <= 0.45 ? 'bad' : '';
  const low = split.games < LOW_SAMPLE_GAMES;
  return (
    <td className={`mu-cell ${tone}${low ? ' low' : ''}`} title={`${split.wins}–${split.games - split.wins} in ${split.games} games${low ? ' (small sample)' : ''}`}>
      <strong>{percent(split.winRate)}</strong>
      <span className="muted small">{split.games}</span>
    </td>
  );
}

/** The current set's best 20 Leaders; tapping one shows its matchups against the other 19. */
export function MatchupsPage() {
  const { playRates, cardsById } = useStore();
  const meta = useMemo(() => metaLeaders(playRates, META_SIZE), [playRates]);
  const turnOrder = useMemo(() => hasTurnOrderData(playRates), [playRates]);
  const [open, setOpen] = useState<string | null>(null);
  const ids = meta.map((l) => l.id);

  return (
    <div className="page">
      <PageHeader title={`Matchups${playRates.set ? ` · ${playRates.set}` : ''}`} back={<BackButton />} />
      {meta.length === 0 ? (
        <Empty title="No matchup data yet">The daily refresh adds results from tournaments and OPTCGSim.</Empty>
      ) : (
        <>
          <p className="muted small">
            {playRates.set ?? 'Current set'} since {playRates.from}. The top {meta.length} Leaders by win rate adjusted for how often they
            were played (as if each also had {PRIOR_GAMES} games at 50%); Leaders under {percent(MIN_PLAY_SHARE)} of play are left
            out. Tap a Leader for its matchups.
          </p>
          <ol className="list mu-list">
            {meta.map((l, i) => {
              const card = cardsById.get(l.id);
              const expanded = open === l.id;
              return (
                <li key={l.id}>
                  <button type="button" className="list-row list-button" aria-expanded={expanded} onClick={() => setOpen(expanded ? null : l.id)}>
                    <span className="mu-rank muted">{i + 1}</span>
                    <span className="list-main">
                      {card && <CardImage card={card} size="sm" />}
                      <span className="list-text">
                        <strong>{card?.name ?? l.id}</strong>
                        <span className="muted small">
                          {card && <ColorDots colors={card.colors} />} {l.id}
                        </span>
                      </span>
                    </span>
                    <span className="muted small leader-lists">
                      <span>
                        <strong className="mu-wr">{percent(l.winRate)}</strong> wins
                      </span>
                      <span>
                        {percent(l.playShare)} play · {l.games} games
                      </span>
                    </span>
                    <span className={`mu-chevron${expanded ? ' open' : ''}`} aria-hidden="true">
                      ›
                    </span>
                  </button>
                  {expanded && (
                    <div className="mu-detail">
                      <table className="mu-table">
                        <thead>
                          <tr>
                            <th scope="col">vs</th>
                            <th scope="col">Overall</th>
                            <th scope="col">Going 1st</th>
                            <th scope="col">Going 2nd</th>
                          </tr>
                        </thead>
                        <tbody>
                          {matchupRows(playRates, l.id, ids).map((row) => {
                            const opp = cardsById.get(row.opponent);
                            return (
                              <tr key={row.opponent}>
                                <th scope="row" className="mu-opp">
                                  {opp && <CardImage card={opp} size="sm" />}
                                  <span className="list-text">
                                    <span className="mu-opp-name">{opp?.name ?? row.opponent}</span>
                                    <span className="muted small">{row.opponent}</span>
                                  </span>
                                </th>
                                <WinCell split={row.overall} />
                                <WinCell split={row.first} />
                                <WinCell split={row.second} />
                              </tr>
                            );
                          })}
                        </tbody>
                      </table>
                      <p className="muted small mu-note">
                        Win rate of {card?.name ?? l.id} and games played. Faded: under {LOW_SAMPLE_GAMES} games.
                        {!turnOrder && ' Going 1st / 2nd: none of the current sources record who went first yet.'}
                      </p>
                    </div>
                  )}
                </li>
              );
            })}
          </ol>
          <Credit>{CREDITS.playRates}</Credit>
        </>
      )}
    </div>
  );
}
