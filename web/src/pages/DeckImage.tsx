import { useEffect, useState } from 'react';
import { COLOR_SWATCH, Modal } from '../components/ui';
import {
  badgeText,
  DECK_IMAGE_LAYOUTS,
  deckImageCaption,
  deckImageFileName,
  deckImageFrame,
  deckImageTiles,
  stripeSegments,
  type DeckImageLayout,
  type Rect,
} from '../lib/deckImage';
import { chosenPrinting } from '../lib/printings';
import { totalCards } from '../lib/deckRules';
import type { Card, Deck } from '../lib/types';
import { useStore } from '../state/Store';

const BACKGROUND = '#12151c';
const TEXT = '#ffffff';
const MUTED = '#a9b0bf';
const FONT = 'system-ui, -apple-system, "Segoe UI", Roboto, sans-serif';

/**
 * Share as image: draws the deck on a canvas (layout in lib/deckImage.ts) and
 * shares the PNG with the Web Share API where the browser can share files,
 * else downloads it. Art is mirrored on our own host, so the canvas isn't
 * tainted. Same picture as the iOS app's `DeckImageView` and Android's
 * `DeckImageRenderer`.
 */
export function DeckImage({
  deck,
  leader,
  deckLines,
  onClose,
}: {
  deck: Deck;
  leader: Card | null;
  deckLines: Array<{ card: Card; count: number }>;
  onClose: () => void;
}) {
  const { artIds } = useStore();
  // The deck can't change while the dialog is open: draw from what it was when opened
  // (the builder rebuilds `deckLines` on every render).
  const [snapshot] = useState(() => ({ deck, leader, deckLines }));
  const [layout, setLayout] = useState<DeckImageLayout>('landscape');
  const [image, setImage] = useState<{ blob: Blob; url: string } | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    let url: string | null = null;
    setImage(null);
    drawDeck(layout, snapshot.deck, snapshot.leader, snapshot.deckLines, artIds).then(
      (blob) => {
        if (cancelled) return;
        url = URL.createObjectURL(blob);
        setImage({ blob, url });
      },
      () => !cancelled && setMessage("Couldn't draw the picture."),
    );
    return () => {
      cancelled = true;
      if (url) URL.revokeObjectURL(url);
    };
  }, [layout, snapshot, artIds]);

  const fileName = deckImageFileName(deck.name, layout);
  const file = image ? new File([image.blob], fileName, { type: 'image/png' }) : null;
  const canShare = !!file && typeof navigator.canShare === 'function' && navigator.canShare({ files: [file] });

  const share = async () => {
    if (!file) return;
    try {
      await navigator.share({ files: [file], title: deck.name });
    } catch (e) {
      if ((e as DOMException)?.name !== 'AbortError') setMessage("Couldn't share the picture. Try Download instead.");
    }
  };
  const download = () => {
    if (!image) return;
    const a = document.createElement('a');
    a.href = image.url;
    a.download = fileName;
    a.click();
  };

  return (
    <Modal title="Share as image" onClose={onClose} wide>
      <div className="segmented" role="tablist">
        {(Object.keys(DECK_IMAGE_LAYOUTS) as DeckImageLayout[]).map((l) => (
          <button key={l} role="tab" aria-selected={layout === l} className={layout === l ? 'active' : ''} onClick={() => setLayout(l)}>
            {DECK_IMAGE_LAYOUTS[l].name}
          </button>
        ))}
      </div>
      <p className="muted small">{DECK_IMAGE_LAYOUTS[layout].hint}</p>
      <div className={`deck-image-preview ${layout}`}>
        {image ? <img src={image.url} alt={`${deck.name} as an image`} /> : <span className="muted">Drawing…</span>}
      </div>
      {message && <p className="small" role="status">{message}</p>}
      <div className="deck-image-actions">
        {canShare && (
          <button type="button" className="btn" onClick={share}>Share</button>
        )}
        <button type="button" className={canShare ? 'btn ghost' : 'btn'} onClick={download} disabled={!image}>Download</button>
      </div>
    </Modal>
  );
}

