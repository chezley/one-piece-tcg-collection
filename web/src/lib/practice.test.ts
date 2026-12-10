// Same cases as OnePieceTCG/OnePieceTCGTests/PracticeTests.swift and android/app/src/test/…/domain/PracticeTest.kt.
import { describe, expect, it } from 'vitest';
import { dealHand, seededRandom } from './handOdds';
import {
  addResult,
  apply,
  averageGrade,
  averageHandScore,
  bestLine,
  canActivate,
  cannotPlay,
  canPractice,
  curveCost,
  decide,
  decisionScore,
  describeAction,
  describeBucket,
  donAbilities,
  donDeckSize,
  EMPTY_HISTORY,
  goingFirstFor,
  gradeRound,
  handBucket,
  handScore,
  hasSimulatedDonEffect,
  isMainEvent,
  legalActions,
  letterGrade,
  newRound,
  parseHistory,
  parseStats,
  practiceRules,
  statsSummary,
  trashChoices,
  type PracticeCard,
  type PracticeRules,
  type PracticeState,
} from './practice';

function makeCard(id: string, category: string, cost: number | null, extra: Partial<PracticeCard> = {}): PracticeCard {
  return { id, name: id, category, cost, power: null, counter: null, colors: ['Red'], attribute: null, traits: [], effect: null, life: null, ...extra };
}

const RAMP = '[On Play] Add up to 1 DON!! card from your DON!! deck and set it as active.';
const RESTAND_MINKS = '[Activate: Main] You may rest this Character: If your Leader has the {Minks} type, set up to 1 of your DON!! cards as active.';

const leader = makeCard('L', 'Leader', null, { name: 'Test Leader', life: 5, traits: ['Minks'], power: 5000 });
const deck: Array<{ card: PracticeCard; count: number }> = [
  { card: makeCard('A', 'Character', 1, { counter: 1000, power: 2000 }), count: 8 },
  { card: makeCard('B', 'Character', 2, { counter: 1000, power: 3000 }), count: 8 },
  { card: makeCard('C', 'Character', 3, { power: 5000 }), count: 8 },
  { card: makeCard('D', 'Character', 4, { power: 6000 }), count: 6 },
  { card: makeCard('E', 'Character', 5, { power: 7000 }), count: 4 },
  { card: makeCard('R', 'Character', 2, { counter: 1000, effect: RAMP }), count: 4 },
  { card: makeCard('S', 'Character', 3, { effect: RESTAND_MINKS }), count: 4 },
  { card: makeCard('V', 'Event', 1, { effect: '[Counter] Up to 1 of your Leader or Character cards gains +2000 power during this battle.' }), count: 4 },
  { card: makeCard('W', 'Event', 2, { effect: '[Main] Add up to 1 DON!! card from your DON!! deck and set it as active.' }), count: 4 },
];
const rules = practiceRules(leader, deck);

/** A round in turn `turn`'s Main Phase with this hand and DON!!. */
function inPlay(r: PracticeRules, hand: string[], donActive: number, extra: Partial<PracticeState> = {}): PracticeState {
  const s = decide(r, newRound(r, 2), true);
  return { ...s, hand, donActive, donRested: 0, donDeck: 10 - donActive, ...extra };
}

