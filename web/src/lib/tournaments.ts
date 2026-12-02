// Tournament results for the Tournaments tab: official Bandai events (World
// Finals, Championships, Regionals, Treasure Cups), ChinoizeCups, big online
// events, community events and Japan's official events, built by
// tools/fetch_tournaments.py from Limitless TCG, OPTCG.GG and Bandai TCG+.
// Port: OnePieceTCG/OnePieceTCG/Tournaments/Tournaments.swift — keep the two in
// step. Tests: tournaments.test.ts ↔ OnePieceTCGTests/TournamentsTests.swift.
import { additionViolation, type DeckCard } from './deckRules';

export type TournamentKind =
  | 'worlds'
  | 'championship'
  | 'regional'
  | 'treasure'
  | 'qualifier'
  | 'chinoize'
  | 'online'
  | 'community';

export interface TournamentRecord {
  wins: number;
  losses: number;
  ties: number;
}

export interface TournamentStanding {
  place: number;
  player: string;
  /** Leader card ID. */
  leader: string;
  /** Swiss record, when the event publishes it. */
  record?: TournamentRecord;
  /** Main deck (card ID -> copies), when the event publishes lists. */
  cards?: Record<string, number>;
}

export interface TournamentEvent {
  id: string;
  name: string;
  /** Day of the event, `YYYY-MM-DD`. */
  date: string;
  kind: TournamentKind | string;
  /** ISO country code; null for online events. */
  country: string | null;
  /** Set the event was played in (`OP16`). */
  format: string | null;
  players: number | null;
  url: string;
  /** Top placings, best first. */
  standings: TournamentStanding[];
}

export interface TournamentDataset {
  generatedAt: string;
  /** Newest first. */
  events: TournamentEvent[];
}

export const EMPTY_TOURNAMENTS: TournamentDataset = { generatedAt: '', events: [] };

export const KIND_LABELS: Record<TournamentKind, string> = {
  worlds: 'World Finals',
  championship: 'Championship',
  regional: 'Regional',
  treasure: 'Treasure Cup',
  qualifier: 'ChinoizeCup Qualifier',
  chinoize: 'ChinoizeCup',
  online: 'Online',
  community: 'Community',
};

export function kindLabel(kind: string): string {
  return KIND_LABELS[kind as TournamentKind] ?? kind;
}

/** The filter chips at the top of the tab. */
export type TournamentGroup = 'all' | 'official' | 'chinoize' | 'online';

export const GROUPS: Array<{ id: TournamentGroup; label: string }> = [
  { id: 'all', label: 'All' },
  { id: 'official', label: 'Official' },
  { id: 'chinoize', label: 'ChinoizeCup' },
  { id: 'online', label: 'Community' },
];

/**
 * Which chip an event belongs to: Bandai's own events, ChinoizeCups (incl. their
 * qualifiers) or other online and community events (the "Community" chip; its
 * id stays `online` so old links keep working).
 */
export function groupOf(kind: string): Exclude<TournamentGroup, 'all'> {
  if (kind === 'chinoize' || kind === 'qualifier') return 'chinoize';
  if (kind === 'online' || kind === 'community') return 'online';
  return 'official';
}

