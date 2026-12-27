// Collection → Scan: add cards by pointing the camera at them. Same screen as
// ScanView.swift (iOS, AVFoundation + Vision) and ScanScreen.kt (Android, CameraX + ML Kit).
//
// On a phone it opens the rear camera and reads the card number with
// tesseract.js (self-hosted in public/ocr, loaded only on this page). On a
// computer it first shows a QR code for <this site>/scan: the phone opens the
// LogPoseDeck app's scanner when the app is installed (Universal Links / App
// Links, served by worker/appLinks.ts), else this page in its browser.
//
// A PSA slab's cert number is looked up online (lib/certLookup.ts, through
// worker/cert.ts): PSA's answer sets the grade, the card and narrows the art.
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import qrcode from 'qrcode-generator';
import { Icon } from '../components/Icon';
import { CardImage, Chip, GradeBadge, Modal, PageHeader } from '../components/ui';
import { guideRect, pickArt, scanDescriptors, artDescriptor, watchView, type Rect } from '../lib/artMatch';
import { ScanStabilizer, confirmIds, matchCardIds, parseSlabLabel, scanTallyLabel, showsName, slabGrading } from '../lib/cardScan';
import { canLookUpCert, certCardId, certGrading, certPrintingChoice, certSummary, lookUpCert, type CertInfo } from '../lib/certLookup';
import { addOwnedCopies } from '../lib/collection';
import { addGradedCopy, gradedEntryKey, setGradedQuantity, type Grading } from '../lib/grading';
import { printingLabel, printingsOf } from '../lib/printings';
import type { Card, OwnedCard } from '../lib/types';
import { useStore } from '../state/Store';
import { GradingForm, emptyDraft, toDraft } from './GradedCopies';

type ScanMode = 'single' | 'continuous';

const artCache = new Map<string, Promise<number[] | null>>();
/** Cert lookups of this visit, so a slab held in view is looked up once. */
const certCache = new Map<string, Promise<CertInfo | null>>();

function cachedCertLookup(certNumber: string): Promise<CertInfo | null> {
  let cached = certCache.get(certNumber);
  if (!cached) {
    cached = lookUpCert(certNumber);
    certCache.set(certNumber, cached);
    // A failed lookup (offline, PSA's daily limit) may work next time.
    void cached.then((info) => info === null && certCache.delete(certNumber));
  }
  return cached;
}

/** The art-match descriptor of a printing's mirrored art (`art/<printing>.webp`), or null without art. */
function artReference(printing: string, artIds: Set<string>): Promise<number[] | null> {
  if (!artIds.has(printing)) return Promise.resolve(null);
  let cached = artCache.get(printing);
  if (!cached) {
    cached = new Promise<number[] | null>((resolve) => {
      const img = new Image();
      img.onload = () => {
        const c = document.createElement('canvas');
        c.width = img.naturalWidth;
        c.height = img.naturalHeight;
        const ctx = c.getContext('2d');
        if (!ctx || !c.width) return resolve(null);
        ctx.drawImage(img, 0, 0);
        resolve(artDescriptor(ctx.getImageData(0, 0, c.width, c.height)));
      };
      img.onerror = () => resolve(null);
      img.src = `art/${printing}.webp`;
    });
    artCache.set(printing, cached);
  }
  return cached;
}

/** A card added by this scanning session, for the tally and its undo. */
interface TallyEntry {
  n: number;
  card: Card;
  printing: string;
  grading?: Grading;
}

/** A read waiting for the user to confirm (single mode). */
interface Pending {
  card: Card;
  grading: Grading | null;
  /** The closest art, preselected. */
  printing: string;
  /** What PSA says about the slab's cert, when it was looked up. */
  cert: CertInfo | null;
}

/** The address the QR code holds: a real path, so app links can match it (see worker/appLinks.ts). */
export const scanUrl = (origin: string) => `${origin}/scan`;

/** Phones and tablets scan here; computers get the QR hand-off first. */
const isHandheld = () =>
  typeof window !== 'undefined' && window.matchMedia?.('(pointer: coarse)').matches && /Android|iPhone|iPad|Mobile/i.test(navigator.userAgent);

export function ScanPage() {
  const [useThisCamera, setUseThisCamera] = useState(isHandheld);
  return (
    <div className="page">
      <PageHeader
        title="Scan cards"
        back={
          // A link, not history: from the QR code this page is the first one.
          <Link to="/collection" className="btn ghost back" aria-label="Back to Collection">
            <Icon name="back" />
          </Link>
        }
      />
      {useThisCamera ? <Scanner /> : <QrHandOff onUseThisCamera={() => setUseThisCamera(true)} />}
    </div>
  );
}

