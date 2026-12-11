// Practice: deal an opening hand from one of your decks, keep or mulligan it,
// play turns 1–3 yourself (no opponent), and get a grade.
// Ports: OnePieceTCG/OnePieceTCG/Practice/Practice.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/Practice.kt — keep the three in step.
// Tests: practice.test.ts ↔ OnePieceTCGTests/PracticeTests.swift ↔ android PracticeTest.kt (same cases,
// same numbers for the same seed).
//
// What is simulated (official rules): 5-card opening hand, one mulligan, Life
// cards set aside, the draw (none on turn 1 going first), DON!! (1 on turn 1
// going first, otherwise 2 a turn, from a 10-card DON!! deck), refreshing at
// the start of each turn, paying costs, up to 5 Characters and 1 Stage.
//
// Card effects are NOT simulated, except effects that set DON!! as active
// (re-stand: "set up to N of your DON!! cards as active") and ramp ("add up
// to N DON!! card from your DON!! deck and set it as active"), parsed from the
// card text below. Unknown wording means no effect, never an error.
//
// Grading:
//  - Keep/Mulligan: the opening hand's score (`handScore`) against the deck's
//    average hand (seeded Monte Carlo): a mulligan gives you a fresh hand, so
//    keeping an above-average hand, or mulliganing a below-average one, is right.
//  - Play: cost of the Characters and Stages you put on the board over turns
//    1–3, against the best line on the same draws (`bestLine`, an exhaustive
//    search; counter value kept in hand breaks ties).

import { expandDeck, isSearcher, LAST_TURN, OPENING_HAND_SIZE, seededRandom, shuffled } from './handOdds';

export const DON_DECK_SIZE = 10;
export const MAX_CHARACTERS = 5;
/** Hands sampled for the deck's average hand. */
export const AVERAGE_SAMPLES = 1000;
/** Score gap under which keep and mulligan are both fine. */
export const CLOSE_CALL = 0.5;

/** What practice reads from a card. */
export interface PracticeCard {
  id: string;
  name: string;
  category: string;
  cost: number | null;
  power: number | null;
  counter: number | null;
  colors: string[];
  attribute: string | null;
  traits: string[];
  effect: string | null;
  life: number | null;
}

// ---------- Effects that set DON!! as active ----------

export type DonTiming = 'onPlay' | 'main' | 'activateMain' | 'playVanilla';

export type DonCondition =
  /** "your Leader has the {A} or {B} type" / "… type or the <Strike> attribute" */
  | { kind: 'leader'; traits: string[]; attributes: string[] }
  | { kind: 'leaderTypeIncludes'; text: string }
  | { kind: 'leaderName'; name: string }
  | { kind: 'leaderMulticolored' }
  | { kind: 'count'; what: 'life' | 'hand' | 'characters' | 'donField'; n: number; atMost: boolean }
  | { kind: 'noOtherNamed'; name: string }
  | { kind: 'characterPower'; n: number }
  | { kind: 'onlyCharactersWithTrait'; trait: string }
  | { kind: 'secondTurnOrLater' };

export type DonEffectKind = 'restand' | 'rampActive' | 'rampRested';

export interface DonEffect {
  kind: DonEffectKind;
  amount: number;
  conditions: DonCondition[];
}

export type Restriction =
  | { kind: 'noCharacterDonEffects' }
  | { kind: 'characterCostBelow'; cost: number }
  | { kind: 'noCharacters' }
  | { kind: 'noCards' };

export interface DonCost {
  /** Cards to trash from hand. */
  trash: number;
  trashTrait: string | null;
  trashEvent: boolean;
  restSelf: boolean;
  restDon: number;
}

export interface DonAbility {
  timing: DonTiming;
  oncePerTurn: boolean;
  cost: DonCost | null;
  effects: DonEffect[];
  restrictions: Restriction[];
}

const HEADER_TAG =
  /^(On Play|Main|Activate: ?Main|When Attacking|End of Your Turn|End of Your Opponent's Turn|On KO|Your Turn|Opponent's Turn|On Your Opponent's Attack|Counter|On Block|Trigger|Once Per Turn|DON!! x\d+|Blocker|Rush|Banish|Double Attack|Unblockable)$/;
const MODIFIER_TAG = /^(Once Per Turn|Blocker|Rush|Banish|Double Attack|Unblockable)$/;

/** Card text with reminder text and "K.O." (its dots split sentences) normalised. */
function normalise(effect: string): string {
  return effect
    .replace(/\s*\([^)]*\)/g, '')
    .replace(/K\.O\./g, 'KO')
    .replace(/\s+/g, ' ')
    .trim();
}

/** Splits card text into abilities: a run of header tags ([On Play], [Once Per Turn]…) and the text after it. */
export function splitAbilities(effect: string): Array<{ tags: string[]; body: string }> {
  const text = normalise(effect);
  const out: Array<{ tags: string[]; body: string }> = [];
  let cur: { tags: string[]; body: string } = { tags: [], body: '' };
  let pos = 0;
  let inHeader = false;
  for (const m of text.matchAll(/\[([^\]]+)\]/g)) {
    const between = text.slice(pos, m.index);
    if (HEADER_TAG.test(m[1])) {
      if (inHeader && /^[\s/]*$/.test(between)) {
        cur.tags.push(m[1]);
      } else {
        cur.body += between;
        out.push(cur);
        cur = { tags: [m[1]], body: '' };
      }
      inHeader = true;
    } else {
      cur.body += between + m[0];
      inHeader = false;
    }
    pos = (m.index ?? 0) + m[0].length;
  }
  cur.body += text.slice(pos);
  out.push(cur);
  return out.map((a) => ({ tags: a.tags, body: a.body.trim() })).filter((a) => a.tags.length > 0 || a.body !== '');
}

/** An Event that can be used in your Main Phase (not a Counter-only Event). */
export function isMainEvent(card: Pick<PracticeCard, 'category' | 'effect'>): boolean {
  return card.category === 'Event' && splitAbilities(card.effect ?? '').some((a) => a.tags.includes('Main'));
}