/** The site an event's results come from, for its "Full results on …" link. */
export function sourceName(url: string): string {
  const host = /^https?:\/\/([^/?#]+)/i.exec(url)?.[1]?.toLowerCase() ?? '';
  if (host.endsWith('limitlesstcg.com')) return 'Limitless TCG';
  if (host.endsWith('optcg.gg')) return 'OPTCG.GG';
  if (host.endsWith('bandai-tcg-plus.com')) return 'Bandai TCG+';
  return host.replace(/^www\./, '');
}

/** "1st", "2nd", "3rd", "4th", "11th", "21st"… */
export function placeLabel(place: number): string {
  const mod100 = place % 100;
  if (mod100 >= 11 && mod100 <= 13) return `${place}th`;
  const suffix = ['th', 'st', 'nd', 'rd'][place % 10] ?? 'th';
  return `${place}${suffix}`;
}

/** Flag emoji of an ISO country code ("BG" → 🇧🇬); empty for online events or odd codes. */
export function flagEmoji(country: string | null): string {
  if (!country || !/^[A-Za-z]{2}$/.test(country)) return '';
  return String.fromCodePoint(...[...country.toUpperCase()].map((c) => 0x1f1e6 + c.charCodeAt(0) - 65));
}

/** "5-1" or "4-2-1" (with ties). */
export function recordLabel(r: TournamentRecord): string {
  return r.ties > 0 ? `${r.wins}-${r.losses}-${r.ties}` : `${r.wins}-${r.losses}`;
}

/** Placings in the event that published a full decklist. */
export function listCount(event: TournamentEvent): number {
  return event.standings.filter((s) => s.cards && Object.keys(s.cards).length > 0).length;
}

/** The event's winner, if its standings are known. */
export function winnerOf(event: TournamentEvent): TournamentStanding | null {
  return event.standings.find((s) => s.place === 1) ?? null;
}

/**
 * Events in a group whose name, country, set, a player or a Leader (ID or
 * name, via `leaderName`) matches every word of `query`. Case-insensitive.
 */
export function filterEvents(
  events: TournamentEvent[],
  group: TournamentGroup,
  query: string,
  leaderName: (id: string) => string | undefined = () => undefined,
): TournamentEvent[] {
  const words = query.toLowerCase().split(/\s+/).filter(Boolean);
  return events.filter((e) => {
    if (group !== 'all' && groupOf(e.kind) !== group) return false;
    if (words.length === 0) return true;
    const haystack = [
      e.name,
      e.country ?? '',
      e.format ?? '',
      kindLabel(e.kind),
      ...e.standings.flatMap((s) => [s.player, s.leader, leaderName(s.leader) ?? '']),
    ]
      .join(' ')
      .toLowerCase();
    return words.every((w) => haystack.includes(w));
  });
}

/** Set number of an `OPnn` / `OPnn.5` format, or null for anything else. */
function formatNumber(format: string | null): number | null {
  const m = /^OP(\d+(?:\.\d+)?)$/i.exec(format ?? '');
  return m ? Number(m[1]) : null;
}

/** The newest format in the data (`OP18`), the one the tab shows; null when no event has one. */
export function currentFormat(events: TournamentEvent[]): string | null {
  let best: string | null = null;
  for (const e of events) {
    const n = formatNumber(e.format);
    if (n !== null && (best === null || n > (formatNumber(best) ?? -1))) best = e.format!.toUpperCase();
  }
  return best;
}

/** Events played in `format` (case-insensitive); every event when `format` is null. */
export function eventsInFormat(events: TournamentEvent[], format: string | null): TournamentEvent[] {
  if (format === null) return events;
  return events.filter((e) => (e.format ?? '').toUpperCase() === format.toUpperCase());
}

export interface DeckImport {
  leaderId: string;
  /** Main-deck copies that can go in a deck (rules applied). */
  cards: Record<string, number>;
  /** Copies left out: cards missing from the catalog or breaking a deck rule. */
  skipped: Record<string, number>;
}

/**
 * Turns a published decklist into a deck the apps can save. Cards are added
 * in ID order under the normal deck rules (colors, 4 copies, 50 cards);
 * anything unknown or illegal is reported in `skipped` instead. Null when the
 * standing has no list or its Leader isn't a known Leader card.
 */
export function buildDeckImport(standing: TournamentStanding, lookup: (id: string) => DeckCard | undefined): DeckImport | null {
  const leader = lookup(standing.leader);
  if (!standing.cards || !leader || leader.category !== 'Leader') return null;
  const cards: Record<string, number> = {};
  const skipped: Record<string, number> = {};
  for (const id of Object.keys(standing.cards).sort()) {
    const wanted = standing.cards[id];
    const card = lookup(id);
    let added = 0;
    while (card && added < wanted && !additionViolation(card, cards, leader)) {
      cards[id] = (cards[id] ?? 0) + 1;
      added++;
    }
    if (added < wanted) skipped[id] = wanted - added;
  }
  return { leaderId: leader.id, cards, skipped };
}

/** Name of a deck imported from a tournament: "Monkey.D.Luffy · 1st Treasure Cup Sofia". */
export function importedDeckName(event: TournamentEvent, standing: TournamentStanding, leaderName: string): string {
  return `${leaderName} · ${placeLabel(standing.place)} ${event.name}`;
}
