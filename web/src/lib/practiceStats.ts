// Sends a finished Practice round to the anonymous practice statistics (web/worker/practice.ts)
// and returns the updated totals for its kind of hand. The website calls its own origin.
// Ports: OnePieceTCG/OnePieceTCG/Practice/PracticeStatsClient.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/data/remote/PracticeStatsClient.kt.

import { parseStats, type PracticeStats } from './practice';

/** Null when offline, rate limited or the stage has no database: the results screen then says so. */
export async function sendPracticeResult(bucket: string, kept: boolean, total: number): Promise<PracticeStats | null> {
  try {
    const res = await fetch('/api/practice/result', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ bucket, choice: kept ? 'keep' : 'mulligan', total }),
    });
    if (!res.ok) return null;
    return parseStats(await res.json());
  } catch {
    return null;
  }
}