/** Draws the deck and resolves to a PNG. */
async function drawDeck(
  layout: DeckImageLayout,
  deck: Deck,
  leader: Card | null,
  deckLines: Array<{ card: Card; count: number }>,
  artIds: Set<string>,
): Promise<Blob> {
  const tiles = deckImageTiles(deck, deckLines);
  const frame = deckImageFrame(layout, tiles.length);
  const byId = new Map(deckLines.map((l) => [l.card.id, l.card]));
  const caption = deckImageCaption(deck.name, leader, totalCards(deck.cards));

  const canvas = document.createElement('canvas');
  canvas.width = frame.width;
  canvas.height = frame.height;
  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('No 2D canvas');

  // Load every picture at once; a missing one becomes a coloured tile.
  const printings = [...new Set([...(leader ? [chosenPrinting(deck, leader)] : []), ...tiles.map((t) => t.printing)])];
  const images = new Map<string, HTMLImageElement | null>(
    await Promise.all(printings.map(async (p) => [p, await loadArt(p, artIds)] as const)),
  );

  ctx.fillStyle = BACKGROUND;
  ctx.fillRect(0, 0, frame.width, frame.height);

  if (leader) {
    drawCard(ctx, leader, images.get(chosenPrinting(deck, leader)) ?? null, frame.leader, frame.leaderRadius);
  } else {
    roundRect(ctx, frame.leader, frame.leaderRadius);
    ctx.fillStyle = '#262b36';
    ctx.fill();
    drawCentred(ctx, 'No Leader', frame.leader, 32);
  }

  tiles.forEach((tile, i) => {
    const { rect, badge } = frame.tiles[i];
    const card = byId.get(tile.cardId);
    if (!card) return;
    drawCard(ctx, card, images.get(tile.printing) ?? null, rect, frame.tileRadius);
    ctx.beginPath();
    ctx.arc(badge.cx, badge.cy, badge.r, 0, Math.PI * 2);
    ctx.fillStyle = 'rgba(0, 0, 0, 0.82)';
    ctx.fill();
    ctx.lineWidth = Math.max(2, Math.floor(badge.r / 8));
    ctx.strokeStyle = TEXT;
    ctx.stroke();
    ctx.fillStyle = TEXT;
    ctx.font = `700 ${badge.fontSize}px ${FONT}`;
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText(badgeText(tile.copies), badge.cx, badge.cy + 1);
  });

  const colors = leader?.colors.length ? leader.colors : ['Black'];
  stripeSegments(frame.stripe, colors.length).forEach((seg, i) => {
    ctx.fillStyle = COLOR_SWATCH[colors[i]] ?? '#888';
    ctx.fillRect(seg.x, seg.y, seg.w, seg.h);
  });

  ctx.textBaseline = 'alphabetic';
  ctx.textAlign = 'left';
  ctx.fillStyle = TEXT;
  ctx.font = `700 ${frame.title.fontSize}px ${FONT}`;
  ctx.fillText(fit(ctx, caption.title, frame.title.maxWidth), frame.title.x, frame.title.baseline);
  ctx.fillStyle = MUTED;
  ctx.font = `500 ${frame.subtitle.fontSize}px ${FONT}`;
  ctx.fillText(fit(ctx, caption.subtitle, frame.subtitle.maxWidth), frame.subtitle.x, frame.subtitle.baseline);
  ctx.font = `500 ${frame.credit.fontSize}px ${FONT}`;
  ctx.textAlign = frame.credit.align;
  ctx.fillText(fit(ctx, caption.credit, frame.credit.maxWidth), frame.credit.x, frame.credit.baseline);

  return new Promise((resolve, reject) => canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('toBlob failed'))), 'image/png'));
}

/** The mirrored art of a printing (else of the standard art), or null when there is none or it fails. */
function loadArt(printing: string, artIds: Set<string>): Promise<HTMLImageElement | null> {
  const base = printing.replace(/_(p|r)\d+$/, '');
  const id = artIds.has(printing) ? printing : base;
  if (!artIds.has(id)) return Promise.resolve(null);
  return new Promise((resolve) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = () => resolve(null);
    img.src = new URL(`art/${id}.webp`, document.baseURI).href;
  });
}

function roundRect(ctx: CanvasRenderingContext2D, r: Rect, radius: number) {
  ctx.beginPath();
  ctx.roundRect(r.x, r.y, r.w, r.h, radius);
}

/** The card's art, cropped to fill `r`, or a tile in its colours with its name. */
function drawCard(ctx: CanvasRenderingContext2D, card: Card, img: HTMLImageElement | null, r: Rect, radius: number) {
  ctx.save();
  roundRect(ctx, r, radius);
  ctx.clip();
  if (img) {
    const scale = Math.max(r.w / img.naturalWidth, r.h / img.naturalHeight);
    const w = img.naturalWidth * scale;
    const h = img.naturalHeight * scale;
    ctx.drawImage(img, r.x + (r.w - w) / 2, r.y + (r.h - h) / 2, w, h);
  } else {
    const colors = card.colors.map((c) => COLOR_SWATCH[c] ?? '#888');
    const g = ctx.createLinearGradient(r.x, r.y, r.x + r.w, r.y + r.h);
    (colors.length ? colors : ['#888']).forEach((c, i, all) => g.addColorStop(all.length > 1 ? i / (all.length - 1) : 0, c));
    ctx.fillStyle = g;
    ctx.fillRect(r.x, r.y, r.w, r.h);
    drawCentred(ctx, card.name, r, Math.max(10, Math.floor(r.w / 9)));
  }
  ctx.restore();
}

function drawCentred(ctx: CanvasRenderingContext2D, text: string, r: Rect, size: number) {
  ctx.fillStyle = TEXT;
  ctx.font = `700 ${size}px ${FONT}`;
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  ctx.fillText(fit(ctx, text, r.w - 8), r.x + r.w / 2, r.y + r.h / 2);
}

/** `text`, shortened with an ellipsis to fit `maxWidth` in the current font. */
function fit(ctx: CanvasRenderingContext2D, text: string, maxWidth: number): string {
  if (ctx.measureText(text).width <= maxWidth) return text;
  let s = text;
  while (s.length > 1 && ctx.measureText(`${s}…`).width > maxWidth) s = s.slice(0, -1);
  return `${s.trimEnd()}…`;
}
