import { Suspense, lazy, useEffect } from 'react';
import { HashRouter, Link, NavLink, Route, Routes, useLocation } from 'react-router-dom';
import { Icon } from './components/Icon';
import { AccountPage } from './pages/AccountPage';
import { BrowsePage } from './pages/BrowsePage';
import { CardPage } from './pages/CardPage';
import { CollectionPage } from './pages/CollectionPage';
import { DeckBuilderPage } from './pages/DeckBuilderPage';
import { DecksPage } from './pages/DecksPage';
import { DataSourcesPage, PrivacyPage } from './pages/LegalPages';
import { MatchupsPage } from './pages/MatchupsPage';
import { MyGamesPage } from './pages/MyGamesPage';
import { SettingsPage } from './pages/SettingsPage';
import { SpoilerSetPage, SpoilersPage } from './pages/SpoilersPage';
import { StatsPage } from './pages/StatsPage';
import { PracticePage } from './pages/PracticePage';
import { TournamentPage, TournamentsPage } from './pages/TournamentsPage';
// The scanner loads its own code (and text recognition) only when opened.
const ScanPage = lazy(() => import('./pages/ScanPage').then((m) => ({ default: m.ScanPage })));
import { StoreProvider, useStore } from './state/Store';
import { ShortcutsProvider } from './components/Shortcuts';
import { APP_NAME, COPYRIGHT } from './lib/legal';

// Same tabs, same order as the iOS and Android apps.
const TABS = [
  { to: '/', label: 'Browse', icon: 'browse', end: true },
  { to: '/decks', label: 'Decks', icon: 'decks' },
  { to: '/practice', label: 'Practice', icon: 'practice' },
  { to: '/tournaments', label: 'Tournaments', icon: 'trophy' },
  { to: '/collection', label: 'Collection', icon: 'collection' },
  { to: '/stats', label: 'Stats', icon: 'stats' },
  { to: '/settings', label: 'Settings', icon: 'settings' },
];

function Nav() {
  return (
    <nav className="nav" aria-label="Main">
      <div className="brand">
        <img src="icon-192.png" alt="" width={32} height={32} />
        <span>{APP_NAME}</span>
      </div>
      {TABS.map((t, i) => (
        <NavLink key={t.to} to={t.to} end={t.end} aria-keyshortcuts={String(i + 1)} className={({ isActive }) => `nav-item${isActive ? ' active' : ''}`}>
          <Icon name={t.icon} />
          <span>{t.label}</span>
        </NavLink>
      ))}
      <span className="nav-version">v{__APP_VERSION__}</span>
    </nav>
  );
}

function ScrollToTop() {
  const { pathname } = useLocation();
  useEffect(() => {
    window.scrollTo(0, 0);
  }, [pathname]);
  return null;
}

const RECOVERED_LABEL = { collection: 'collection', decks: 'decks', games: 'games' } as const;

/** Shown when saved data couldn't be read at startup (see state/migrate.ts): it was kept, not deleted. */
function RecoveryNotice() {
  const { recovered, dismissRecovered } = useStore();
  if (recovered.length === 0) return null;
  const download = (raw: string, kind: string) => {
    const url = URL.createObjectURL(new Blob([raw], { type: 'application/json' }));
    const a = document.createElement('a');
    a.href = url;
    a.download = `logposedeck-saved-${kind}-${new Date().toISOString().slice(0, 10)}.json`;
    a.click();
    URL.revokeObjectURL(url);
  };
  return (
    <>
      {recovered.map((r) => (
        <div key={r.key} className="recovery-notice" role="alert">
          <p>
            <strong>We couldn't read your saved {RECOVERED_LABEL[r.kind]}, so it's empty for now.</strong>{' '}
            {r.recoveryKey
              ? 'Nothing was deleted: the original is kept on this device. Download it and keep it safe, or send it to us so we can help restore it.'
              : "Nothing was deleted, but there wasn't room to keep a copy, so changes won't be saved this visit. Download the original and send it to us so we can help restore it."}
          </p>
          <div className="recovery-actions">
            <button type="button" className="btn primary" onClick={() => download(r.raw, r.kind)}>
              Download saved {RECOVERED_LABEL[r.kind]}
            </button>
            <button type="button" className="btn" onClick={() => dismissRecovered(r.key)}>
              Dismiss
            </button>
          </div>
        </div>
      ))}
    </>
  );
}

/** Unofficial-app notice and legal links on every page. */
function Footer() {
  return (
    <footer className="site-footer faint small">
      <p>
        {APP_NAME} is an unofficial fan-made app, not affiliated with Bandai. One Piece card images and text {COPYRIGHT}.
      </p>
      <p>
        <Link to="/about/sources">Data sources and credits</Link> · <Link to="/privacy">Privacy policy</Link>
      </p>
    </footer>
  );
}

/** Pages that don't need the card catalog, so they show even while it loads or if it fails. */
const STATIC_ROUTES: Record<string, () => JSX.Element> = {
  '/privacy': PrivacyPage,
  '/about/sources': DataSourcesPage,
  '/account': AccountPage,
};

function Content() {
  const { status } = useStore();
  const { pathname } = useLocation();
  const Static = STATIC_ROUTES[pathname];
  if (Static) return <Static />;
  if (status === 'loading') return <div className="loading" role="status">Loading the card catalog…</div>;
  if (status === 'error') return <div className="loading" role="alert">Couldn't load the card catalog. Check your connection and reload.</div>;
  return (
    <Routes>
      <Route path="/" element={<BrowsePage />} />
      <Route path="/card/:id" element={<CardPage />} />
      <Route path="/decks" element={<DecksPage />} />
      <Route path="/decks/:id" element={<DeckBuilderPage />} />
      <Route path="/practice" element={<PracticePage />} />
      <Route path="/matchups" element={<MatchupsPage />} />
      <Route path="/games" element={<MyGamesPage />} />
      <Route path="/spoilers" element={<SpoilersPage />} />
      <Route path="/spoilers/:id" element={<SpoilerSetPage />} />
      <Route path="/tournaments" element={<TournamentsPage />} />
      <Route path="/tournaments/:id" element={<TournamentPage />} />
      <Route path="/collection" element={<CollectionPage />} />
      <Route
        path="/scan"
        element={
          <Suspense fallback={<div className="loading" role="status">Loading the scanner…</div>}>
            <ScanPage />
          </Suspense>
        }
      />
      <Route path="/stats" element={<StatsPage />} />
      <Route path="/settings" element={<SettingsPage />} />
      <Route path="*" element={<BrowsePage />} />
    </Routes>
  );
}

export function App() {
  return (
    <StoreProvider>
      <HashRouter>
        <ScrollToTop />
        <ShortcutsProvider>
          <div className="shell">
            <Nav />
            <main className="main">
              <RecoveryNotice />
              <Content />
              <Footer />
            </main>
          </div>
        </ShortcutsProvider>
      </HashRouter>
    </StoreProvider>
  );
}
