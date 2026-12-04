// App name, unofficial-app disclaimer, data sources & credits, and the privacy policy.
// Port: OnePieceTCG/OnePieceTCG/App/Legal.swift. Change them together: legal.test.ts checks
// that every string here also appears, word for word, in the Swift file.
//
// Keep the strings free of double quotes and backslashes so they read the same in both languages.

export const APP_NAME = 'LogPoseDeck';

/** Shown in the web footer, Settings → About (web + iOS) and the data sources page. */
export const DISCLAIMER =
  'LogPoseDeck is an unofficial, fan-made app. It is not produced, endorsed or supported by, or affiliated with, Bandai, Bandai Namco, Shueisha, Toei Animation or Eiichiro Oda. One Piece, the One Piece Card Game, and all card images and card text are trademarks and copyright of their respective owners and are used here for informational purposes only.';

/** Bandai's own copyright line, as printed on the official card game site. */
export const COPYRIGHT = '©Eiichiro Oda/Shueisha, Toei Animation';

/** Where to reach us: questions, privacy requests and takedown requests. */
export const CONTACT_URL = 'https://github.com/chezley/one-piece-tcg-collection/issues';

/** Shown under the disclaimer: how a rights holder gets content removed. */
export const TAKEDOWN =
  'If you own rights in something shown here and want it changed or removed, contact us and we will do so promptly.';

export interface DataSource {
  id: string;
  name: string;
  url: string;
  /** What the app uses it for. */
  provides: string;
}

/** Every source the app's data comes from, in the order the data sources page lists them. */
export const DATA_SOURCES: DataSource[] = [
  {
    id: 'bandai',
    name: 'One Piece Card Game official site (Bandai)',
    url: 'https://en.onepiece-cardgame.com/',
    provides: 'Card list, card images and text, set and product information, and upcoming-set reveals.',
  },
  {
    id: 'bandai-tcg-plus',
    name: 'Bandai TCG+',
    url: 'https://www.bandai-tcg-plus.com/',
    provides: 'Official event results, including events in Japan.',
  },
  {
    id: 'limitless',
    name: 'Limitless TCG',
    url: 'https://onepiece.limitlesstcg.com/',
    provides: 'Tournament results, decklists, play rates and matchups (including OPTCGSim events), and which Cardmarket product matches each card art.',
  },
  {
    id: 'optcg-gg',
    name: 'OPTCG.GG',
    url: 'https://www.optcg.gg/',
    provides: 'Results of Regionals and other big events, and unofficial spoilers (marked via OPTCG.GG).',
  },
  {
    id: 'optcgapi',
    name: 'OPTCG API by DomoSlime',
    url: 'https://optcgapi.com/',
    provides: 'Alternate-art printings and TCGplayer prices for each card.',
  },
  {
    id: 'tcgplayer',
    name: 'TCGplayer',
    url: 'https://www.tcgplayer.com/',
    provides: 'Card prices in US dollars and Quick buy.',
  },
  {
    id: 'cardmarket',
    name: 'Cardmarket',
    url: 'https://www.cardmarket.com/',
    provides: 'Card prices in euros (from its public price guide) and Quick buy.',
  },
  {
    id: 'x',
    name: 'X',
    url: 'https://x.com/',
    provides: 'Decklists players post publicly, counted in play rates.',
  },
];

/** Short credit lines shown on the pages that show each kind of data. */
export const CREDITS = {
  catalog: 'Card data and images from the One Piece Card Game official site. ©Eiichiro Oda/Shueisha, Toei Animation',
  tournaments: 'Tournament data from Limitless TCG, OPTCG.GG and Bandai TCG+.',
  playRates: 'Play rates and matchups from Limitless TCG (tournaments and OPTCGSim) and decklists posted on X.',
  spoilers: 'Spoilers from the One Piece Card Game official site and OPTCG.GG.',
  pricesTcgplayer: 'Prices from TCGplayer via OPTCG API.',
  pricesCardmarket: 'Prices from Cardmarket and TCGplayer.',
} as const;

export interface PolicySection {
  title: string;
  paragraphs: string[];
}

/** Date the privacy policy last changed (YYYY-MM-DD). Update it with every change below. */
export const PRIVACY_UPDATED = '2026-12-03';

/**
 * The privacy policy, in plain language. Add a section (and update PRIVACY_UPDATED and the
 * App Store privacy answers in OnePieceTCG/README.md) before shipping anything that collects data:
 * accounts, sync, analytics, ads or payments.
 */
export const PRIVACY_POLICY: PolicySection[] = [
  {
    title: 'The short version',
    paragraphs: [
      'LogPoseDeck has no accounts, no analytics, no ads and no tracking. Your collection, decks and settings stay on your device. We do not collect, sell or share any personal data.',
    ],
  },
  {
    title: 'What is stored, and where',
    paragraphs: [
      'Your collection, decks and settings are saved only on your device: in your browser storage on the website, and in the app on iOS. They are never sent to us.',
      'Backup files you export are yours. They are saved wherever you choose, and we never see them.',
      'You can delete everything at any time with Settings → Delete all data. On iOS, deleting the app also deletes its data.',
    ],
  },
  {
    title: 'What the app downloads',
    paragraphs: [
      'The app downloads the card catalog, card images, prices, play rates, tournament results and spoilers from our website. These requests contain no personal data about you.',
    ],
  },
  {
    title: 'Hosting',
    paragraphs: [
      'The website is hosted on Cloudflare. Like any web host, Cloudflare processes technical data such as your IP address and browser type to deliver the site and protect it from attacks, and may keep it briefly in security logs. We do not use it to identify or profile you. Cloudflare’s privacy policy applies: https://www.cloudflare.com/privacypolicy/',
    ],
  },
  {
    title: 'Links to other sites',
    paragraphs: [
      'Buy and Quick buy links open Cardmarket or TCGplayer, and other links open sites such as Limitless TCG, OPTCG.GG and the official One Piece Card Game site. Those sites have their own privacy policies, which apply once you are there. Some marketplace links may be affiliate links.',
    ],
  },
  {
    title: 'Children',
    paragraphs: [
      'LogPoseDeck collects no personal data from anyone, including children.',
    ],
  },
  {
    title: 'Contact',
    paragraphs: [
      'Questions about privacy, or anything else: https://github.com/chezley/one-piece-tcg-collection/issues',
    ],
  },
  {
    title: 'Changes',
    paragraphs: [
      'If the app ever starts to collect data, for example to sync your collection with an account, this policy will be updated first and will say what is collected, why, how long it is kept and how to delete it. The date at the top shows when it last changed.',
    ],
  },
];

/** Every user-visible string above, for the web ↔ iOS match test. */
export function allLegalStrings(): string[] {
  return [
    APP_NAME,
    DISCLAIMER,
    COPYRIGHT,
    CONTACT_URL,
    TAKEDOWN,
    PRIVACY_UPDATED,
    ...DATA_SOURCES.flatMap((s) => [s.id, s.name, s.url, s.provides]),
    ...Object.values(CREDITS),
    ...PRIVACY_POLICY.flatMap((s) => [s.title, ...s.paragraphs]),
  ];
}
