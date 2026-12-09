import { useEffect, useState } from 'react';
import { EMPTY_PRICE_HISTORY, type PriceHistoryFile } from '../lib/priceHistory';

// The year of daily prices (lib/priceHistory.ts) is only needed by the Stats
// and card pages, so it is fetched the first time one of them opens, once.
let request: Promise<PriceHistoryFile> | null = null;
let loaded: PriceHistoryFile | null = null;

function load(): Promise<PriceHistoryFile> {
  request ??= fetch('data/price-history.json')
    .then((r) => (r.ok ? (r.json() as Promise<PriceHistoryFile>) : EMPTY_PRICE_HISTORY))
    .then((file) => (file && typeof file.start === 'string' && typeof file.updated === 'string' ? file : EMPTY_PRICE_HISTORY))
    .catch(() => EMPTY_PRICE_HISTORY)
    .then((file) => (loaded = file));
  return request;
}

/** The price history; null while loading, empty when unavailable. */
export function usePriceHistory(): PriceHistoryFile | null {
  const [file, setFile] = useState<PriceHistoryFile | null>(loaded);
  useEffect(() => {
    if (loaded) return;
    let cancelled = false;
    void load().then((f) => !cancelled && setFile(f));
    return () => {
      cancelled = true;
    };
  }, []);
  return file;
}