describe('parsing effects that set DON!! as active', () => {
  it('reads ramp from an Event', () => {
    expect(donAbilities({ category: 'Event', effect: '[Main] Add up to 1 DON!! card from your DON!! deck and set it as active.' })).toEqual([
      { timing: 'main', oncePerTurn: false, cost: null, effects: [{ kind: 'rampActive', amount: 1, conditions: [] }], restrictions: [] },
    ]);
  });

  it('reads a re-stand with a rest-this cost and a Leader type condition (OP08-032)', () => {
    expect(donAbilities({ category: 'Character', effect: RESTAND_MINKS })).toEqual([
      {
        timing: 'activateMain',
        oncePerTurn: false,
        cost: { trash: 0, trashTrait: null, trashEvent: false, restSelf: true, restDon: 0 },
        effects: [{ kind: 'restand', amount: 1, conditions: [{ kind: 'leader', traits: ['Minks'], attributes: [] }] }],
        restrictions: [],
      },
    ]);
  });

  it('reads a Leader with a trash cost (OP01-031)', () => {
    const [ab] = donAbilities({
      category: 'Leader',
      effect: '[Activate: Main] [Once Per Turn] You can trash 1 {Land of Wano} type card from your hand: Set up to 2 of your DON!! cards as active.',
    });
    expect(ab.oncePerTurn).toBe(true);
    expect(ab.cost).toEqual({ trash: 1, trashTrait: 'Land of Wano', trashEvent: false, restSelf: false, restDon: 0 });
    expect(ab.effects).toEqual([{ kind: 'restand', amount: 2, conditions: [] }]);
  });

  it('reads a Leader trigger on playing a Character with no base effect (OP02-026)', () => {
    expect(
      donAbilities({
        category: 'Leader',
        effect: '[Once Per Turn] When you play a Character with no base effect from your hand, if you have 3 or less Characters, set up to 2 of your DON!! cards as active.',
      }),
    ).toEqual([
      {
        timing: 'playVanilla',
        oncePerTurn: true,
        cost: null,
        effects: [{ kind: 'restand', amount: 2, conditions: [{ kind: 'count', what: 'characters', n: 3, atMost: true }] }],
        restrictions: [],
      },
    ]);
  });

  it('reads follow-up limits', () => {
    expect(
      donAbilities({
        category: 'Character',
        effect: '[Activate: Main] Set up to 1 of your DON!! cards as active. Then, you cannot set DON!! cards as active using Character effects during this turn.',
      })[0].restrictions,
    ).toEqual([{ kind: 'noCharacterDonEffects' }]);
    expect(
      donAbilities({
        category: 'Character',
        effect: '[On Play] Set up to 2 of your DON!! cards as active. Then, you cannot play Character cards with a base cost of 5 or more during this turn.',
      })[0].restrictions,
    ).toEqual([{ kind: 'characterCostBelow', cost: 5 }]);
    expect(
      donAbilities({ category: 'Character', effect: '[On Play] Set all of your DON!! cards as active. Then, you cannot play cards from your hand during this turn.' })[0],
    ).toMatchObject({ effects: [{ kind: 'restand', amount: 10 }], restrictions: [{ kind: 'noCards' }] });
  });

  it('reads a rest-DON!! cost written as a circled number (ST10-009)', () => {
    expect(
      donAbilities({
        category: 'Character',
        effect: '[On Play] ➀ (You may rest the specified number of DON!! cards in your cost area.): Add up to 1 DON!! card from your DON!! deck and set it as active.',
      })[0].cost,
    ).toEqual({ trash: 0, trashTrait: null, trashEvent: false, restSelf: false, restDon: 1 });
  });

  it('reads an extra rested DON!! next to an active one (OP16-075)', () => {
    expect(
      donAbilities({
        category: 'Character',
        effect: '[On Play] If your Leader has the {Navy} type, add up to 1 DON!! card from your DON!! deck and set it as active, and add up to 1 additional DON!! card and rest it.',
      })[0].effects.map((e) => [e.kind, e.amount]),
    ).toEqual([
      ['rampActive', 1],
      ['rampRested', 1],
    ]);
  });

  it('reads several conditions, names and attributes', () => {
    expect(
      donAbilities({
        category: 'Character',
        effect: '[On Play]/[When Attacking] If your Leader has the {Supernovas} type and you have no other [Cavendish] Characters, set up to 2 of your DON!! cards as active.',
      })[0].effects[0].conditions,
    ).toEqual([
      { kind: 'leader', traits: ['Supernovas'], attributes: [] },
      { kind: 'noOtherNamed', name: 'Cavendish' },
    ]);
    expect(
      donAbilities({
        category: 'Character',
        effect: '[Blocker] (After your opponent declares an attack, you may rest this card to make it the new target of the attack.) [On Play] If your Leader has the {FILM} type or the <Strike> attribute, set up to 1 of your DON!! cards as active.',
      })[0].effects[0].conditions,
    ).toEqual([{ kind: 'leader', traits: ['FILM'], attributes: ['Strike'] }]);
  });

  it('drops effects whose condition is about the opponent', () => {
    const [ab] = donAbilities({
      category: 'Event',
      effect:
        '[Main] Add up to 1 DON!! card from your DON!! deck and set it as active. Then, if your opponent has a Character with 6000 power or more, add up to 1 DON!! card from your DON!! deck and set it as active.',
    });
    expect(ab.effects).toEqual([{ kind: 'rampActive', amount: 1, conditions: [] }]);
    expect(
      donAbilities({
        category: 'Character',
        effect:
          "[On Play] If your Leader has the {Foxy Pirates} type and the number of DON!! cards on your field is equal to or less than the number on your opponent's field, add up to 1 DON!! card from your DON!! deck and set it as active.",
      }),
    ).toEqual([]);
  });

  it('ignores effects that happen outside your Main Phase, or later in the turn', () => {
    const none = [
      { category: 'Character', effect: '[End of Your Turn] Set up to 1 of your DON!! cards as active.' },
      { category: 'Character', effect: '[DON!! x2] [When Attacking] Set up to 1 of your DON!! cards as active.' },
      {
        category: 'Character',
        effect:
          '[On Play] If your Leader has the {Supernovas} type, rest up to 1 of your opponent\'s Characters with a cost of 5 or less. Then, set up to 1 of your DON!! cards as active at the end of this turn.',
      },
      { category: 'Event', effect: '[Counter] Up to 1 of your Leader or Character cards gains +2000 power during this battle. Then, set up to 1 of your DON!! cards as active.' },
      { category: 'Character', effect: '[On Play] Look at 5 cards from the top of your deck; reveal up to 1 card and add it to your hand.' },
      { category: 'Character', effect: null },
    ];
    for (const c of none) expect(donAbilities(c)).toEqual([]);
  });

  it('skips effects whose cost it cannot play', () => {
    expect(
      donAbilities({
        category: 'Character',
        effect:
          '[On Play] You may add 1 card from the top of your Life cards to your hand: If your Leader has the {Kid Pirates} type, add up to 1 DON!! card from your DON!! deck and set it as active.',
      }),
    ).toEqual([]);
    expect(
      donAbilities({
        category: 'Character',
        effect: '[On Play] DON!! −2 (You may return the specified number of DON!! cards from your field to your DON!! deck.): Add up to 1 DON!! card from your DON!! deck and set it as active.',
      }),
    ).toEqual([]);
  });

  it('tells Main Events, badges and DON!! deck size', () => {
    expect(isMainEvent({ category: 'Event', effect: '[Main] Draw 1 card.' })).toBe(true);
    expect(isMainEvent({ category: 'Event', effect: '[Counter] Up to 1 of your Leader gains +2000 power during this battle.' })).toBe(false);
    expect(hasSimulatedDonEffect({ category: 'Character', effect: RAMP })).toBe(true);
    expect(hasSimulatedDonEffect({ category: 'Character', effect: '[Blocker]' })).toBe(false);
    expect(donDeckSize({ effect: 'Under the rules of this game, your DON!! deck consists of 6 cards. [Activate: Main] …' })).toBe(6);
    expect(donDeckSize(leader)).toBe(10);
  });
});

