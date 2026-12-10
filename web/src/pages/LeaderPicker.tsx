import { useMemo, useState } from 'react';
import { CardImage, Chip, COLOR_SWATCH, ColorDots, Modal } from '../components/ui';
import { appearances, percent, sortLeadersByPlayRate, winRate } from '../lib/playRates';
import { COLORS, type Card } from '../lib/types';
import { useStore } from '../state/Store';

/** Every Leader; the most-sampled (most-played) Leaders first. */
export function LeaderPicker({
  onPick,
  onClose,
  refusal,
}: {
  onPick: (leader: Card) => void;
  onClose: () => void;
  /**
   * Why a Leader can't be picked (e.g. banned or rotated out in a tournament deck): such Leaders
   * are marked with `label` ("Banned", "Rotated out") and explain why when tapped.
   */
  refusal?: (leader: Card) => { label: string; message: string } | null;
}) {
  const { catalog, playRates } = useStore();
  const [query, setQuery] = useState('');
  const [refused, setRefused] = useState<string | null>(null);
  const [color, setColor] = useState<string | null>(null);
  // Most-played Leaders first, counting every appearance (also leader-only events).
  const leaders = useMemo(() => {
    const all = catalog.cards.filter((c) => c.category === 'Leader');
    const byId = new Map(all.map((c) => [c.id, c]));
    return sortLeadersByPlayRate(playRates, [...byId.keys()]).map((id) => byId.get(id)!);
  }, [catalog.cards, playRates]);
  const q = query.trim().toLowerCase();
  const filtered = leaders.filter(
    (l) => (!color || l.colors.includes(color)) && (!q || l.name.toLowerCase().includes(q) || l.id.toLowerCase().includes(q)),
  );

  return (
    <Modal title="Choose a Leader" onClose={onClose}>
      <input className="search" type="search" placeholder="Leader name or number" value={query} onChange={(e) => setQuery(e.target.value)} autoFocus aria-label="Search Leaders" />
      <div className="chips">
        <Chip active={color === null} onClick={() => setColor(null)}>All colors</Chip>
        {COLORS.map((c) => (
          <Chip key={c} tint={COLOR_SWATCH[c]} active={color === c} onClick={() => setColor(color === c ? null : c)}>
            {c}
          </Chip>
        ))}
      </div>
      {refused && <p className="error-text" role="alert">{refused}</p>}
      <ul className="list">
        {filtered.map((leader) => {
          const why = refusal?.(leader) ?? null;
          const played = appearances(playRates, leader.id);
          const stats = playRates.leaders[leader.id];
          const wr = stats ? winRate(stats) : null;
          return (
            <li key={leader.id}>
              <button type="button" className="list-row list-button" onClick={() => (why ? setRefused(why.message) : onPick(leader))}>
                <span className="list-main">
                  <CardImage card={leader} size="sm" />
                  <span className="list-text">
                    <strong>
                      {leader.name}
                      {why && <span className="banned-tag">{why.label}</span>}
                    </strong>
                    <span className="muted small">
                      <ColorDots colors={leader.colors} /> {leader.id} · Life {leader.life ?? '-'} · {leader.power ?? '-'}
                    </span>
                  </span>
                </span>
                {played > 0 && stats && (
                  <span
                    className="muted small leader-lists"
                    title={`${stats.tournamentEntries ?? stats.tournamentDecks} tournament, ${stats.simEntries ?? stats.simDecks} OPTCGSim`}
                  >
                    <span>
                      {played} played{wr !== null && ` · ${percent(wr)} wins`}
                    </span>
                    <span>
                      {stats.tournamentEntries ?? stats.tournamentDecks} tourn. · {stats.simEntries ?? stats.simDecks} sim
                    </span>
                  </span>
                )}
              </button>
            </li>
          );
        })}
      </ul>
    </Modal>
  );
}
