import { useMemo, useState } from 'react';
import { CardImage, Chip, COLOR_SWATCH, ColorDots, Modal } from '../components/ui';
import { sampleSize } from '../lib/playRates';
import { COLORS, type Card } from '../lib/types';
import { useStore } from '../state/Store';

/** Every Leader; the most-sampled (most-played) Leaders first. */
export function LeaderPicker({ onPick, onClose }: { onPick: (leader: Card) => void; onClose: () => void }) {
  const { catalog, playRates } = useStore();
  const [query, setQuery] = useState('');
  const [color, setColor] = useState<string | null>(null);
  const leaders = useMemo(
    () =>
      catalog.cards
        .filter((c) => c.category === 'Leader')
        .sort((a, b) => sampleSize(playRates, b.id) - sampleSize(playRates, a.id) || a.id.localeCompare(b.id)),
    [catalog.cards, playRates],
  );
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
      <ul className="list">
        {filtered.map((leader) => {
          const lists = sampleSize(playRates, leader.id);
          const stats = playRates.leaders[leader.id];
          return (
            <li key={leader.id}>
              <button type="button" className="list-row list-button" onClick={() => onPick(leader)}>
                <span className="list-main">
                  <CardImage card={leader} size="sm" />
                  <span className="list-text">
                    <strong>{leader.name}</strong>
                    <span className="muted small">
                      <ColorDots colors={leader.colors} /> {leader.id} · Life {leader.life ?? '-'} · {leader.power ?? '-'}
                    </span>
                  </span>
                </span>
                {lists > 0 && stats && (
                  <span className="muted small leader-lists" title={`${stats.tournamentDecks} tournament, ${stats.simDecks} OPTCGSim`}>
                    <span>{lists} lists</span>
                    <span>{stats.tournamentDecks} tourn. · {stats.simDecks} sim</span>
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
