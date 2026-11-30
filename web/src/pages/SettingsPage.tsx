import { useRef, useState } from 'react';
import { PageHeader } from '../components/ui';
import type { Deck, OwnedCard } from '../lib/types';
import { useStore, type Theme } from '../state/Store';

/** Backup file. The iOS app reads and writes the same JSON (OnePieceTCG/.../Persistence/Backup.swift): change them together. */
interface Backup {
  app: 'one-piece-tcg';
  version: string;
  exportedAt: string;
  collection: OwnedCard[];
  decks: Deck[];
}

export function SettingsPage() {
  const { catalog, playRates, owned, decks, replaceCollection, replaceDecks, theme, setTheme } = useStore();
  const fileInput = useRef<HTMLInputElement>(null);
  const [message, setMessage] = useState<string | null>(null);

  const exportData = () => {
    const backup: Backup = { app: 'one-piece-tcg', version: __APP_VERSION__, exportedAt: new Date().toISOString(), collection: owned, decks };
    const url = URL.createObjectURL(new Blob([JSON.stringify(backup, null, 2)], { type: 'application/json' }));
    const a = document.createElement('a');
    a.href = url;
    a.download = `one-piece-tcg-backup-${backup.exportedAt.slice(0, 10)}.json`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const importData = async (file: File) => {
    try {
      const backup = JSON.parse(await file.text()) as Partial<Backup>;
      if (backup.app !== 'one-piece-tcg' || !Array.isArray(backup.collection) || !Array.isArray(backup.decks)) {
        throw new Error('not a backup file');
      }
      if (!window.confirm(`Replace your collection and decks with this backup (${backup.collection.length} entries, ${backup.decks.length} decks)?`)) return;
      replaceCollection(backup.collection.filter((o) => o && typeof o.cardId === 'string' && o.quantity > 0));
      replaceDecks(backup.decks);
      setMessage('Backup restored.');
    } catch {
      setMessage("That file isn't a One Piece TCG backup.");
    }
  };

  const reset = () => {
    if (window.confirm('Delete your whole collection and all decks from this browser?')) {
      replaceCollection([]);
      replaceDecks([]);
      setMessage('All data deleted.');
    }
  };

  return (
    <div className="page narrow">
      <PageHeader title="Settings" />
      <section className="panel">
        <h2>Appearance</h2>
        <div className="row">
          <span>Theme</span>
          <select value={theme} onChange={(e) => setTheme(e.target.value as Theme)} aria-label="Theme">
            <option value="system">Match system</option>
            <option value="light">Light</option>
            <option value="dark">Dark</option>
          </select>
        </div>
      </section>
      <section className="panel">
        <h2>Your data</h2>
        <p className="muted small">Your collection and decks are saved in this browser. Export a backup to move them to another browser or to the iOS app (Settings → Import backup).</p>
        <div className="row"><span>Collection entries</span><span className="muted">{owned.length}</span></div>
        <div className="row"><span>Decks</span><span className="muted">{decks.length}</span></div>
        <div className="button-row">
          <button type="button" className="btn" onClick={exportData}>Export backup</button>
          <button type="button" className="btn" onClick={() => fileInput.current?.click()}>Import backup</button>
          <button type="button" className="btn danger" onClick={reset}>Delete all data</button>
          <input ref={fileInput} type="file" accept="application/json,.json" hidden onChange={(e) => e.target.files?.[0] && importData(e.target.files[0])} />
        </div>
        {message && <p className="notice" role="status">{message}</p>}
      </section>
      <section className="panel">
        <h2>Catalog</h2>
        <div className="row"><span>Cards</span><span className="muted">{catalog.cards.length.toLocaleString()}</span></div>
        <div className="row"><span>Sets</span><span className="muted">{catalog.sets.length}</span></div>
        <div className="row">
          <span>Play-rate window</span>
          <span className="muted">{playRates.from ? `${playRates.from} – ${playRates.to}` : 'Not available'}</span>
        </div>
      </section>
      <section className="panel">
        <h2>About</h2>
        <div className="row"><span>Version</span><span className="muted">{__APP_VERSION__}</span></div>
        <p className="muted small">The website, iOS app and Android app are always released on the same version.</p>
      </section>
    </div>
  );
}
