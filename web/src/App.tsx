import { useEffect } from 'react';
import { HashRouter, NavLink, Route, Routes, useLocation } from 'react-router-dom';
import { Icon } from './components/Icon';
import { BrowsePage } from './pages/BrowsePage';
import { CardPage } from './pages/CardPage';
import { CollectionPage } from './pages/CollectionPage';
import { DeckBuilderPage } from './pages/DeckBuilderPage';
import { DecksPage } from './pages/DecksPage';
import { MatchupsPage } from './pages/MatchupsPage';
import { SettingsPage } from './pages/SettingsPage';
import { SpoilerSetPage, SpoilersPage } from './pages/SpoilersPage';
import { StatsPage } from './pages/StatsPage';
import { TournamentPage, TournamentsPage } from './pages/TournamentsPage';
import { StoreProvider, useStore } from './state/Store';

// Same tabs, same order as the iOS and Android apps.
const TABS = [
  { to: '/', label: 'Browse', icon: 'browse', end: true },
  { to: '/decks', label: 'Decks', icon: 'decks' },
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
        <span>One Piece TCG</span>
      </div>
      {TABS.map((t) => (
        <NavLink key={t.to} to={t.to} end={t.end} className={({ isActive }) => `nav-item${isActive ? ' active' : ''}`}>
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

function Content() {
  const { status } = useStore();
  if (status === 'loading') return <div className="loading" role="status">Loading the card catalog…</div>;
  if (status === 'error') return <div className="loading" role="alert">Couldn't load the card catalog. Check your connection and reload.</div>;
  return (
    <Routes>
      <Route path="/" element={<BrowsePage />} />
      <Route path="/card/:id" element={<CardPage />} />
      <Route path="/decks" element={<DecksPage />} />
      <Route path="/decks/:id" element={<DeckBuilderPage />} />
      <Route path="/matchups" element={<MatchupsPage />} />
      <Route path="/spoilers" element={<SpoilersPage />} />
      <Route path="/spoilers/:id" element={<SpoilerSetPage />} />
      <Route path="/tournaments" element={<TournamentsPage />} />
      <Route path="/tournaments/:id" element={<TournamentPage />} />
      <Route path="/collection" element={<CollectionPage />} />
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
        <div className="shell">
          <Nav />
          <main className="main">
            <Content />
          </main>
        </div>
      </HashRouter>
    </StoreProvider>
  );
}
