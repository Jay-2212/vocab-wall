export interface ScoreInput {
  weight: number;
  added_at: string;
  times_shown: number;
  known: boolean;
}

const DAY_MS = 86_400_000;

/**
 * score = weight × recency × novelty × unknownBoost
 *   recency      = 1 + 2·exp(−ageDays/7)
 *   novelty      = 1 / (1 + 0.15·times_shown)
 *   unknownBoost = known ? 0.25 : 1
 * Rounded to 4 decimals.
 */
export function scoreWord(w: ScoreInput, now: number = Date.now()): number {
  const added = Date.parse(w.added_at);
  const ageDays = Number.isFinite(added) ? Math.max(0, (now - added) / DAY_MS) : 0;
  const recency = 1 + 2 * Math.exp(-ageDays / 7);
  const novelty = 1 / (1 + 0.15 * Math.max(0, w.times_shown));
  const unknownBoost = w.known ? 0.25 : 1;
  const weight = Number.isFinite(w.weight) ? w.weight : 1;
  const score = weight * recency * novelty * unknownBoost;
  return Math.round(score * 10_000) / 10_000;
}
