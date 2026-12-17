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
    id: 'card-kaizoku',
    name: 'Card Kaizoku',
    url: 'https://www.cardkaizoku.com/',
    provides: 'Unofficial spoilers (marked via Card Kaizoku).',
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
  spoilers: 'Spoilers from the One Piece Card Game official site, Card Kaizoku and OPTCG.GG.',
  pricesTcgplayer: 'Prices from TCGplayer via OPTCG API.',
  pricesCardmarket: 'Prices from Cardmarket and TCGplayer.',
} as const;

export interface PolicySection {
  title: string;
  paragraphs: string[];
}

/** Date the privacy policy last changed (YYYY-MM-DD). Update it with every change below. */
export const PRIVACY_UPDATED = '2026-12-17';

/**
 * The privacy policy, in plain language. Add a section (and update PRIVACY_UPDATED, the iOS privacy
 * manifest and the App Store privacy answers in OnePieceTCG/README.md) before shipping anything that
 * collects data: sync, analytics, ads or payments. Accounts (ticket #132), sync (#133), practice statistics (#168) and friends (#191) are covered.
 */
export const PRIVACY_POLICY: PolicySection[] = [
  {
    title: 'The short version',
    paragraphs: [
      'Signing in is optional. Without an account, LogPoseDeck collects no personal data: your collection, decks and settings stay on your device. With an account, we store what is needed to sign you in, and your collection, decks, logged games and marketplace settings so they sync between your devices (see Accounts and Sync). If you add friends, they see the name you choose for them and the games you log against them (see Friends). Practice rounds add to anonymous totals that show how other players decided (see Practice statistics). There are no analytics, no ads and no tracking, and we never sell or share your personal data.',
    ],
  },
  {
    title: 'What is stored, and where',
    paragraphs: [
      'Your collection, decks and settings are saved on your device: in your browser storage on the website, and in the app on iOS and Android. Signed out, they are never sent to us. Signed in, they are synced through your account (see Sync).',
      'Backup files you export are yours. They are saved wherever you choose, and we never see them.',
      'You can delete everything at any time with Settings → Delete all data. On iOS, deleting the app also deletes its data.',
    ],
  },
  {
    title: 'Accounts',
    paragraphs: [
      'You can sign in with Apple, Google or Discord. We never see or store a password. For an account we store: an internal account ID, which sign-in services you use and the ID each one gives you, the email address and name they share with us (if any), when the account was created, and your active sign-ins (each saved only as a scrambled code, with its expiry date).',
      'We use this only to sign you in and to sync your data between your devices. We process it because you asked for an account (to provide the service). If you use Hide My Email with Apple, we only see Apple’s relay address.',
      'Sign-in methods that share the same verified email address are linked to one account automatically. You can see, add and remove them in Settings → Account.',
      'Account data is stored in Cloudflare D1, a database run by Cloudflare. A sign-in expires after 30 days without use. Your account data is kept until you delete your account.',
      'You can download everything we store about your account with Settings → Account → Export account data, and delete your account at any time with Settings → Account → Delete account, which deletes all of its data straight away. Deleting your account does not delete the collection and decks on your device.',
    ],
  },
  {
    title: 'Sync',
    paragraphs: [
      'While you are signed in, your collection (each card, its printing and condition, how many copies and when you added it), your decks (name, cards, chosen arts, format and dates), the games you log in My games (date, Leaders, deck, result, who went first, venue and note), the art you pick for each binder pocket and your marketplace settings are stored with your account in Cloudflare D1, so the website and the apps can sync them. We process them because you signed in to sync (to provide the service).',
      'Each device also keeps the copy it last synced, and before its first sync a backup of the data it had. Your synced data is part of Export account data and is deleted straight away with Delete account. Signing out stops syncing; the data on your device stays.',
    ],
  },
  {
    title: 'Friends',
    paragraphs: [
      'Friends need an account. To add someone you enter their friend code or open their invite link; you then become friends with each other. For this we store your friend code, the name you choose to show your friends (if any), and who your friends are and since when.',
      'Your friends see that name, never the name or email address of your sign-in, and of your logged games only the ones you log against them: the date, both Leaders, the result and who went first, never your notes, decks or other games. This lets both of you see your head-to-head score. We process it because you chose to add friends (to provide the service).',
      'You can remove a friend at any time, which ends the friendship for both of you, and make a new friend code, which stops the old one and its invite links working. Your friends are part of Export account data and are removed straight away with Delete account.',
    ],
  },
  {
    title: 'Practice statistics',
    paragraphs: [
      'When you finish a round on the Practice tab, the app sends us an anonymous summary so everyone can see how other players decided with hands like theirs: the Leader, whether you went first or second, a rough profile of the opening hand (how many cards costing 2 or less, about how much counter value, how many cards costing 5 or more), whether you kept or mulliganed, and your grade.',
      'The summary contains no account, no device ID, no deck list and nothing else about you. We only add it to running totals per kind of hand, which are stored in Cloudflare D1; single rounds are not kept. To prevent abuse, requests are counted per IP address for 10 minutes, and that count is not linked to the totals.',
      'Because the totals cannot be traced back to anyone, they cannot be looked up or deleted per person. Your own practice history stays on your device.',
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
      'Accounts are for people aged 13 or over, or older where the law requires a parent’s consent below that age. Without an account, LogPoseDeck collects no personal data from anyone, including children. If you think a child has created an account, contact us and we will delete it.',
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
      'Before we collect anything new, for example to sync your collection between devices, this policy will be updated first and will say what is collected, why, how long it is kept and how to delete it. The date at the top shows when it last changed.',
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