describe('a round', () => {
  it('deals the same hand as the test hand for the same seed, and picks the turn order from it', () => {
    const s = newRound(rules, 12345);
    expect(s.original).toEqual(dealHand(rules.counts, seededRandom(12345), true).order);
    expect(s.hand).toEqual(s.original.slice(0, 5));
    expect(goingFirstFor(12344)).toBe(true);
    expect(goingFirstFor(12345)).toBe(false);
    expect(canPractice(leader, 50)).toBe(true);
    expect(canPractice(leader, 12)).toBe(false);
    expect(canPractice(null, 50)).toBe(false);
  });

  it('keeps or mulligans, then deals DON!! and draws each turn', () => {
    const first = decide(rules, newRound(rules, 2), true);
    expect(first.goingFirst).toBe(true);
    expect([first.turn, first.hand.length, first.donActive, first.donDeck]).toEqual([1, 5, 1, 9]);
    const t2 = apply(rules, first, { type: 'endTurn' });
    expect([t2.turn, t2.hand.length, t2.donActive]).toEqual([2, 6, 3]);
    expect(t2.hand[5]).toBe(t2.original[10]);
    const t3 = apply(rules, t2, { type: 'endTurn' });
    expect([t3.turn, t3.hand.length, t3.donActive]).toEqual([3, 7, 5]);
    expect(apply(rules, t3, { type: 'endTurn' }).phase).toBe('done');

    const second = decide(rules, newRound(rules, 3), false);
    expect(second.goingFirst).toBe(false);
    expect(second.mulliganed).toBe(true);
    expect(second.hand.slice(0, 5)).toEqual(second.reshuffled.slice(0, 5));
    expect([second.hand.length, second.donActive]).toEqual([6, 2]);
  });

  it('pays for cards and refreshes DON!! at the start of the turn', () => {
    let s = inPlay(rules, ['B', 'C', 'V'], 3);
    expect(cannotPlay(rules, s, 'V')).toBe('Counter Event');
    s = apply(rules, s, { type: 'play', card: 'B', pay: true, trash: [] });
    expect([s.donActive, s.donRested, s.boardCost]).toEqual([1, 2, 2]);
    expect(cannotPlay(rules, s, 'C')).toBe('Not enough DON!!');
    s = apply(rules, s, { type: 'endTurn' });
    expect([s.donActive, s.donRested]).toEqual([5, 0]);
  });

  it('ramps an active DON!! when a card is played', () => {
    let s = inPlay(rules, ['R', 'A'], 2);
    s = apply(rules, s, { type: 'play', card: 'R', pay: true, trash: [] });
    expect([s.donActive, s.donRested, s.donDeck]).toEqual([1, 2, 7]);
    s = apply(rules, s, { type: 'play', card: 'A', pay: true, trash: [] });
    expect(s.boardCost).toBe(3);
  });

  it('re-stands DON!! with an Activate: Main effect, once, and only if the Leader qualifies', () => {
    let s = inPlay(rules, ['S', 'B'], 3);
    s = apply(rules, s, { type: 'play', card: 'S', pay: true, trash: [] });
    expect(canActivate(rules, s, 'S', 0)).toBe(true);
    s = apply(rules, s, { type: 'activate', source: 'S', ability: 0, trash: [] });
    expect([s.donActive, s.donRested]).toEqual([1, 2]);
    expect(s.characters).toEqual([{ id: 'S', rested: true }]);
    expect(canActivate(rules, s, 'S', 0)).toBe(false);

    const noMinks = practiceRules({ ...leader, traits: [] }, deck);
    let t = inPlay(noMinks, ['S'], 3);
    t = apply(noMinks, t, { type: 'play', card: 'S', pay: true, trash: [] });
    t = apply(noMinks, t, { type: 'activate', source: 'S', ability: 0, trash: [] });
    expect([t.donActive, t.donRested]).toEqual([0, 3]);
  });

  it('applies follow-up limits and Leader triggers', () => {
    const limiter = makeCard('X', 'Character', 4, {
      effect: '[On Play] Set up to 2 of your DON!! cards as active. Then, you cannot play Character cards with a base cost of 5 or more during this turn.',
    });
    const vanillaLeader = makeCard('VL', 'Leader', null, {
      life: 4,
      effect: '[Once Per Turn] When you play a Character with no base effect from your hand, if you have 3 or less Characters, set up to 2 of your DON!! cards as active.',
    });
    const r = practiceRules(vanillaLeader, [...deck, { card: limiter, count: 1 }]);
    expect(r.life).toBe(4);
    let s = inPlay(r, ['X', 'E', 'A', 'C'], 5);
    s = apply(r, s, { type: 'play', card: 'X', pay: true, trash: [] });
    expect([s.donActive, s.donRested]).toEqual([3, 2]);
    expect(cannotPlay(r, s, 'E')).toBe("You can't play Characters costing 5 or more this turn");
    s = apply(r, s, { type: 'play', card: 'C', pay: true, trash: [] });
    expect([s.donActive, s.donRested]).toEqual([2, 3]);
    s = apply(r, s, { type: 'play', card: 'A', pay: true, trash: [] });
    expect([s.donActive, s.donRested]).toEqual([1, 4]);
  });

  it('pays an optional trash cost only when asked', () => {
    const trasher = makeCard('T', 'Character', 3, {
      effect: '[On Play] You may trash 1 card from your hand: Add up to 1 DON!! card from your DON!! deck and set it as active.',
    });
    const r = practiceRules(leader, [...deck, { card: trasher, count: 1 }]);
    const s = inPlay(r, ['T', 'A', 'A', 'B'], 3);
    expect(trashChoices(r, ['A', 'A', 'B'], { trash: 1, trashTrait: null, trashEvent: false, restSelf: false, restDon: 0 })).toEqual([['A'], ['B']]);
    expect(legalActions(r, s).filter((a) => a.type === 'play' && a.card === 'T')).toEqual([
      { type: 'play', card: 'T', pay: true, trash: ['A'] },
      { type: 'play', card: 'T', pay: true, trash: ['B'] },
      { type: 'play', card: 'T', pay: false, trash: [] },
    ]);
    const paid = apply(r, s, { type: 'play', card: 'T', pay: true, trash: ['B'] });
    expect([paid.donActive, paid.hand, paid.trash]).toEqual([1, ['A', 'A'], ['B']]);
    const unpaid = apply(r, s, { type: 'play', card: 'T', pay: false, trash: [] });
    expect([unpaid.donActive, unpaid.hand]).toEqual([0, ['A', 'A', 'B']]);
    expect(describeAction(r, { type: 'play', card: 'T', pay: true, trash: ['B'] })).toBe('Play T (3), trashing B');
    expect(describeAction(r, { type: 'play', card: 'T', pay: false, trash: [] })).toBe('Play T (3), without its effect');
  });
});

