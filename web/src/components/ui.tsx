import { useEffect, useRef, useState, type ReactNode } from 'react';
import type { Card } from '../lib/types';

export const COLOR_SWATCH: Record<string, string> = {
  Red: '#d64545',
  Green: '#2f9e5b',
  Blue: '#2f6fd6',
  Purple: '#8a4fd1',
  Black: '#3b3b44',
  Yellow: '#e0b100',
};

export function ColorDots({ colors }: { colors: string[] }) {
  return (
    <span className="dots" aria-label={colors.join(' and ')}>
      {colors.map((c) => (
        <span key={c} className="dot" style={{ background: COLOR_SWATCH[c] ?? '#888' }} />
      ))}
    </span>
  );
}

// Bandai's image host sends `Cross-Origin-Resource-Policy: same-site`, so
// browsers block its card art on any other site. Set VITE_CARD_IMAGE_BASE to
// a same-origin mirror or proxy (serving `<base>/<CARD-ID>.png`) to show art;
// otherwise cards render as colored tiles with their key stats.
const IMAGE_BASE: string | undefined = import.meta.env.VITE_CARD_IMAGE_BASE;

export function CardImage({ card, size = 'md' }: { card: Card; size?: 'sm' | 'md' | 'lg' }) {
  // Remember which card failed (not a boolean) so a fast error isn't reset by an effect.
  const [failedId, setFailedId] = useState<string | null>(null);
  const src = IMAGE_BASE ? `${IMAGE_BASE.replace(/\/$/, '')}/${card.id}.png` : null;
  const colors = card.colors.map((c) => COLOR_SWATCH[c] ?? '#888');
  const bg = colors.length > 1 ? `linear-gradient(135deg, ${colors.join(', ')})` : colors[0] ?? '#888';
  return (
    <div className={`card-img card-img-${size}`} style={{ background: bg }}>
      {src && failedId !== card.id ? (
        <img src={src} alt={card.name} loading="lazy" onError={() => setFailedId(card.id)} />
      ) : (
        <div className="card-tile" role="img" aria-label={card.name}>
          <span className="tile-cost">{card.cost ?? card.life ?? ''}</span>
          {size !== 'sm' && <span className="tile-name">{card.name}</span>}
          {size !== 'sm' && (
            <span className="tile-power">
              {[card.category, card.power].filter((x) => x !== null).join(' · ')}
            </span>
          )}
        </div>
      )}
    </div>
  );
}

export function Chip({
  active,
  onClick,
  children,
  tint,
}: {
  active: boolean;
  onClick: () => void;
  children: ReactNode;
  tint?: string;
}) {
  return (
    <button
      type="button"
      className={`chip${active ? ' active' : ''}`}
      style={tint && active ? { borderColor: tint, background: `${tint}33` } : undefined}
      aria-pressed={active}
      onClick={onClick}
    >
      {tint && <span className="dot" style={{ background: tint }} />}
      {children}
    </button>
  );
}

export function Stepper({
  value,
  onDecrement,
  onIncrement,
  canIncrement = true,
  label,
}: {
  value: number;
  onDecrement: () => void;
  onIncrement: () => void;
  canIncrement?: boolean;
  label: string;
}) {
  return (
    <div className="stepper" role="group" aria-label={label}>
      <button type="button" onClick={onDecrement} disabled={value === 0} aria-label={`Remove one ${label}`}>
        −
      </button>
      <span className="stepper-value">{value}</span>
      <button type="button" onClick={onIncrement} disabled={!canIncrement} aria-label={`Add one ${label}`}>
        +
      </button>
    </div>
  );
}

export function Empty({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="empty">
      <h2>{title}</h2>
      {children && <p>{children}</p>}
    </div>
  );
}

export function PageHeader({ title, children, back }: { title: string; children?: ReactNode; back?: ReactNode }) {
  return (
    <header className="page-header">
      {back}
      <h1>{title}</h1>
      <div className="page-actions">{children}</div>
    </header>
  );
}

export function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', onKey);
    const overflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    return () => {
      window.removeEventListener('keydown', onKey);
      document.body.style.overflow = overflow;
    };
  }, [onClose]);
  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" role="dialog" aria-modal="true" aria-label={title} onClick={(e) => e.stopPropagation()}>
        <div className="modal-head">
          <h2>{title}</h2>
          <button type="button" className="btn ghost" onClick={onClose}>
            Cancel
          </button>
        </div>
        <div className="modal-body">{children}</div>
      </div>
    </div>
  );
}

/** Renders a long list in pages as the user scrolls, so 3,000 cards stay fast. */
export function useIncremental<T>(items: T[], pageSize = 60) {
  const [count, setCount] = useState(pageSize);
  const sentinel = useRef<HTMLDivElement>(null);
  useEffect(() => {
    setCount(pageSize);
  }, [items, pageSize]);
  useEffect(() => {
    const node = sentinel.current;
    if (!node || count >= items.length) return;
    const io = new IntersectionObserver(
      (entries) => entries.some((e) => e.isIntersecting) && setCount((c) => c + pageSize),
      { rootMargin: '600px' },
    );
    io.observe(node);
    return () => io.disconnect();
  }, [count, items.length, pageSize]);
  return { visible: items.slice(0, count), more: count < items.length, sentinel };
}