/** "Under the rules of this game, your DON!! deck consists of 6 cards." */
export function donDeckSize(leader: Pick<PracticeCard, 'effect'> | null): number {
  const m = /your DON!! deck consists of (\d+) cards/i.exec(leader?.effect ?? '');
  return m ? Number(m[1]) : DON_DECK_SIZE;
}

function parseCost(text: string): DonCost | null {
  const cost: DonCost = { trash: 0, trashTrait: null, trashEvent: false, restSelf: false, restDon: 0 };
  let rest = text.trim();
  const circled = /^[➀-➉]$/.exec(rest);
  if (circled) {
    cost.restDon = rest.charCodeAt(0) - 0x2780 + 1;
    return cost;
  }
  const andRest = /^(.*) and rest this (?:Character|Stage)$/i.exec(rest);
  if (andRest) {
    cost.restSelf = true;
    rest = andRest[1];
  }
  let m: RegExpExecArray | null;
  if (/^You (?:may|can) rest this (?:Character|Stage|Leader)$/i.test(rest)) cost.restSelf = true;
  else if ((m = /^You (?:may|can) rest (\d+) of your DON!! cards?$/i.exec(rest))) cost.restDon = Number(m[1]);
  else if ((m = /^You (?:may|can) trash (\d+) cards? from your hand$/i.exec(rest))) cost.trash = Number(m[1]);
  else if ((m = /^You (?:may|can) trash (\d+) Events? from your hand$/i.exec(rest))) {
    cost.trash = Number(m[1]);
    cost.trashEvent = true;
  } else if ((m = /^You (?:may|can) trash (\d+) \{([^}]+)\} type cards? from your hand$/i.exec(rest))) {
    cost.trash = Number(m[1]);
    cost.trashTrait = m[2];
  } else return null;
  return cost;
}

/** One condition ("your Leader has the {Minks} type"), or null when it isn't supported or is about the opponent. */
function parseCondition(text: string): DonCondition | null {
  const t = text.trim();
  let m: RegExpExecArray | null;
  if ((m = /^your Leader has the (.+)$/i.exec(t))) {
    const traits = [...m[1].matchAll(/\{([^}]+)\}/g)].map((x) => x[1]);
    const attributes = [...m[1].matchAll(/<([^>]+)>/g)].map((x) => x[1]);
    const leftover = m[1].replace(/\{[^}]+\}|<[^>]+>/g, ' ');
    if (traits.length + attributes.length === 0 || !/^(\s|or|the|type|attribute)*$/i.test(leftover)) return null;
    return { kind: 'leader', traits, attributes };
  }
  if ((m = /^your Leader's type includes "(.+)"$/i.exec(t))) return { kind: 'leaderTypeIncludes', text: m[1] };
  if ((m = /^your Leader is \[(.+)\]$/i.exec(t))) return { kind: 'leaderName', name: m[1] };
  if (/^your Leader is multicolored$/i.test(t)) return { kind: 'leaderMulticolored' };
  if ((m = /^you have (\d+) or (less|more) (Life cards|cards in your hand|Characters|DON!! cards on your field)$/i.exec(t))) {
    const what = m[3].toLowerCase();
    return {
      kind: 'count',
      what: what === 'life cards' ? 'life' : what === 'cards in your hand' ? 'hand' : what === 'characters' ? 'characters' : 'donField',
      n: Number(m[1]),
      atMost: m[2].toLowerCase() === 'less',
    };
  }
  if ((m = /^you have no other \[(.+)\] Characters$/i.exec(t))) return { kind: 'noOtherNamed', name: m[1] };
  if ((m = /^you have a Character with (\d+) power or more$/i.exec(t))) return { kind: 'characterPower', n: Number(m[1]) };
  if ((m = /^the only Characters on your field are \{([^}]+)\} type Characters$/i.exec(t))) return { kind: 'onlyCharactersWithTrait', trait: m[1] };
  if (/^it is your second turn or later$/i.test(t)) return { kind: 'secondTurnOrLater' };
  return null;
}

/** All conditions joined by "and", or null if any is unsupported (the effect is then not offered). */
function parseConditions(text: string): DonCondition[] | null {
  if (/opponent/i.test(text)) return null;
  const out: DonCondition[] = [];
  for (const part of text.split(/\s+and\s+/)) {
    const c = parseCondition(part);
    if (!c) return null;
    out.push(c);
  }
  return out;
}

const DON_ACTION =
  /(set (?:up to )?(\d+|all) of your DON!! cards? as active)|(add (?:up to )?(\d+) DON!! cards? (?:from your DON!! deck and set (?:it|them) as active|as active from your DON!! deck))|(add (?:up to )?(\d+) additional DON!! cards? and rest (?:it|them))/gi;

function parseEffects(text: string): { effects: DonEffect[]; restrictions: Restriction[] } {
  const effects: DonEffect[] = [];
  const restrictions: Restriction[] = [];
  for (const sentence of text.split(/\.(?:\s+|$)/)) {
    let t = sentence.trim().replace(/^Then,\s*/i, '');
    if (t === '') continue;
    let m: RegExpExecArray | null;
    if (/you cannot set DON!! cards as active using Character effects during this turn/i.test(t)) {
      restrictions.push({ kind: 'noCharacterDonEffects' });
      continue;
    }
    if ((m = /you cannot play Character cards with a base cost of (\d+) or more during this turn/i.exec(t))) {
      restrictions.push({ kind: 'characterCostBelow', cost: Number(m[1]) });
      continue;
    }
    if (/you cannot play Character cards during this turn/i.test(t)) {
      restrictions.push({ kind: 'noCharacters' });
      continue;
    }
    if (/you cannot play cards from your hand during this turn/i.test(t)) {
      restrictions.push({ kind: 'noCards' });
      continue;
    }
    let conditions: DonCondition[] = [];
    if ((m = /^If (.+?), (.*)$/i.exec(t))) {
      const parsed = parseConditions(m[1]);
      if (!parsed) continue;
      conditions = parsed;
      t = m[2];
    }
    for (const a of t.matchAll(DON_ACTION)) {
      const after = t.slice((a.index ?? 0) + a[0].length);
      if (/^ at the end of this turn/i.test(after)) continue;
      if (a[1]) effects.push({ kind: 'restand', amount: a[2].toLowerCase() === 'all' ? DON_DECK_SIZE : Number(a[2]), conditions });
      else if (a[3]) effects.push({ kind: 'rampActive', amount: Number(a[4]), conditions });
      else effects.push({ kind: 'rampRested', amount: Number(a[6]), conditions });
    }
  }
  return { effects, restrictions };
}