describe('the best line', () => {
  it('uses ramp to put more on the board', () => {
    // Turn 1 going first (1 DON!!), with W in hand: W costs 2, so it can't be played yet.
    const s = inPlay(rules, ['A', 'R', 'C', 'W', 'D'], 1);
    const best = bestLine(rules, s);
    expect(best.boardCost).toBeGreaterThanOrEqual(1);
    const firstTurn = best.actions.filter((a) => a.turn === s.turn && a.action.type === 'play');
    expect(firstTurn).toEqual([{ turn: 1, action: { type: 'play', card: 'A', pay: true, trash: [] } }]);
  });

  it('beats or equals any line a player can take', () => {
    const start = decide(rules, newRound(rules, 777), true);
    const best = bestLine(rules, start);
    // A simple greedy player: play the most expensive card it can, until it can't.
    let s = start;
    while (s.phase === 'play') {
      const plays = legalActions(rules, s).filter((a) => a.type === 'play' && a.pay);
      const pick = plays.sort((a, b) => (rules.cards.get(b.type === 'play' ? b.card : '')?.cost ?? 0) - (rules.cards.get(a.type === 'play' ? a.card : '')?.cost ?? 0))[0];
      s = apply(rules, s, pick ?? { type: 'endTurn' });
    }
    expect(best.boardCost).toBeGreaterThanOrEqual(s.boardCost);
    // Replaying the best line reaches its board.
    let replay = start;
    for (const a of best.actions) replay = apply(rules, replay, a.action);
    expect(replay.boardCost).toBe(best.boardCost);
  });
});

