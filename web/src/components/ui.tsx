import { useEffect, useRef, useState, type ReactNode } from 'react';
import { formatGrading, gradeLabel, type Grading } from '../lib/grading';
import type { Card } from '../lib/types';
import { RARITY_LABELS, toggleRarity } from '../lib/search';
import { useStore } from '../state/Store';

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

export function CardImage({
  card,
  size = 'md',
  printing,
  grading,
}: {
  card: Card;
  size?: 'sm' | 'md' | 'lg';
  /** Alternate-art printing to show (`OP01-001_p1`); defaults to the standard art. */
  printing?: string;
  /** A graded copy: shows its slab badge ("PSA 10") on the image. */
  grading?: Grading;
}) {
  // Remember which image failed (not a boolean) so a fast error isn't reset by an effect.
  const [failedId, setFailedId] = useState<string | null>(null);
  const { artIds } = useStore();
  // Art is mirrored onto our own host at deploy time: Bandai's server blocks
  // its images on other sites. Cards without art fall back to a colored tile;
  // an alternate art that wasn't mirrored falls back to the standard art.
  const imageId = printing && artIds.has(printing) ? printing : card.id;
  const src = artIds.has(imageId) ? `art/${imageId}.webp` : null;
  const colors = card.colors.map((c) => COLOR_SWATCH[c] ?? '#888');
  const bg = colors.length > 1 ? `linear-gradient(135deg, ${colors.join(', ')})` : colors[0] ?? '#888';
  return (
    <div className={`card-img card-img-${size}`} style={{ background: bg }}>
      {src && failedId !== imageId ? (
        <img src={src} alt={card.name} loading="lazy" onError={() => setFailedId(imageId)} />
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
      {grading && <GradeBadge grading={grading} />}
    </div>
  );
}

/** A small slab-style badge: "PSA 10", with the grade's name as its tooltip. */
export function GradeBadge({ grading, inline = false }: { grading: Grading; inline?: boolean }) {
  const label = gradeLabel(grading);
  const text = formatGrading(grading);
  return (
    <span className={`grade-badge${inline ? ' inline' : ''}${grading.blackLabel ? ' black-label' : ''}`} title={label ? `${text} · ${label}` : text}>
      {text}
    </span>
  );
}

/**
 * Multi-select rarity chips: tap rarities to show only those (none = all).
 * Used by Browse, My Collection and the deck builder; iOS `RarityChips`,
 * Android `RarityChips`.
 */
export function RarityChips({
  options,
  selected,
  onChange,
}: {
  options: readonly string[];
  selected: readonly string[];
  onChange: (next: string[]) => void;
}) {
  if (options.length < 2) return null;
  return (
    <div className="chips" role="group" aria-label="Rarity">
      {options.map((r) => (
        <Chip key={r} active={selected.includes(r)} onClick={() => onChange(toggleRarity(selected, r))}>
          <span title={RARITY_LABELS[r] ?? r}>{r === 'SP CARD' ? 'SP' : r}</span>
        </Chip>
      ))}
      {selected.length > 0 && (
        <button type="button" className="btn ghost small" onClick={() => onChange([])}>
          All rarities
        </button>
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
  canDecrement = value > 0,
  label,
  total,
}: {
  value: number;
  /** Shown in brackets after the value, e.g. a card's copies across all its entries. */
  total?: number;
  onDecrement: () => void;
  onIncrement: () => void;
  canIncrement?: boolean;
  /** Defaults to "the value isn't 0". */
  canDecrement?: boolean;
  label: string;
}) {
  return (
    <div className="stepper" role="group" aria-label={label}>
      <button type="button" onClick={onDecrement} disabled={!canDecrement} aria-label={`Remove one ${label}`} data-key-remove>
        −
      </button>
      <span className="stepper-value">{value}</span>
      {total !== undefined && (
        <span className="stepper-total" title={`${total} in total`} aria-label={`${total} in total`}>
          ({total})
        </span>
      )}
      <button type="button" onClick={onIncrement} disabled={!canIncrement} aria-label={`Add one ${label}`} data-key-add>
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

/**
 * Page actions: inline buttons on desktop, collapsed into a "⋯" menu on
 * phones so a long page title keeps its width (like the iOS ellipsis menu).
 */
export function ActionMenu({ label = 'More actions', children }: { label?: string; children: ReactNode }) {
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!open) return;
    const close = (e: Event) => {
      if (e instanceof KeyboardEvent ? e.key === 'Escape' : !root.current?.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener('pointerdown', close);
    document.addEventListener('keydown', close);
    return () => {
      document.removeEventListener('pointerdown', close);
      document.removeEventListener('keydown', close);
    };
  }, [open]);
  return (
    <div className="action-menu" ref={root}>
      <button
        type="button"
        className="btn ghost action-toggle"
        aria-label={label}
        aria-haspopup="true"
        aria-expanded={open}
        onClick={() => setOpen((o) => !o)}
      >
        ⋯
      </button>
      {/* Any click on an item runs it and closes the menu. */}
      <div className={`action-items${open ? ' open' : ''}`} onClick={() => setOpen(false)}>
        {children}
      </div>
    </div>
  );
}

export function Modal({
  title,
  onClose,
  children,
  wide = false,
}: {
  title: string;
  onClose: () => void;
  children: ReactNode;
  /** A larger sheet on desktop, for card details: bigger art and room for every stat. */
  wide?: boolean;
}) {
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
      <div className={wide ? 'modal wide' : 'modal'} role="dialog" aria-modal="true" aria-label={title} onClick={(e) => e.stopPropagation()}>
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
