// Collection → Scan: add cards by pointing the camera at them. Same screen as
// ScanView.swift (iOS, VisionKit) and ScanScreen.kt (Android, CameraX + ML Kit).
//
// On a phone it opens the rear camera and reads the card number with
// tesseract.js (self-hosted in public/ocr, loaded only on this page). On a
// computer it first shows a QR code for <this site>/scan: the phone opens the
// LogPoseDeck app's scanner when the app is installed (Universal Links / App
// Links, served by worker/appLinks.ts), else this page in its browser.
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import qrcode from 'qrcode-generator';
import { Icon } from '../components/Icon';
import { CardImage, Chip, GradeBadge, Modal, PageHeader } from '../components/ui';
import { ScanStabilizer, matchCardIds, parseSlabLabel, scanTallyLabel, slabGrading } from '../lib/cardScan';
import { addOwnedCopies } from '../lib/collection';
import { addGradedCopy, gradedEntryKey, setGradedQuantity, type Grading } from '../lib/grading';
import { printingLabel, printingsOf } from '../lib/printings';
import type { Card, OwnedCard } from '../lib/types';
import { useStore } from '../state/Store';
import { GradingForm, emptyDraft, toDraft } from './GradedCopies';

type ScanMode = 'single' | 'continuous';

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
  terminate: () => Promise<unknown>;
}

function Scanner() {
  const { catalog, cardsById, owned, addOwnedCopies: addCopies, editCollection } = useStore();
  const catalogIds = useMemo(() => new Set(catalog.cards.map((c) => c.id)), [catalog]);
  const [mode, setMode] = useState<ScanMode>('single');
  const [state, setState] = useState<CameraState>('starting');
  const [pending, setPending] = useState<Pending | null>(null);
  const [tally, setTally] = useState<TallyEntry[]>([]);
  const [notice, setNotice] = useState<string | null>(null);
  const videoRef = useRef<HTMLVideoElement>(null);
  const stabilizer = useRef(new ScanStabilizer(2, 3));
  // The latest values for the recognition loop, which outlives renders.
  const latest = useRef({ mode, pending, owned });
  latest.current = { mode, pending, owned };
  const counter = useRef(0);

  /** Adds a scan; false when that slab (same cert number) is already in the collection. */
  const add = useCallback(
    (card: Card, printing: string, grading: Grading | null): boolean => {
      if (grading) {
        const current = latest.current.owned;
        if (addGradedCopy(current, card.id, grading, printing) === current) return false;
        editCollection((o) => addGradedCopy(o, card.id, grading, printing));
      } else {
        addCopies(card.id, 1, printing);
      }
      setTally((t) => [{ n: ++counter.current, card, printing, grading: grading ?? undefined }, ...t]);
      return true;
    },
    [addCopies, editCollection],
  );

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
    const canvas = document.createElement('canvas');

    const handleText = (text: string) => {
      const ids = matchCardIds(text, catalogIds);
      const id = stabilizer.current.push(ids);
      if (!id || latest.current.pending) return;
      const card = cardsById.get(id);
      if (!card) return;
      const slab = parseSlabLabel(text);
      const grading = slab ? slabGrading(slab) : null;
      if (latest.current.mode === 'continuous') {
        // Continuous mode adds the standard art; pick other arts in single mode.
        if (!add(card, card.id, grading)) setNotice(`${scanTallyLabel(card.id, grading ?? undefined)} is already in your collection.`);
        else setNotice(null);
        navigator.vibrate?.(40);
      } else {
        setPending({ card, grading });
        setState('paused');
      }
    };

    const loop = async () => {
      while (!stopped) {
        const video = videoRef.current;
        if (!worker || !video || latest.current.pending || video.readyState < 2) {
          await new Promise((r) => setTimeout(r, 300));
          continue;
        }
        // Up to 1600 px wide: the card number is small.
        const scale = Math.min(1, 1600 / video.videoWidth);
        canvas.width = Math.round(video.videoWidth * scale);
        canvas.height = Math.round(video.videoHeight * scale);
        canvas.getContext('2d')?.drawImage(video, 0, 0, canvas.width, canvas.height);
        try {
          const { data } = await worker.recognize(canvas);
          if (!stopped) handleText(data.text);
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
      worker = (await createWorker('eng', 1 /* LSTM only */, {
        workerPath: `${base}worker.min.js`,
        corePath: base,
        langPath: base.replace(/\/$/, ''),
        gzip: true,
      })) as unknown as OcrWorker;
      if (stopped) {
        void worker.terminate();
        return;
      }
      setState('scanning');
      void loop();
    })().catch(() => !stopped && setState('unavailable'));

    return () => {
      stopped = true;
      stream?.getTracks().forEach((t) => t.stop());
      void worker?.terminate();
    };
  }, [catalogIds, cardsById, add]);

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
          ? 'Hold a card so its number (bottom right, e.g. OP05-119) is sharp. You pick the art before it’s added.'
          : 'Show the cards one after another: each is added as the standard art. Take a card out of view before showing another copy of it.'}{' '}
        Graded slabs are read from the label.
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
  const [printing, setPrinting] = useState(card.id);
  const [graded, setGraded] = useState(pending.grading !== null);
  const printings = printingsOf(card);
  return (
    <Modal title={`${card.id} · ${card.name}`} onClose={onCancel}>
      {pending.grading && (
        <p className="small">
          Slab label read: <GradeBadge grading={pending.grading} inline />
          {pending.grading.certNumber && <> · Cert {pending.grading.certNumber}</>}
        </p>
      )}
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