/**
 * The effects of a card that set DON!! as active and happen during your own
 * Main Phase: [On Play] (Characters, Stages), [Main] (Events), [Activate:
 * Main], and a Leader's "When you play a Character with no base effect".
 */
export function donAbilities(card: Pick<PracticeCard, 'category' | 'effect'>): DonAbility[] {
  const out: DonAbility[] = [];
  for (const { tags, body: rawBody } of splitAbilities(card.effect ?? '')) {
    if (tags.some((t) => /^DON!! x\d+$/.test(t))) continue;
    let body = rawBody;
    let timing: DonTiming | null = null;
    if (tags.some((t) => /^Activate: ?Main$/.test(t))) timing = 'activateMain';
    else if (tags.includes('On Play') && card.category !== 'Event') timing = 'onPlay';
    else if (tags.includes('Main') && card.category === 'Event') timing = 'main';
    else if (card.category === 'Leader' && tags.every((t) => MODIFIER_TAG.test(t))) {
      const m = /^When you play a Character with no base effect from your hand, (.*)$/i.exec(body);
      if (m) {
        timing = 'playVanilla';
        body = m[1].replace(/^if /, 'If ');
      }
    }
    if (!timing) continue;
    let cost: DonCost | null = null;
    const colon = body.indexOf(':');
    if (colon >= 0) {
      cost = parseCost(body.slice(0, colon));
      if (!cost) continue;
      body = body.slice(colon + 1).trim();
    }
    const { effects, restrictions } = parseEffects(body);
    if (!effects.some((e) => e.kind !== 'rampRested')) continue;
    out.push({ timing, oncePerTurn: tags.includes('Once Per Turn'), cost, effects, restrictions });
  }
  return out;
}

/** Shown as a badge: the card has a DON!! effect the practice game plays. */
export function hasSimulatedDonEffect(card: Pick<PracticeCard, 'category' | 'effect'>): boolean {
  return donAbilities(card).length > 0;
}

// ---------- Rules for one deck ----------

export interface PracticeRules {
  leader: PracticeCard;
  cards: Map<string, PracticeCard>;
  abilities: Map<string, DonAbility[]>;
  leaderAbilities: DonAbility[];
  donDeck: number;
  life: number;
  /** Card ID -> copies in the main deck. */
  counts: Record<string, number>;
}

export function practiceRules(leader: PracticeCard, deck: Array<{ card: PracticeCard; count: number }>): PracticeRules {
  const cards = new Map(deck.map((l) => [l.card.id, l.card]));
  return {
    leader,
    cards,
    abilities: new Map(deck.map((l) => [l.card.id, donAbilities(l.card)])),
    leaderAbilities: donAbilities(leader),
    donDeck: donDeckSize(leader),
    life: leader.life ?? 5,
    counts: Object.fromEntries(deck.map((l) => [l.card.id, l.count])),
  };
}

/** Enough cards for an opening hand, the Life cards and three draws. */
export function canPractice(leader: PracticeCard | null, deckSize: number): boolean {
  return leader !== null && deckSize >= OPENING_HAND_SIZE + (leader.life ?? 5) + LAST_TURN;
}

// ---------- The game ----------

export interface Slot {
  id: string;
  rested: boolean;
}

export type PracticeAction =
  /** `pay`: pay the optional cost of the card's effect (`trash`: card IDs to trash from hand). */
  | { type: 'play'; card: string; pay: boolean; trash: string[] }
  | { type: 'activate'; source: 'leader' | 'stage' | string; ability: number; trash: string[] }
  | { type: 'endTurn' };

export interface PracticeState {
  seed: number;
  goingFirst: boolean;
  phase: 'decide' | 'play' | 'done';
  mulliganed: boolean;
  /** The deck as first shuffled, and as reshuffled by the mulligan (top first). */
  original: string[];
  reshuffled: string[];
  /** Index in the deck in use of the next card to draw. */
  next: number;
  hand: string[];
  /** 0 before the first turn, then 1–3. */
  turn: number;
  donActive: number;
  donRested: number;
  donDeck: number;
  characters: Slot[];
  stage: Slot | null;
  trash: string[];
  /** Once-per-turn keys used this turn. */
  used: string[];
  restrictions: Restriction[];
  /** Cost of the Characters and Stages played. */
  boardCost: number;
  /** Everything done this round, with the turn it was done in. */
  log: Array<{ turn: number; action: PracticeAction }>;
}

/** Going first or second, picked by the seed. */
export function goingFirstFor(seed: number): boolean {
  return ((seed >>> 0) & 1) === 0;
}

/** A new round: the opening hand, waiting for Keep or Mulligan. */
export function newRound(rules: PracticeRules, seed: number): PracticeState {
  const random = seededRandom(seed);
  const original = shuffled(expandDeck(rules.counts), random);
  const reshuffled = shuffled(original, random);
  return {
    seed,
    goingFirst: goingFirstFor(seed),
    phase: 'decide',
    mulliganed: false,
    original,
    reshuffled,
    next: OPENING_HAND_SIZE + rules.life,
    hand: original.slice(0, OPENING_HAND_SIZE),
    turn: 0,
    donActive: 0,
    donRested: 0,
    donDeck: rules.donDeck,
    characters: [],
    stage: null,
    trash: [],
    used: [],
    restrictions: [],
    boardCost: 0,
    log: [],
  };
}

