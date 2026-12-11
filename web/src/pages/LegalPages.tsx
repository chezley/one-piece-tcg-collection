import { Link } from 'react-router-dom';
import { Icon } from '../components/Icon';
import { PageHeader } from '../components/ui';
import {
  APP_NAME, CONTACT_URL, COPYRIGHT, DATA_SOURCES, DISCLAIMER, PRIVACY_POLICY, PRIVACY_UPDATED, TAKEDOWN,
} from '../lib/legal';

// Settings → About → Data sources and credits, and the privacy policy.
// Port: OnePieceTCG/OnePieceTCG/Views/LegalViews.swift. Text from lib/legal.ts.
// Both pages work without the card catalog, so a broken catalog never hides them.

/** Turns bare https:// links in policy text into real links. */
function Linkified({ text }: { text: string }) {
  const parts = text.split(/(https:\/\/\S+[^\s.,)])/);
  return (
    <>
      {parts.map((p, i) =>
        p.startsWith('https://') ? (
          <a key={i} href={p} target="_blank" rel="noreferrer">{p}</a>
        ) : (
          p
        ),
      )}
    </>
  );
}

function SettingsLink() {
  return (
    <Link to="/settings" className="btn ghost back" aria-label="Back to Settings">
      <Icon name="back" />
    </Link>
  );
}

export function Disclaimer() {
  return (
    <>
      <p className="muted small">{DISCLAIMER}</p>
      <p className="muted small">{COPYRIGHT}</p>
    </>
  );
}

/** Small source credit under data that comes from someone else. */
export function Credit({ children }: { children: string }) {
  return <p className="faint small credit">{children}</p>;
}

export function DataSourcesPage() {
  return (
    <div className="page narrow">
      <PageHeader title="Data sources and credits" back={<SettingsLink />} />
      <section className="panel">
        <h2>About {APP_NAME}</h2>
        <Disclaimer />
        <p className="muted small">
          {TAKEDOWN} <a href={CONTACT_URL} target="_blank" rel="noreferrer">Contact us</a>
        </p>
      </section>
      <section className="panel">
        <h2>Where the data comes from</h2>
        <ul className="source-list">
          {DATA_SOURCES.map((s) => (
            <li key={s.id}>
              <a href={s.url} target="_blank" rel="noreferrer">{s.name} ↗</a>
              <p className="muted small">{s.provides}</p>
            </li>
          ))}
        </ul>
        <p className="faint small">Thanks to everyone who runs these sites and shares their data with the community.</p>
      </section>
    </div>
  );
}

export function PrivacyPage() {
  return (
    <div className="page narrow">
      <PageHeader title="Privacy policy" back={<SettingsLink />} />
      <p className="muted small">{APP_NAME} · Last updated {PRIVACY_UPDATED}</p>
      {PRIVACY_POLICY.map((s) => (
        <section key={s.title} className="panel">
          <h2>{s.title}</h2>
          {s.paragraphs.map((p) => (
            <p key={p} className="policy-text"><Linkified text={p} /></p>
          ))}
        </section>
      ))}
    </div>
  );
}