describe('grading', () => {
  it('scores the curve a hand can play', () => {
    expect(curveCost(rules, ['A', 'B', 'C', 'D', 'E'], true)).toBe(9);
    expect(curveCost(rules, ['A', 'B', 'C', 'D', 'E'], false)).toBe(12);
    expect(curveCost(rules, ['E', 'E', 'V', 'W', 'W'], true)).toBe(5);
    expect(handScore(rules, ['A', 'B', 'C', 'D', 'E'], true)).toBe(10);
    expect(handScore(rules, ['E', 'E', 'E', 'V', 'W'], true)).toBe(3);
  });

  it('grades the keep or mulligan against the average hand', () => {
    expect(decisionScore(6, 5, true)).toEqual({ verdict: 'right', score: 100 });
    expect(decisionScore(4, 5, false)).toEqual({ verdict: 'right', score: 100 });
    expect(decisionScore(5.3, 5, false)).toEqual({ verdict: 'close', score: 100 });
    expect(decisionScore(7, 5, false)).toEqual({ verdict: 'wrong', score: 50 });
    expect(decisionScore(1, 6, true)).toEqual({ verdict: 'wrong', score: 0 });
    expect(['S', 'A', 'B', 'C', 'F']).toEqual([95, 85, 70, 50, 49].map(letterGrade));
  });

  it('gives the same numbers as the iOS app for the same seed', () => {
    expect(averageHandScore(rules, 12345, false, 200)).toBeCloseTo(AVERAGE_12345, 9);
    const s = decide(rules, newRound(rules, 12345), true);
    let played = s;
    while (played.phase === 'play') played = apply(rules, played, { type: 'endTurn' });
    const g = gradeRound(rules, played, 200);
    expect([g.handScore, g.otherScore, g.verdict, g.decisionScore, g.boardCost, g.best.boardCost, g.playScore, g.total, g.grade]).toEqual(GRADE_12345);
    // The best line: B, then D, then R (ramp), S, S's re-stand, C.
    expect(g.best.actions.map((a) => describeAction(rules, a.action))).toEqual([
      'Play B (2)',
      'End turn',
      'Play D (4)',
      'End turn',
      'Play R (2)',
      'Play S (3)',
      "Use S's effect",
      'Play C (3)',
      'End turn',
    ]);
    let replay = s;
    for (const a of g.best.actions) replay = apply(rules, replay, a.action);
    expect([gradeRound(rules, replay, 200).total, gradeRound(rules, replay, 200).grade]).toEqual([100, 'S']);
  });
});