export function deckInUse(s: PracticeState): string[] {
  return s.mulliganed ? s.reshuffled : s.original;
}

/** Keep the hand, or mulligan it (the new hand must be kept), then start turn 1. */
export function decide(_rules: PracticeRules, s: PracticeState, keep: boolean): PracticeState {
  if (s.phase !== 'decide') return s;
  const order = keep ? s.original : s.reshuffled;
  return startTurn({ ...s, phase: 'play', mulliganed: !keep, hand: order.slice(0, OPENING_HAND_SIZE) });
}

function sortSlots(slots: Slot[]): Slot[] {
  return [...slots].sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : Number(a.rested) - Number(b.rested)));
}

function startTurn(prev: PracticeState): PracticeState {
  const s: PracticeState = {
    ...prev,
    turn: prev.turn + 1,
    donActive: prev.donActive + prev.donRested,
    donRested: 0,
    characters: prev.characters.map((c) => ({ ...c, rested: false })),
    stage: prev.stage ? { ...prev.stage, rested: false } : null,
    used: [],
    restrictions: [],
    hand: [...prev.hand],
  };
  const order = deckInUse(s);
  if (!(s.goingFirst && s.turn === 1) && s.next < order.length) {
    s.hand.push(order[s.next]);
    s.next += 1;
  }
  const add = Math.min(s.goingFirst && s.turn === 1 ? 1 : 2, s.donDeck);
  s.donActive += add;
  s.donDeck -= add;
  return s;
}

/** DON!! cards on the field (active and rested). */
export function donOnField(s: PracticeState): number {
  return s.donActive + s.donRested;
}

function card(rules: PracticeRules, id: string): PracticeCard {
  return rules.cards.get(id) ?? { id, name: id, category: '', cost: null, power: null, counter: null, colors: [], attribute: null, traits: [], effect: null, life: null };
}

/** Why a card in hand can't be played right now, or null if it can. */
export function cannotPlay(rules: PracticeRules, s: PracticeState, id: string): string | null {
  if (s.phase !== 'play') return 'Not your Main Phase';
  const c = card(rules, id);
  const cost = c.cost ?? 0;
  if (s.restrictions.some((r) => r.kind === 'noCards')) return "You can't play cards this turn";
  if (c.category === 'Character') {
    if (s.restrictions.some((r) => r.kind === 'noCharacters')) return "You can't play Characters this turn";
    const below = s.restrictions.find((r) => r.kind === 'characterCostBelow');
    if (below && below.kind === 'characterCostBelow' && cost >= below.cost) return `You can't play Characters costing ${below.cost} or more this turn`;
    if (s.characters.length >= MAX_CHARACTERS) return 'Your Character area is full';
  } else if (c.category === 'Event') {
    if (!isMainEvent(c)) return 'Counter Event';
  } else if (c.category !== 'Stage') return 'Not playable';
  if (cost > s.donActive) return 'Not enough DON!!';
  return null;
}

function matchesTrash(c: PracticeCard, cost: DonCost): boolean {
  if (cost.trashEvent) return c.category === 'Event';
  if (cost.trashTrait) return c.traits.includes(cost.trashTrait);
  return true;
}

interface Source {
  category: string;
  name: string;
  /** For "rest this …": the Character's card ID, or the Stage / Leader. */
  slot: 'leader' | 'stage' | string;
}

function conditionMet(rules: PracticeRules, s: PracticeState, c: DonCondition, source: Source): boolean {
  const leader = rules.leader;
  switch (c.kind) {
    case 'leader':
      return c.traits.some((t) => leader.traits.includes(t)) || c.attributes.some((a) => (leader.attribute ?? '').split('/').includes(a));
    case 'leaderTypeIncludes':
      return leader.traits.some((t) => t.includes(c.text));
    case 'leaderName':
      return leader.name === c.name;
    case 'leaderMulticolored':
      return leader.colors.length > 1;
    case 'count': {
      const n =
        c.what === 'life' ? rules.life : c.what === 'hand' ? s.hand.length : c.what === 'characters' ? s.characters.length : donOnField(s);
      return c.atMost ? n <= c.n : n >= c.n;
    }
    case 'noOtherNamed': {
      const named = s.characters.filter((x) => card(rules, x.id).name === c.name).length;
      return named <= (source.category === 'Character' && source.name === c.name ? 1 : 0);
    }
    case 'characterPower':
      return s.characters.some((x) => (card(rules, x.id).power ?? 0) >= c.n);
    case 'onlyCharactersWithTrait':
      return s.characters.length > 0 && s.characters.every((x) => card(rules, x.id).traits.includes(c.trait));
    case 'secondTurnOrLater':
      return s.turn >= 2;
  }
}

/** Can the ability's cost be paid with these cards trashed? */
function canPay(rules: PracticeRules, s: PracticeState, cost: DonCost | null, source: Source, trash: string[]): boolean {
  if (!cost) return true;
  if (cost.restDon > s.donActive) return false;
  if (cost.restSelf && !slotActive(s, source.slot)) return false;
  if (trash.length !== cost.trash) return false;
  const hand = [...s.hand];
  for (const id of trash) {
    const i = hand.indexOf(id);
    if (i < 0 || !matchesTrash(card(rules, id), cost)) return false;
    hand.splice(i, 1);
  }
  return true;
}

function slotActive(s: PracticeState, slot: Source['slot']): boolean {
  if (slot === 'leader') return true;
  if (slot === 'stage') return s.stage !== null && !s.stage.rested;
  return s.characters.some((c) => c.id === slot && !c.rested);
}

