import { useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { useShortcuts } from '../components/Shortcuts';
import { PageHeader } from '../components/ui';
import { BACKUP_APP_ID, parseBackup, type Backup } from '../lib/backup';
import { APP_NAME } from '../lib/legal';
import { AccountPanel } from './AccountPage';
import { Disclaimer } from './LegalPages';
import { MARKETPLACES, type Marketplace } from '../lib/quickBuy';
import { useStore, type Theme } from '../state/Store';

export function SettingsPage() {
  const {
    catalog, playRates, prices, owned, decks, binderArt, games, replaceCollection, replaceDecks, replaceBinderArt, replaceGames, theme, setTheme,
    marketplace, setMarketplace, quickBuyOnlyMissing, setQuickBuyOnlyMissing, sync,
  } = useStore();
  const shortcuts = useShortcuts();
  const everywhere = sync.status.state !== 'off' ? ' While you’re signed in, this also changes them on your other devices.' : '';
  const fileInput = useRef<HTMLInputElement>(null);
  const [message, setMessage] = useState<string | null>(null);

  const exportData = () => {
    const backup: Backup = { app: BACKUP_APP_ID, version: __APP_VERSION__, exportedAt: new Date().toISOString(), collection: owned, decks };
    if (Object.keys(binderArt).length) backup.binderArt = binderArt;
    if (games.length) backup.games = games;
    const url = URL.createObjectURL(new Blob([JSON.stringify(backup, null, 2)], { type: 'application/json' }));
    const a = document.createElement('a');
    a.href = url;
    a.download = `logposedeck-backup-${backup.exportedAt.slice(0, 10)}.json`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const importData = async (file: File) => {
    try {
      const backup = parseBackup(await file.text());
      if (!window.confirm(`Replace your collection, decks and logged games with this backup (${backup.collection.length} entries, ${backup.decks.length} decks, ${backup.games?.length ?? 0} logged games)?${everywhere}`)) return;
      replaceCollection(backup.collection);
      replaceDecks(backup.decks);
      replaceBinderArt(backup.binderArt ?? {});
      replaceGames(backup.games ?? []);
      setMessage('Backup restored.');
    } catch {
      setMessage(`That file isn't a ${APP_NAME} backup.`);
    }
  };

  const reset = () => {
    if (window.confirm(`Delete your whole collection, all decks and logged games from this browser?${everywhere}`)) {
      replaceCollection([]);
      replaceDecks([]);
      replaceBinderArt({});
      replaceGames([]);
      setMessage('All data deleted.');
    }
  };

  return (
    <div className="page narrow">
      <PageHeader title="Settings" />
      <AccountPanel />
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
        <h2>Keyboard</h2>
        <p className="muted small">With a keyboard, press ? anywhere to see every shortcut: / to search, g then a letter (or 1–7) to change tab, j / k to move through cards and + / − to add copies.</p>
        <label className="toggle">
          <input type="checkbox" checked={shortcuts.enabled} onChange={(e) => shortcuts.setEnabled(e.target.checked)} />
          Keyboard shortcuts
        </label>
        <label className="toggle">
          <input type="checkbox" checked={shortcuts.hint} disabled={!shortcuts.enabled} onChange={(e) => shortcuts.setHint(e.target.checked)} />
          Show the Shortcuts hint in the corner
        </label>
        <div className="button-row">
          <button type="button" className="btn" onClick={shortcuts.openSheet}>Show all shortcuts</button>
        </div>
      </section>
      <section className="panel">
        <h2>Marketplace</h2>
        <p className="muted small">
          Card prices come from this marketplace, and Quick buy in the deck builder opens it straight away with the deck as a wants list, in the art you chose for each card.
          {marketplace === 'cardmarket' && ' Prices are the lowest Cardmarket listing; arts Cardmarket can’t be matched to (some alternate arts, reprints, promos) show TCGplayer prices.'}
        </p>
        <div className="row">
          <span>Marketplace</span>
          <select value={marketplace} onChange={(e) => setMarketplace(e.target.value as Marketplace)} aria-label="Marketplace">
            {(Object.keys(MARKETPLACES) as Marketplace[]).map((m) => (
              <option key={m} value={m}>{MARKETPLACES[m].name} ({MARKETPLACES[m].region})</option>
            ))}
          </select>
        </div>
        <label className="toggle">
          <input type="checkbox" checked={quickBuyOnlyMissing} onChange={(e) => setQuickBuyOnlyMissing(e.target.checked)} />
          Only cards I don't own yet
        </label>
        <p className="faint small">
          {marketplace === 'cardmarket'
            ? 'Cardmarket: the list is copied for you. Create a wants list → "Add deck list" → paste. Each line names the art’s version and expansion on Cardmarket, e.g. "1x Sanji OP12-070 (V.2) (Legacy of the Master)"; reprints are requested as any version.'
            : 'TCGplayer: Mass Entry opens with your list filled in. Alternate arts are requested as "(Parallel)".'}
        </p>
      </section>
      <section className="panel">
        <h2>Your data</h2>
        <p className="muted small">Your collection, decks and logged games are saved in this browser. Export a backup to move them to another browser or to the iOS app (Settings → Import backup).</p>
        <div className="row"><span>Collection entries</span><span className="muted">{owned.length}</span></div>
        <div className="row"><span>Decks</span><span className="muted">{decks.length}</span></div>
        <div className="row"><span>Logged games</span><span className="muted">{games.length}</span></div>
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
          <span className="muted">{playRates.from ? `${playRates.set ? `${playRates.set} · ` : ''}${playRates.from} – ${playRates.to}` : 'Not available'}</span>
        </div>
        <div className="row">
          <span>Prices</span>
          <span className="muted">{prices.updated ? `${prices.updated} · ${marketplace === 'cardmarket' && prices.cardmarket ? 'Cardmarket (EUR)' : 'TCGplayer (USD)'}` : 'Not available'}</span>
        </div>
      </section>
      <section className="panel">
        <h2>About</h2>
        <div className="row"><span>Version</span><span className="muted">{__APP_VERSION__}</span></div>
        <p className="muted small">The website, iOS app and Android app are always released on the same version.</p>
        <Disclaimer />
        <div className="link-rows">
          <Link to="/about/sources" className="row link-row"><span>Data sources and credits</span><span className="muted">›</span></Link>
          <Link to="/privacy" className="row link-row"><span>Privacy policy</span><span className="muted">›</span></Link>
        </div>
      </section>
    </div>
  );
}
