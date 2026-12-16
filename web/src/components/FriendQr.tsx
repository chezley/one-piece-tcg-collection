// Friend QR codes (ticket #214): your invite link as a QR code, and a camera scanner that reads a
// friend's. The code is read with parseFriendCode (lib/friends.ts), like a typed or pasted one.
// Ports: OnePieceTCG/OnePieceTCG/Views/FriendQRView.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/ui/decks/FriendQr.kt.

import qrcode from 'qrcode-generator';
import { useEffect, useMemo, useRef, useState } from 'react';
import { formatFriendCode, inviteLink, parseFriendCode } from '../lib/friends';

/** The QR code of `text`, error correction M (like iOS and Android). */
export function friendQr(text: string): ReturnType<typeof qrcode> {
  const qr = qrcode(0, 'M');
  qr.addData(text);
  qr.make();
  return qr;
}

/** Your invite link as a QR code, with the code printed underneath for reading out. */
export function FriendQrCode({ code }: { code: string }) {
  const url = inviteLink(code, window.location.origin);
  const svg = useMemo(() => friendQr(url).createSvgTag({ cellSize: 6, margin: 2, scalable: true }), [url]);
  return (
    <figure className="friend-qr">
      <div className="scan-qr-code" role="img" aria-label={`QR code for your invite link ${url}`} dangerouslySetInnerHTML={{ __html: svg }} />
      <figcaption>
        <strong className="friend-code">{formatFriendCode(code)}</strong>
        <span className="muted small">Your friend scans this in Add friend, or with their phone's camera.</span>
      </figcaption>
    </figure>
  );
}

type Detect = (video: HTMLVideoElement, canvas: HTMLCanvasElement) => Promise<string[]>;

/** QR reading: the browser's BarcodeDetector where it reads QR codes, else jsQR (loaded on demand). */
async function makeDetector(): Promise<Detect> {
  const BD = (window as unknown as { BarcodeDetector?: { new (o: { formats: string[] }): { detect(s: CanvasImageSource): Promise<{ rawValue: string }[]> }; getSupportedFormats?: () => Promise<string[]> } }).BarcodeDetector;
  const formats: string[] = (await BD?.getSupportedFormats?.().catch(() => [])) ?? [];
  if (BD && formats.includes('qr_code')) {
    const detector = new BD({ formats: ['qr_code'] });
    return async (video) => (await detector.detect(video)).map((b) => b.rawValue);
  }
  const { default: jsQR } = await import('jsqr');
  return async (video, canvas) => {
    const scale = Math.min(1, 800 / Math.max(video.videoWidth, video.videoHeight));
    canvas.width = Math.round(video.videoWidth * scale);
    canvas.height = Math.round(video.videoHeight * scale);
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    if (!ctx || !canvas.width) return [];
    ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
    const found = jsQR(ctx.getImageData(0, 0, canvas.width, canvas.height).data, canvas.width, canvas.height);
    return found ? [found.data] : [];
  };
}

type ScanState = 'starting' | 'scanning' | 'denied' | 'unavailable';

/**
 * The camera, reading QR codes until one holds a friend code: `onCode` gets the code. A QR code
 * that isn't one calls `onOther` (once per different code) and scanning goes on.
 */
export function FriendQrScanner({ onCode, onOther }: { onCode: (code: string) => void; onOther: () => void }) {
  const videoRef = useRef<HTMLVideoElement>(null);
  const [state, setState] = useState<ScanState>('starting');
  const callbacks = useRef({ onCode, onOther });
  callbacks.current = { onCode, onOther };

  useEffect(() => {
    let stopped = false;
    let stream: MediaStream | undefined;
    let lastOther = '';
    const canvas = document.createElement('canvas');

    (async () => {
      if (!navigator.mediaDevices?.getUserMedia) return setState('unavailable');
      try {
        stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: 'environment' } }, audio: false });
      } catch (e) {
        return setState((e as DOMException)?.name === 'NotAllowedError' ? 'denied' : 'unavailable');
      }
      if (stopped) return stream.getTracks().forEach((t) => t.stop());
      const video = videoRef.current!;
      video.srcObject = stream;
      await video.play().catch(() => undefined);
      const detect = await makeDetector();
      setState('scanning');
      while (!stopped) {
        const texts = video.readyState >= 2 ? await detect(video, canvas).catch(() => []) : [];
        if (stopped) break;
        for (const text of texts) {
          const code = parseFriendCode(text);
          if (code) {
            stopped = true;
            callbacks.current.onCode(code);
            break;
          }
          if (text !== lastOther) {
            lastOther = text;
            callbacks.current.onOther();
          }
        }
        await new Promise((r) => setTimeout(r, 150));
      }
    })().catch(() => !stopped && setState('unavailable'));

    return () => {
      stopped = true;
      stream?.getTracks().forEach((t) => t.stop());
    };
  }, []);

  if (state === 'denied' || state === 'unavailable') {
    return (
      <p className="muted small" role="status">
        {state === 'denied'
          ? 'Camera access is off for this site. Allow it in your browser settings, or type the code instead.'
          : 'No camera is available here. Type your friend’s code instead.'}
      </p>
    );
  }
  return (
    <div className="scan-camera friend-scan">
      <video ref={videoRef} playsInline muted aria-label="Camera" />
      <div className="scan-frame friend-scan-frame" aria-hidden />
      <p className="scan-status" role="status">
        {state === 'starting' ? 'Starting the camera…' : 'Point the camera at your friend’s QR code'}
      </p>
    </div>
  );
}