/** Pays the cost and applies the ability. Returns false (and changes nothing) if the cost can't be paid. */
function resolve(rules: PracticeRules, s: PracticeState, ability: DonAbility, source: Source, pay: boolean, trash: string[]): boolean {
  if (ability.cost) {
    if (!pay || !canPay(rules, s, ability.cost, source, trash)) return false;
    for (const id of trash) {
      s.hand.splice(s.hand.indexOf(id), 1);
      s.trash.push(id);
    }
    if (ability.cost.restSelf) {
      if (source.slot === 'stage' && s.stage) s.stage = { ...s.stage, rested: true };
      else if (source.slot !== 'leader') {
        const i = s.characters.findIndex((c) => c.id === source.slot && !c.rested);
        s.characters[i] = { ...s.characters[i], rested: true };
        s.characters = sortSlots(s.characters);
      }
    }
    s.donActive -= ability.cost.restDon;
    s.donRested += ability.cost.restDon;
  }
  const blocked = source.category === 'Character' && s.restrictions.some((r) => r.kind === 'noCharacterDonEffects');
  for (const e of ability.effects) {
    if (blocked || !e.conditions.every((c) => conditionMet(rules, s, c, source))) continue;
    if (e.kind === 'restand') {
      const n = Math.min(e.amount, s.donRested);
      s.donRested -= n;
      s.donActive += n;
    } else {
      const n = Math.min(e.amount, s.donDeck);
      s.donDeck -= n;
      if (e.kind === 'rampActive') s.donActive += n;
      else s.donRested += n;
    }
  }
  s.restrictions = [...s.restrictions, ...ability.restrictions];
  return true;
}

function cloneState(s: PracticeState): PracticeState {
  return {
    ...s,
    hand: [...s.hand],
    characters: [...s.characters],
    trash: [...s.trash],
    used: [...s.used],
    restrictions: [...s.restrictions],
    log: [...s.log],
  };
}

function usedCount(s: PracticeState, key: string): number {
  return s.used.filter((k) => k === key).length;
}

/** The [Activate: Main] abilities a source can use now (each once per turn). */
function activationKey(source: PracticeAction & { type: 'activate' }): string {
  return `${source.source === 'leader' ? 'L' : source.source === 'stage' ? 'S' : `C:${source.source}`}:${source.ability}`;
}

function activationSource(rules: PracticeRules, s: PracticeState, source: 'leader' | 'stage' | string): { source: Source; abilities: DonAbility[]; copies: number } | null {
  if (source === 'leader') return { source: { category: 'Leader', name: rules.leader.name, slot: 'leader' }, abilities: rules.leaderAbilities, copies: 1 };
  if (source === 'stage') {
    if (!s.stage) return null;
    const c = card(rules, s.stage.id);
    return { source: { category: 'Stage', name: c.name, slot: 'stage' }, abilities: rules.abilities.get(c.id) ?? [], copies: 1 };
  }
  const copies = s.characters.filter((c) => c.id === source).length;
  if (copies === 0) return null;
  const c = card(rules, source);
  return { source: { category: 'Character', name: c.name, slot: source }, abilities: rules.abilities.get(source) ?? [], copies };
}

/** Whether an [Activate: Main] ability can be used now (once per turn per copy, cost payable with some cards). */
export function canActivate(rules: PracticeRules, s: PracticeState, source: 'leader' | 'stage' | string, ability: number): boolean {
  if (s.phase !== 'play') return false;
  const found = activationSource(rules, s, source);
  const ab = found?.abilities[ability];
  if (!found || !ab || ab.timing !== 'activateMain') return false;
  if (usedCount(s, activationKey({ type: 'activate', source, ability, trash: [] })) >= found.copies) return false;
  return trashChoices(rules, s.hand, ab.cost).some((trash) => canPay(rules, s, ab.cost, found.source, trash));
}

/** Applies an action. Returns the state unchanged if it isn't allowed. */
export function apply(rules: PracticeRules, prev: PracticeState, action: PracticeAction): PracticeState {
  if (prev.phase !== 'play') return prev;
  if (action.type === 'endTurn') {
    const log = [...prev.log, { turn: prev.turn, action }];
    if (prev.turn >= LAST_TURN) return { ...prev, phase: 'done', log };
    return startTurn({ ...prev, log });
  }
  const s = cloneState(prev);
  if (action.type === 'play') {
    if (cannotPlay(rules, s, action.card) !== null) return prev;
    const c = card(rules, action.card);
    const cost = c.cost ?? 0;
    s.hand.splice(s.hand.indexOf(action.card), 1);
    s.donActive -= cost;
    s.donRested += cost;
    let source: Source;
    if (c.category === 'Character') {
      s.characters = sortSlots([...s.characters, { id: c.id, rested: false }]);
      s.boardCost += cost;
      source = { category: 'Character', name: c.name, slot: c.id };
    } else if (c.category === 'Stage') {
      if (s.stage) s.trash.push(s.stage.id);
      s.stage = { id: c.id, rested: false };
      s.boardCost += cost;
      source = { category: 'Stage', name: c.name, slot: 'stage' };
    } else {
      s.trash.push(c.id);
      source = { category: 'Event', name: c.name, slot: 'leader' };
    }
    const timing: DonTiming = c.category === 'Event' ? 'main' : 'onPlay';
    for (const ab of rules.abilities.get(c.id) ?? []) {
      if (ab.timing === timing) resolve(rules, s, ab, source, action.pay, action.trash);
    }
    if (c.category === 'Character' && (c.effect ?? '').trim() === '') {
      rules.leaderAbilities.forEach((ab, i) => {
        if (ab.timing !== 'playVanilla') return;
        const key = `L:${i}`;
        if (ab.oncePerTurn && s.used.includes(key)) return;
        const leaderSource: Source = { category: 'Leader', name: rules.leader.name, slot: 'leader' };
        const before = `${s.donActive}/${s.donRested}/${s.donDeck}`;
        if (resolve(rules, s, ab, leaderSource, true, []) && before !== `${s.donActive}/${s.donRested}/${s.donDeck}`) s.used.push(key);
      });
    }
  } else {
    if (!canActivate(rules, s, action.source, action.ability)) return prev;
    const found = activationSource(rules, s, action.source)!;
    const ab = found.abilities[action.ability];
    if (!resolve(rules, s, ab, found.source, true, action.trash)) return prev;
    s.used.push(activationKey(action));
  }
  s.log.push({ turn: s.turn, action });
  return s;
}