function QrHandOff({ onUseThisCamera }: { onUseThisCamera: () => void }) {
  const url = scanUrl(window.location.origin);
  const svg = useMemo(() => {
    const qr = qrcode(0, 'M');
    qr.addData(url);
    qr.make();
    return qr.createSvgTag({ cellSize: 6, margin: 2, scalable: true });
  }, [url]);
  return (
    <section className="scan-qr">
      <div className="scan-qr-code" role="img" aria-label={`QR code for ${url}`} dangerouslySetInnerHTML={{ __html: svg }} />
      <div>
        <h2>Scan this with your phone</h2>
        <p>
          It opens the scanner in the LogPoseDeck app, or in your phone's browser if the app isn't installed. Point the camera at a card
          and it's added to the collection on that phone.
        </p>
        <p className="muted small">Sign in on both to see scanned cards here: account sync carries them over.</p>
        <p className="muted small">{url}</p>
        <button type="button" className="btn" onClick={onUseThisCamera}>
          Use this computer's camera instead
        </button>
      </div>
    </section>
  );
}

type CameraState = 'starting' | 'loading' | 'scanning' | 'paused' | 'denied' | 'unavailable';

interface OcrWorker {
  recognize: (image: HTMLCanvasElement) => Promise<{ data: { text: string } }>;
  setParameters: (params: Record<string, string>) => Promise<unknown>;
  terminate: () => Promise<unknown>;
}

/**
 * The card-number corner of the guide (right 45%, bottom 16%), enlarged,
 * greyscale and contrast-stretched as dark text on light. Read on its own,
 * the small number comes through far more often than in the whole frame.
 */
function numberCorner(source: HTMLCanvasElement, guide: { x: number; y: number; width: number; height: number }): HTMLCanvasElement {
  const rx = guide.x + guide.width * 0.55;
  const ry = guide.y + guide.height * 0.84;
  const rw = guide.width * 0.45;
  const rh = guide.height * 0.16;
  const out = document.createElement('canvas');
  out.width = 1200;
  out.height = Math.max(1, Math.round((rh * 1200) / Math.max(1, rw)));
  const g = out.getContext('2d');
  if (!g) return out;
  g.drawImage(source, rx, ry, rw, rh, 0, 0, out.width, out.height);
  const img = g.getImageData(0, 0, out.width, out.height);
  const d = img.data;
  let lo = 255;
  let hi = 0;
  let sum = 0;
  for (let i = 0; i < d.length; i += 4) {
    const v = 0.299 * d[i] + 0.587 * d[i + 1] + 0.114 * d[i + 2];
    d[i] = v;
    sum += v;
    if (v < lo) lo = v;
    if (v > hi) hi = v;
  }
  const invert = sum / (d.length / 4) < 128;
  const span = Math.max(1, hi - lo);
  for (let i = 0; i < d.length; i += 4) {
    let v = ((d[i] - lo) * 255) / span;
    if (invert) v = 255 - v;
    d[i] = d[i + 1] = d[i + 2] = v;
  }
  g.putImageData(img, 0, 0);
  return out;
}