describe('history', () => {
  it('keeps rounds, the average grade and the streak', () => {
    let h = EMPTY_HISTORY;
    expect(averageGrade(h)).toBeNull();
    for (const total of [90, 75, 40, 88, 100]) h = addResult(h, { date: '2026-12-10', deckName: 'Deck', leaderId: 'L', total, grade: letterGrade(total) });
    expect([h.rounds, h.totalSum, h.streak, h.bestStreak, h.recent.length, h.recent[0].total]).toEqual([5, 393, 2, 2, 5, 100]);
    expect(averageGrade(h)).toBe('B');
    expect(parseHistory(JSON.parse(JSON.stringify(h)))).toEqual(h);
    expect(parseHistory('nonsense')).toEqual(EMPTY_HISTORY);
    expect(parseHistory({ rounds: -3, recent: [{ date: 1 }] })).toEqual(EMPTY_HISTORY);
  });
});

describe('how other players decided', () => {
  const named = practiceRules({ ...leader, id: 'OP01-001' }, deck);

  it('groups hands into buckets by Leader, turn order and hand profile', () => {
    expect(handBucket(named, ['A', 'B', 'C', 'D', 'E'], true)).toBe('OP01-001:f:l2:c1:b1');
    expect(handBucket(named, ['A', 'A', 'B', 'R', 'V'], false)).toBe('OP01-001:s:l4:c2:b0');
    expect(handBucket(named, ['E', 'E', 'E', 'W', 'W'], true)).toBe('OP01-001:f:l0:c0:b2');
    expect(handBucket(rules, ['A', 'B', 'C', 'D', 'E'], true)).toBeNull();
    expect(describeBucket('OP01-001:f:l2:c1:b1')).toBe('Going first, 2 Characters/Stages costing 2 or less, 2000–3000 counter, 1 card costing 5+');
    expect(describeBucket('OP01-001:s:l4:c3:b0')).toBe('Going second, 4+ Characters/Stages costing 2 or less, 6000+ counter, no cards costing 5+');
    expect(describeBucket('OP01-001:s:l1:c0:b2')).toBe('Going second, 1 Character/Stage costing 2 or less, 0–1000 counter, 2+ cards costing 5+');
  });

  it('reads the server answer', () => {
    expect(parseStats({ bucket: 'x', kept: 3, mulliganed: 1, keptTotal: 250, mulliganedTotal: 80 })).toEqual({ kept: 3, mulliganed: 1, keptTotal: 250, mulliganedTotal: 80 });
    expect(parseStats({ kept: -1, mulliganed: 1, keptTotal: 0, mulliganedTotal: 0 })).toBeNull();
    expect(parseStats({ kept: 1.5, mulliganed: 1, keptTotal: 0, mulliganedTotal: 0 })).toBeNull();
    expect(parseStats('nope')).toBeNull();
  });

  it('shows shares only once enough players have played hands like this', () => {
    expect(statsSummary({ kept: 12, mulliganed: 7, keptTotal: 900, mulliganedTotal: 500 }, true)).toEqual([
      'Not enough players yet: 19 of 20 rounds with hands like this.',
    ]);
    expect(statsSummary({ kept: 17, mulliganed: 8, keptTotal: 1445, mulliganedTotal: 520 }, true)).toEqual([
      '68% of players kept hands like this and 32% mulliganed (25 rounds).',
      'You kept, like most players.',
      'Players who kept averaged A (85) and players who mulliganed averaged C (65).',
    ]);
    expect(statsSummary({ kept: 17, mulliganed: 8, keptTotal: 1445, mulliganedTotal: 520 }, false)[1]).toBe('You mulliganed; most players kept.');
    expect(statsSummary({ kept: 10, mulliganed: 10, keptTotal: 700, mulliganedTotal: 1000 }, true)).toEqual([
      '50% of players kept hands like this and 50% mulliganed (20 rounds).',
      'Players are split on hands like this.',
      'Players who kept averaged B (70) and players who mulliganed averaged S (100).',
    ]);
    expect(statsSummary({ kept: 0, mulliganed: 21, keptTotal: 0, mulliganedTotal: 1050 }, true)).toEqual([
      '0% of players kept hands like this and 100% mulliganed (21 rounds).',
      'You kept; most players mulliganed.',
      'Players who mulliganed averaged C (50).',
    ]);
  });
});

// Pinned from a run of this file; PracticeTests.swift checks the same values.
const AVERAGE_12345 = 10.8025;
const GRADE_12345: unknown[] = [12.5, 12.5, 'right', 100, 0, 14, 0, 40, 'F'];