/** Distinct ways to pick the cards a cost trashes (card IDs, sorted). */
export function trashChoices(rules: PracticeRules, hand: string[], cost: DonCost | null): string[][] {
  if (!cost || cost.trash === 0) return [[]];
  const pool = [...hand].filter((id) => matchesTrash(card(rules, id), cost)).sort();
  const out: string[][] = [];
  const seen = new Set<string>();
  const pick = (start: number, chosen: string[]) => {
    if (chosen.length === cost.trash) {
      const key = chosen.join('|');
      if (!seen.has(key)) {
        seen.add(key);
        out.push(chosen);
      }
      return;
    }
    for (let i = start; i < pool.length; i++) pick(i + 1, [...chosen, pool[i]]);
  };
  pick(0, []);
  return out;
}

/** The first ability with an optional cost that playing this card triggers. */
export function playCost(rules: PracticeRules, id: string): DonCost | null {
  const c = card(rules, id);
  const timing: DonTiming = c.category === 'Event' ? 'main' : 'onPlay';
  return (rules.abilities.get(id) ?? []).find((a) => a.timing === timing && a.cost)?.cost ?? null;
}

/** Every allowed action, in a fixed order (plays by card ID, then effects, then End turn). */
export function legalActions(rules: PracticeRules, s: PracticeState): PracticeAction[] {
  if (s.phase !== 'play') return [];
  const out: PracticeAction[] = [];
  for (const id of [...new Set(s.hand)].sort()) {
    if (cannotPlay(rules, s, id) !== null) continue;
    const cost = playCost(rules, id);
    if (!cost) {
      out.push({ type: 'play', card: id, pay: true, trash: [] });
      continue;
    }
    const rest = [...s.hand];
    rest.splice(rest.indexOf(id), 1);
    for (const trash of trashChoices(rules, rest, cost)) out.push({ type: 'play', card: id, pay: true, trash });
    out.push({ type: 'play', card: id, pay: false, trash: [] });
  }
  const sources: string[] = ['leader', ...(s.stage ? ['stage'] : []), ...[...new Set(s.characters.map((c) => c.id))].sort()];
  for (const source of sources) {
    const found = activationSource(rules, s, source);
    found?.abilities.forEach((ab, i) => {
      if (ab.timing !== 'activateMain' || !canActivate(rules, s, source, i)) return;
      for (const trash of trashChoices(rules, s.hand, ab.cost)) {
        if (canPay(rules, s, ab.cost, found.source, trash)) out.push({ type: 'activate', source, ability: i, trash });
      }
    });
  }
  out.push({ type: 'endTurn' });
  return out;
}

export function counterInHand(rules: PracticeRules, s: PracticeState): number {
  return s.hand.reduce((sum, id) => sum + (card(rules, id).counter ?? 0), 0);
}

function stateKey(s: PracticeState): string {
  return JSON.stringify([
    s.turn,
    s.phase,
    [...s.hand].sort(),
    s.characters,
    s.stage,
    s.donActive,
    s.donRested,
    s.donDeck,
    [...s.used].sort(),
    s.restrictions,
    s.next,
  ]);
}

export interface BestLine {
  /** Cost of the Characters and Stages played. */
  boardCost: number;
  counter: number;
  actions: Array<{ turn: number; action: PracticeAction }>;
}

/**
 * The best way to play turns 1–3 from this state: the most cost put on the
 * board, then the most counter value left in hand. Exhaustive, memoised.
 */
export function bestLine(rules: PracticeRules, start: PracticeState): BestLine {
  const memo = new Map<string, { value: number; action: PracticeAction | null }>();
  const search = (s: PracticeState): number => {
    if (s.phase === 'done') return counterInHand(rules, s);
    const key = stateKey(s);
    const hit = memo.get(key);
    if (hit) return hit.value;
    let best = -1;
    let bestAction: PracticeAction | null = null;
    for (const a of legalActions(rules, s)) {
      const next = apply(rules, s, a);
      if (a.type === 'activate' && sameDon(s, next)) continue;
      const value = (next.boardCost - s.boardCost) * 100000 + search(next);
      if (value > best) {
        best = value;
        bestAction = a;
      }
    }
    memo.set(key, { value: best, action: bestAction });
    return best;
  };
  search(start);
  let s = start;
  const actions: BestLine['actions'] = [];
  while (s.phase === 'play') {
    const a = memo.get(stateKey(s))?.action ?? { type: 'endTurn' as const };
    actions.push({ turn: s.turn, action: a });
    s = apply(rules, s, a);
  }
  return { boardCost: s.boardCost, counter: counterInHand(rules, s), actions };
}

function sameDon(a: PracticeState, b: PracticeState): boolean {
  return a.donActive === b.donActive && a.donRested === b.donRested && a.donDeck === b.donDeck && a.restrictions.length === b.restrictions.length;
}

/** "Play Nami (1), trash Usopp" / "Use Leader's effect". */
export function describeAction(rules: PracticeRules, action: PracticeAction): string {
  const trashed = (ids: string[]) => (ids.length ? `, trashing ${ids.map((id) => card(rules, id).name).join(' and ')}` : '');
  switch (action.type) {
    case 'play': {
      const c = card(rules, action.card);
      return `Play ${c.name} (${c.cost ?? 0})${action.pay ? trashed(action.trash) : playCost(rules, action.card) ? ', without its effect' : ''}`;
    }
    case 'activate': {
      const name = action.source === 'leader' ? rules.leader.name : action.source === 'stage' ? 'your Stage' : card(rules, action.source).name;
      return `Use ${name}'s effect${trashed(action.trash)}`;
    }
    case 'endTurn':
      return 'End turn';
  }
}

// ---------- Grading the opening hand ----------

/** DON!! you have on turns 1–3. */
export function donBudgets(goingFirst: boolean): number[] {
  return goingFirst ? [1, 3, 5] : [2, 4, 6];
}