function Scanner() {
  const { catalog, cardsById, artIds, owned, addOwnedCopies: addCopies, editCollection } = useStore();
  const catalogIds = useMemo(() => new Set(catalog.cards.map((c) => c.id)), [catalog]);
  const [mode, setMode] = useState<ScanMode>('single');
  const [state, setState] = useState<CameraState>('starting');
  const [pending, setPending] = useState<Pending | null>(null);
  const [tally, setTally] = useState<TallyEntry[]>([]);
  const [notice, setNotice] = useState<string | null>(null);
  const videoRef = useRef<HTMLVideoElement>(null);
  const stabilizer = useRef(new ScanStabilizer(2, 3));
  // The latest values for the recognition loop, which outlives renders. The
  // store's functions are read from here too: they change with every collection
  // change, and the camera effect must not restart (camera and OCR torn down)
  // each time a card is added.
  const latest = useRef({ mode, pending, owned, addCopies, editCollection });
  latest.current = { mode, pending, owned, addCopies, editCollection };
  const counter = useRef(0);

  /** Adds a scan; false when that slab (same cert number) is already in the collection. Stable across renders. */
  const add = useCallback((card: Card, printing: string, grading: Grading | null): boolean => {
    const { owned: current, addCopies: addRaw, editCollection: edit } = latest.current;
    if (grading) {
      if (addGradedCopy(current, card.id, grading, printing) === current) return false;
      edit((o) => addGradedCopy(o, card.id, grading, printing));
    } else {
      addRaw(card.id, 1, printing);
    }
    setTally((t) => [{ n: ++counter.current, card, printing, grading: grading ?? undefined }, ...t]);
    return true;
  }, []);

  const undo = (entry: TallyEntry) => {
    if (entry.grading) {
      const probe: OwnedCard = { cardId: entry.card.id, condition: 'Near Mint', quantity: 1, dateAdded: '', grading: entry.grading };
      if (entry.printing !== entry.card.id) probe.printing = entry.printing;
      const key = gradedEntryKey(probe);
      editCollection((o) => {
        const e = o.find((x) => x.grading && gradedEntryKey(x) === key);
        return e ? setGradedQuantity(o, key, e.quantity - 1) : o;
      });
    } else {
      editCollection((o) => addOwnedCopies(o, entry.card.id, -1, entry.printing));
    }
    setTally((t) => t.filter((x) => x !== entry));
  };

  // Camera and text recognition.
  useEffect(() => {
    let stopped = false;
    let stream: MediaStream | null = null;
    let worker: OcrWorker | null = null;
    let numberWorker: OcrWorker | null = null;
    const canvas = document.createElement('canvas');

    const handleText = async (text: string) => {
      const { ids, sure } = confirmIds(matchCardIds(text, catalogIds), text, (x) => cardsById.get(x)?.name);
      const last = cardsById.get(stabilizer.current.lockedId ?? '');
      const id = stabilizer.current.push(ids, showsName(text, last?.name), sure);
      if (!id || latest.current.pending) return;
      const card = cardsById.get(id);
      if (!card) return;
      // This frame, before anything is waited for: the canvas gets the next one.
      const video = videoRef.current;
      const frame = canvas.getContext('2d')?.getImageData(0, 0, canvas.width, canvas.height);
      const rect = guideRect(canvas.width, canvas.height, video?.clientWidth || canvas.width, video?.clientHeight || canvas.height);
      const resolved = resolve(card, text, frame, rect);
      // Continuous mode goes on reading while the art is worked out.
      if (latest.current.mode === 'continuous') resolved.catch(() => setNotice(`${id} couldn't be added. Scan it again.`));
      else await resolved;
    };

    /** Works out a read card's grading and art, then adds it or asks. */
    const resolve = async (read: Card, text: string, frame: ImageData | undefined, rect: Rect) => {
      let card = read;
      const slab = parseSlabLabel(text);
      let grading = slab ? slabGrading(slab) : null;
      // A PSA slab: PSA's records give the grade, the card and the art's variety (lib/certLookup.ts);
      // without them, the variety printed on the label narrows the art.
      const cert = canLookUpCert(slab) ? await cachedCertLookup(slab!.certNumber!) : null;
      if (stopped) return;
      if (cert) {
        grading = certGrading(cert, slab);
        const certCard = cardsById.get(certCardId(cert, catalogIds) ?? '');
        if (certCard) card = certCard;
      }
      const choice = certPrintingChoice(card, cert, slab);
      // Which art: compare the card in the guide with each printing's art (lib/artMatch.ts).
      const scans = frame ? scanDescriptors(frame, rect, slab !== null) : [];
      const refs = await Promise.all(choice.printings.map(async (p, _, all) => ({ printing: p, descriptor: all.length > 1 ? await artReference(p, artIds) : null })));
      if (stopped) return;
      const pick = choice.certain ? { printing: choice.printings[0], confident: true } : pickArt(refs, scans);
      if (pick.confident || latest.current.mode === 'continuous') {
        // Sure of the art (or continuous mode, which never stops to ask): add it straight away.
        const printing = pick.printing ?? card.id;
        if (!add(card, printing, grading)) setNotice(`${scanTallyLabel(printing, grading ?? undefined)} is already in your collection.`);
        else setNotice(null);
        navigator.vibrate?.(40);
      } else {
        setPending({ card, grading, printing: pick.printing ?? choice.printings[0] ?? card.id, cert });
        setState('paused');
      }
    };

    // The picture, more often than text can be read: notices another copy put on top of the last.
    const small = document.createElement('canvas');
    const watchTimer = setInterval(() => {
      const video = videoRef.current;
      if (!video || video.readyState < 2 || !video.videoWidth || latest.current.pending || stabilizer.current.lockedId === null) return;
      small.width = 240;
      small.height = Math.round((240 * video.videoHeight) / video.videoWidth);
      const ctx = small.getContext('2d', { willReadFrequently: true });
      if (!ctx) return;
      ctx.drawImage(video, 0, 0, small.width, small.height);
      const rect = guideRect(small.width, small.height, video.clientWidth || small.width, video.clientHeight || small.height);
      stabilizer.current.see(watchView(ctx.getImageData(0, 0, small.width, small.height), rect));
    }, 60);

    // The whole frame's text (a slab's label) for the number it was read with: while that number
    // stays, reading its corner again is enough. Not kept for a slab: the next may be another cert.
    let known: { id: string; text: string } | null = null;
    const readText = async (whole: OcrWorker, number: OcrWorker, corner: HTMLCanvasElement): Promise<string> => {
      if (known) {
        const text = (await number.recognize(corner)).data.text;
        if (matchCardIds(text, catalogIds)[0] === known.id) return `${known.text}\n${text}`;
        known = null;
        return `${(await whole.recognize(canvas)).data.text}\n${text}`;
      }
      const [w, n] = await Promise.all([whole.recognize(canvas), number.recognize(corner)]);
      const id = matchCardIds(n.data.text, catalogIds)[0];
      if (id && !parseSlabLabel(w.data.text)) known = { id, text: w.data.text };
      return `${w.data.text}\n${n.data.text}`;
    };

    const loop = async () => {
      while (!stopped) {
        const video = videoRef.current;
        if (!worker || !numberWorker || !video || latest.current.pending || video.readyState < 2) {
          await new Promise((r) => setTimeout(r, 300));
          continue;
        }
        // Up to 1600 px wide: the card number is small.
        const scale = Math.min(1, 1600 / video.videoWidth);
        canvas.width = Math.round(video.videoWidth * scale);
        canvas.height = Math.round(video.videoHeight * scale);
        canvas.getContext('2d')?.drawImage(video, 0, 0, canvas.width, canvas.height);
        try {
          const rect = guideRect(canvas.width, canvas.height, video.clientWidth || canvas.width, video.clientHeight || canvas.height);
          const text = await readText(worker, numberWorker, numberCorner(canvas, rect));
          if (!stopped) await handleText(text);
        } catch {
          await new Promise((r) => setTimeout(r, 500));
        }
      }
    };

    (async () => {
      if (!navigator.mediaDevices?.getUserMedia) {
        setState('unavailable');
        return;
      }
      try {
        stream = await navigator.mediaDevices.getUserMedia({
          video: { facingMode: { ideal: 'environment' }, width: { ideal: 1920 }, height: { ideal: 1080 } },
          audio: false,
        });
      } catch (e) {
        setState((e as DOMException)?.name === 'NotAllowedError' ? 'denied' : 'unavailable');
        return;
      }
      if (stopped) {
        stream.getTracks().forEach((t) => t.stop());
        return;
      }
      if (videoRef.current) {
        videoRef.current.srcObject = stream;
        await videoRef.current.play().catch(() => undefined);
      }
      setState('loading');
      const base = new URL('ocr/', document.baseURI).href;
      const { createWorker } = await import('tesseract.js');
      const options = { workerPath: `${base}worker.min.js`, corePath: base, langPath: base.replace(/\/$/, ''), gzip: true };
      // One worker reads the whole frame (number and slab label), one just the number corner.
      const [w1, w2] = (await Promise.all([createWorker('eng', 1 /* LSTM only */, options), createWorker('eng', 1, options)])) as unknown as OcrWorker[];
      worker = w1;
      numberWorker = w2;
      await numberWorker.setParameters({ tessedit_char_whitelist: 'ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-', tessedit_pageseg_mode: '11' });
      if (stopped) {
        void worker.terminate();
        void numberWorker.terminate();
        return;
      }
      setState('scanning');
      void loop();
    })().catch(() => !stopped && setState('unavailable'));

    return () => {
      stopped = true;
      clearInterval(watchTimer);
      stream?.getTracks().forEach((t) => t.stop());
      void worker?.terminate();
      void numberWorker?.terminate();
    };
  }, [catalogIds, cardsById, artIds, add]);

  const closePending = () => {
    setPending(null);
    stabilizer.current.reset();
    setState('scanning');
  };

  return (
    <>
      <div className="chips" role="group" aria-label="Scan mode">
        <Chip active={mode === 'single'} onClick={() => setMode('single')}>
          One at a time
        </Chip>
        <Chip active={mode === 'continuous'} onClick={() => setMode('continuous')}>
          Continuous
        </Chip>
      </div>
      <p className="muted small">
        {mode === 'single'
          ? 'Fit the card in the frame with its number (bottom right, e.g. OP05-119) sharp. It’s added in the art it shows; when the art isn’t clear, you’re asked.'
          : 'Show the cards one after another, or put each on top of the last: each is added in the closest art, without asking, also when it’s the same card again.'}{' '}
        Graded slabs are read from the label; PSA cert numbers are checked online.
      </p>
      <div className="scan-camera">
        <video ref={videoRef} playsInline muted aria-label="Camera" />
        <div className="scan-frame" aria-hidden />
        <p className="scan-status" role="status">
          {state === 'starting' && 'Starting the camera…'}
          {state === 'loading' && 'Loading text recognition…'}
          {state === 'scanning' && 'Looking for a card number…'}
          {state === 'paused' && 'Found a card'}
          {state === 'denied' && 'Camera access was denied. Allow the camera for this site in your browser settings, then reload.'}
          {state === 'unavailable' && "This browser can't use the camera here. Open the site over https in Safari or Chrome."}
        </p>
      </div>
      {notice && <p className="muted small" role="alert">{notice}</p>}
      <ScanTally tally={tally} onUndo={undo} />
      {pending && (
        <ConfirmScan
          pending={pending}
          onAdd={(printing, grading) => {
            if (!add(pending.card, printing, grading)) {
              setNotice(`${scanTallyLabel(printing, grading ?? undefined)} is already in your collection.`);
            } else setNotice(null);
            closePending();
          }}
          onCancel={closePending}
        />
      )}
    </>
  );
}

