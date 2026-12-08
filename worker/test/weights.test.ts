import { describe, expect, it } from "vitest";
import { scoreWord } from "../src/weights";

const NOW = Date.parse("2026-12-08T00:00:00Z");
const daysAgo = (d: number) => new Date(NOW - d * 86_400_000).toISOString();
const base = { weight: 1, added_at: daysAgo(0), times_shown: 0, known: false };

describe("scoreWord", () => {
  it("brand-new unshown unknown word scores 3", () => {
    expect(scoreWord(base, NOW)).toBe(3);
  });

  it("matches the formula and rounds to 4 decimals", () => {
    const s = scoreWord({ weight: 2, added_at: daysAgo(7), times_shown: 2, known: false }, NOW);
    const expected = 2 * (1 + 2 * Math.exp(-1)) * (1 / 1.3);
    expect(s).toBe(Math.round(expected * 10_000) / 10_000);
    expect(String(s).split(".")[1]?.length ?? 0).toBeLessThanOrEqual(4);
  });

  it("newer > older", () => {
    const ages = [0, 1, 3, 7, 14, 30, 90];
    const scores = ages.map((d) => scoreWord({ ...base, added_at: daysAgo(d) }, NOW));
    for (let i = 1; i < scores.length; i++) expect(scores[i - 1]!).toBeGreaterThan(scores[i]!);
    // Decays toward 1× recency for very old words.
    expect(scoreWord({ ...base, added_at: daysAgo(365) }, NOW)).toBeCloseTo(1, 3);
  });

  it("fewer shown > more shown", () => {
    const scores = [0, 1, 2, 5, 20].map((n) => scoreWord({ ...base, times_shown: n }, NOW));
    for (let i = 1; i < scores.length; i++) expect(scores[i - 1]!).toBeGreaterThan(scores[i]!);
  });

  it("unknown > known (0.25×)", () => {
    const unknown = scoreWord(base, NOW);
    const known = scoreWord({ ...base, known: true }, NOW);
    expect(unknown).toBeGreaterThan(known);
    expect(known).toBeCloseTo(unknown * 0.25, 4);
  });

  it("scales linearly with weight", () => {
    expect(scoreWord({ ...base, weight: 2 }, NOW)).toBe(6);
  });

  it("future or invalid dates do not explode", () => {
    expect(scoreWord({ ...base, added_at: daysAgo(-5) }, NOW)).toBe(3);
    expect(scoreWord({ ...base, added_at: "not-a-date" }, NOW)).toBe(3);
  });
});