/**
 * Most cost of Characters and Stages from the hand you could play on turns
 * 1–3 with no draws and no effects: every card goes in one turn or none.
 */
export function curveCost(rules: PracticeRules, hand: string[], goingFirst: boolean): number {
  const costs = hand
    .map((id) => card(rules, id))
    .filter((c) => c.category === 'Character' || c.category === 'Stage')
    .map((c) => c.cost ?? 0);
  const budgets = donBudgets(goingFirst);
  let best = 0;
  const assign = (i: number, left: number[], total: number) => {
    if (i === costs.length) {
      best = Math.max(best, total);
      return;
    }
    assign(i + 1, left, total);
    for (let t = 0; t < left.length; t++) {
      if (costs[i] <= left[t]) {
        const next = [...left];
        next[t] -= costs[i];
        assign(i + 1, next, total + costs[i]);
      }
    }
  };
  assign(0, budgets, 0);
  return best;
}

/**
 * How good an opening hand is for this deck: the curve it can play, plus 0.5
 * per 1000 counter (up to 5000), plus 1 with a searcher, minus 1 for every
 * card costing 5 or more after the first.
 */
export function handScore(rules: PracticeRules, hand: string[], goingFirst: boolean): number {
  const cards = hand.map((id) => card(rules, id));
  const counter = cards.reduce((sum, c) => sum + (c.counter ?? 0), 0);
  const big = cards.filter((c) => (c.cost ?? 0) >= 5).length;
  return (
    curveCost(rules, hand, goingFirst) +
    0.5 * Math.min(counter / 1000, 5) +
    (cards.some((c) => isSearcher(c)) ? 1 : 0) -
    Math.max(0, big - 1)
  );
}

/** The deck's average opening hand score, from `samples` seeded hands. */
export function averageHandScore(rules: PracticeRules, seed: number, goingFirst: boolean, samples = AVERAGE_SAMPLES): number {
  const random = seededRandom((seed ^ 0x9e3779b9) >>> 0);
  const deck = expandDeck(rules.counts);
  let sum = 0;
  for (let i = 0; i < samples; i++) sum += handScore(rules, shuffled(deck, random).slice(0, OPENING_HAND_SIZE), goingFirst);
  return samples > 0 ? sum / samples : 0;
}

export type Verdict = 'right' | 'close' | 'wrong';

export interface RoundGrade {
  /** Score of the first hand dealt, and of the deck's average hand. */
  handScore: number;
  averageScore: number;
  /** The hand the other choice would have given, and its score. */
  otherHand: string[];
  otherScore: number;
  verdict: Verdict;
  decisionScore: number;
  boardCost: number;
  best: BestLine;
  playScore: number;
  total: number;
  grade: string;
}

export function letterGrade(total: number): string {
  if (total >= 95) return 'S';
  if (total >= 85) return 'A';
  if (total >= 70) return 'B';
  if (total >= 50) return 'C';
  return 'F';
}

/** Keep/Mulligan: 100 when right or a close call, minus 25 per point the hand was on the wrong side of average. */
export function decisionScore(handScore: number, average: number, kept: boolean): { verdict: Verdict; score: number } {
  const gap = handScore - average;
  if (Math.abs(gap) < CLOSE_CALL) return { verdict: 'close', score: 100 };
  if (gap > 0 === kept) return { verdict: 'right', score: 100 };
  return { verdict: 'wrong', score: Math.max(0, Math.round(100 - 25 * Math.abs(gap))) };
}

/** Grades a finished round: 40% the Keep/Mulligan choice, 60% the play. */
export function gradeRound(rules: PracticeRules, s: PracticeState, samples = AVERAGE_SAMPLES): RoundGrade {
  const first = s.original.slice(0, OPENING_HAND_SIZE);
  const other = (s.mulliganed ? s.original : s.reshuffled).slice(0, OPENING_HAND_SIZE);
  const score = handScore(rules, first, s.goingFirst);
  const averageScore = averageHandScore(rules, s.seed, s.goingFirst, samples);
  const decision = decisionScore(score, averageScore, !s.mulliganed);
  const best = bestLine(rules, decide(rules, newRound(rules, s.seed), !s.mulliganed));
  const playScore = best.boardCost === 0 ? 100 : Math.round((100 * Math.min(s.boardCost, best.boardCost)) / best.boardCost);
  const total = Math.round(0.4 * decision.score + 0.6 * playScore);
  return {
    handScore: score,
    averageScore,
    otherHand: other,
    otherScore: handScore(rules, other, s.goingFirst),
    verdict: decision.verdict,
    decisionScore: decision.score,
    boardCost: s.boardCost,
    best,
    playScore,
    total,
    grade: letterGrade(total),
  };
}

// ---------- History ----------

export interface PracticeResult {
  date: string;
  deckName: string;
  leaderId: string;
  total: number;
  grade: string;
}

export interface PracticeHistory {
  rounds: number;
  totalSum: number;
  /** Rounds in a row graded B or better. */
  streak: number;
  bestStreak: number;
  /** Newest first, at most `RECENT_RESULTS`. */
  recent: PracticeResult[];
}

export const RECENT_RESULTS = 10;
export const EMPTY_HISTORY: PracticeHistory = { rounds: 0, totalSum: 0, streak: 0, bestStreak: 0, recent: [] };

export function addResult(h: PracticeHistory, r: PracticeResult): PracticeHistory {
  const streak = r.total >= 70 ? h.streak + 1 : 0;
  return {
    rounds: h.rounds + 1,
    totalSum: h.totalSum + r.total,
    streak,
    bestStreak: Math.max(h.bestStreak, streak),
    recent: [r, ...h.recent].slice(0, RECENT_RESULTS),
  };
}

/** The average grade, or null before the first round. */
export function averageGrade(h: PracticeHistory): string | null {
  return h.rounds > 0 ? letterGrade(Math.round(h.totalSum / h.rounds)) : null;
}