function ScanTally({ tally, onUndo }: { tally: TallyEntry[]; onUndo: (e: TallyEntry) => void }) {
  if (tally.length === 0) return null;
  return (
    <section>
      <h2 className="section-title">
        Added this session · {tally.length} {tally.length === 1 ? 'card' : 'cards'}
      </h2>
      <ul className="list">
        {tally.map((e) => (
          <li key={e.n} className="list-row">
            <span className="list-main">
              <CardImage card={e.card} size="sm" printing={e.printing} grading={e.grading} />
              <span className="list-text">
                <strong>{e.card.name}</strong>
                <span className="muted small">
                  {scanTallyLabel(e.printing, e.grading)}
                  {e.printing !== e.card.id && <> · {printingLabel(e.printing, e.card)}</>}
                </span>
              </span>
            </span>
            <button type="button" className="btn small" onClick={() => onUndo(e)}>
              Undo
            </button>
          </li>
        ))}
      </ul>
    </section>
  );
}

/** The card that was read: pick the art (and, for a slab, check the grading), then add it. */
function ConfirmScan({
  pending,
  onAdd,
  onCancel,
}: {
  pending: Pending;
  onAdd: (printing: string, grading: Grading | null) => void;
  onCancel: () => void;
}) {
  const { card } = pending;
  const [printing, setPrinting] = useState(pending.printing);
  const [graded, setGraded] = useState(pending.grading !== null);
  const printings = printingsOf(card);
  return (
    <Modal title={`${card.id} · ${card.name}`} onClose={onCancel}>
      {pending.grading && (
        <p className="small">
          {pending.cert ? 'PSA cert checked:' : 'Slab label read:'} <GradeBadge grading={pending.grading} inline />
          {pending.grading.certNumber && <> · Cert {pending.grading.certNumber}</>}
        </p>
      )}
      {pending.cert && certSummary(pending.cert) && <p className="muted small">{certSummary(pending.cert)}</p>}
      {printings.length > 1 && <p className="muted small">Which art is it?</p>}
      <div className="art-grid" role="radiogroup" aria-label={`Art for ${card.name}`}>
        {printings.map((p) => (
          <button
            key={p}
            type="button"
            role="radio"
            aria-checked={p === printing}
            className={`art-option${p === printing ? ' selected' : ''}`}
            onClick={() => setPrinting(p)}
          >
            <CardImage card={card} printing={p} size="md" grading={graded ? pending.grading ?? undefined : undefined} />
            <span className="small">{p === card.id ? 'Standard' : printingLabel(p, card)}</span>
          </button>
        ))}
      </div>
      <label className="small">
        <input type="checkbox" checked={graded} onChange={(e) => setGraded(e.target.checked)} /> Graded slab
      </label>
      {graded ? (
        <GradingForm
          key={printing}
          initial={pending.grading ? toDraft(pending.grading) : emptyDraft}
          submitLabel="Add graded copy"
          onSubmit={(g) => onAdd(printing, g)}
          onCancel={onCancel}
        />
      ) : (
        <div className="row">
          <button type="button" className="btn primary" onClick={() => onAdd(printing, null)}>
            Add 1 to collection
          </button>
          <button type="button" className="btn" onClick={onCancel}>
            Cancel
          </button>
        </div>
      )}
    </Modal>
  );
}