/** Reads saved history, falling back to empty for anything unexpected. */
export function parseHistory(raw: unknown): PracticeHistory {
  if (!raw || typeof raw !== 'object') return EMPTY_HISTORY;
  const h = raw as Partial<PracticeHistory>;
  const num = (v: unknown) => (typeof v === 'number' && Number.isFinite(v) && v >= 0 ? v : 0);
  const recent = Array.isArray(h.recent)
    ? h.recent.filter(
        (r): r is PracticeResult =>
          !!r && typeof r.date === 'string' && typeof r.deckName === 'string' && typeof r.leaderId === 'string' && typeof r.total === 'number' && typeof r.grade === 'string',
      )
    : [];
  return { rounds: num(h.rounds), totalSum: num(h.totalSum), streak: num(h.streak), bestStreak: num(h.bestStreak), recent: recent.slice(0, RECENT_RESULTS) };
}

// ---------- How other players decided (ticket #168) ----------
//
// Players practice with their own decks, so the same hand practically never repeats: results are
// grouped by *kind* of hand. A bucket is the Leader, going first or second, and a rough profile of
// the first hand dealt. The server (web/worker/practice.ts) keeps running totals per bucket only.

/** Rounds a bucket needs before its percentages are shown. */
export const STATS_MIN_ROUNDS = 20;
/** What the server accepts as a bucket (checked again there). */
export const BUCKET_PATTERN = /^[A-Z0-9]{1,8}-\d{3}:[fs]:l[0-4]:c[0-3]:b[0-2]$/;

/**
 * "OP01-001:f:l2:c1:b0": Leader, going (f)irst or (s)econd, Characters and Stages costing 2 or
 * less (l, up to 4), counter band (c: 0–1000, 2000–3000, 4000–5000, 6000+) and cards costing 5 or
 * more (b, up to 2). Null for a Leader ID the server wouldn't take.
 */
export function handBucket(rules: PracticeRules, hand: string[], goingFirst: boolean): string | null {
  const cards = hand.map((id) => card(rules, id));
  const low = cards.filter((c) => (c.category === 'Character' || c.category === 'Stage') && (c.cost ?? 0) <= 2).length;
  const counter = cards.reduce((sum, c) => sum + (c.counter ?? 0), 0);
  const big = cards.filter((c) => (c.cost ?? 0) >= 5).length;
  const bucket = `${rules.leader.id}:${goingFirst ? 'f' : 's'}:l${Math.min(low, 4)}:c${Math.floor(Math.min(counter, 6000) / 2000)}:b${Math.min(big, 2)}`;
  return BUCKET_PATTERN.test(bucket) ? bucket : null;
}

const COUNTER_BANDS = ['0–1000 counter', '2000–3000 counter', '4000–5000 counter', '6000+ counter'];

/** "Going first, 2 Characters/Stages costing 2 or less, 2000–3000 counter, no cards costing 5+". */
export function describeBucket(bucket: string): string {
  const m = /:([fs]):l(\d):c(\d):b(\d)$/.exec(bucket);
  if (!m) return '';
  const low = Number(m[2]);
  const big = Number(m[4]);
  return [
    m[1] === 'f' ? 'Going first' : 'Going second',
    `${low === 4 ? '4+' : low} ${low === 1 ? 'Character/Stage' : 'Characters/Stages'} costing 2 or less`,
    COUNTER_BANDS[Number(m[3])],
    big === 0 ? 'no cards costing 5+' : big === 1 ? '1 card costing 5+' : '2+ cards costing 5+',
  ].join(', ');
}

/** Running totals for one bucket, as the server returns them. */
export interface PracticeStats {
  kept: number;
  mulliganed: number;
  /** Sums of the round grades (0–100) of each choice. */
  keptTotal: number;
  mulliganedTotal: number;
}

/** Reads the server's answer, or null if it isn't one. */
export function parseStats(raw: unknown): PracticeStats | null {
  if (!raw || typeof raw !== 'object') return null;
  const r = raw as Record<string, unknown>;
  const n = (v: unknown) => (typeof v === 'number' && Number.isInteger(v) && v >= 0 ? v : null);
  const kept = n(r.kept);
  const mulliganed = n(r.mulliganed);
  const keptTotal = n(r.keptTotal);
  const mulliganedTotal = n(r.mulliganedTotal);
  if (kept === null || mulliganed === null || keptTotal === null || mulliganedTotal === null) return null;
  return { kept, mulliganed, keptTotal, mulliganedTotal };
}

/** The lines shown on the results screen: how others decided, and how each choice went for them. */
export function statsSummary(stats: PracticeStats, kept: boolean): string[] {
  const rounds = stats.kept + stats.mulliganed;
  if (rounds < STATS_MIN_ROUNDS) return [`Not enough players yet: ${rounds} of ${STATS_MIN_ROUNDS} rounds with hands like this.`];
  const keptShare = Math.round((100 * stats.kept) / rounds);
  const lines = [`${keptShare}% of players kept hands like this and ${100 - keptShare}% mulliganed (${rounds} rounds).`];
  const mostKept = stats.kept > stats.mulliganed;
  if (stats.kept === stats.mulliganed) lines.push('Players are split on hands like this.');
  else if (mostKept === kept) lines.push(`You ${kept ? 'kept' : 'mulliganed'}, like most players.`);
  else lines.push(`You ${kept ? 'kept' : 'mulliganed'}; most players ${kept ? 'mulliganed' : 'kept'}.`);
  const average = (sum: number, n: number) => Math.round(sum / n);
  const grades: string[] = [];
  if (stats.kept > 0) {
    const a = average(stats.keptTotal, stats.kept);
    grades.push(`players who kept averaged ${letterGrade(a)} (${a})`);
  }
  if (stats.mulliganed > 0) {
    const a = average(stats.mulliganedTotal, stats.mulliganed);
    grades.push(`players who mulliganed averaged ${letterGrade(a)} (${a})`);
  }
  const text = grades.join(' and ');
  lines.push(text.charAt(0).toUpperCase() + text.slice(1) + '.');
  return lines;
}
