import { SELF } from "cloudflare:test";
import { beforeEach, describe, expect, it } from "vitest";
import { BASE, TOKEN, api, postJson, resetDb, setAddedAt } from "./helpers";

beforeEach(resetDb);

const laconic = {
  word: "laconic",
  definition: "Using very few words.",
  example: "His laconic reply ended the debate.",
  part_of_speech: "Adjective",
  source: "test",
};

describe("health", () => {
  it("GET / works without auth", async () => {
    const res = await SELF.fetch(`${BASE}/`);
    expect(res.status).toBe(200);
    expect(res.headers.get("content-type")).toBe("application/json; charset=utf-8");
    expect(await res.json()).toEqual({ name: "vocab-wall", ok: true, mcp: "/mcp" });
  });

  it("unknown route → 404 JSON", async () => {
    const res = await SELF.fetch(`${BASE}/nope`);
    expect(res.status).toBe(404);
    expect(await res.json()).toEqual({ error: "not_found" });
  });

  it("unknown /api route → 404 JSON (with auth)", async () => {
    const res = await api("/api/nope");
    expect(res.status).toBe(404);
  });

  it("wrong method → 405 JSON", async () => {
    const res = await api("/api/words", { method: "DELETE" });
    expect(res.status).toBe(405);
    expect(await res.json()).toEqual({ error: "method_not_allowed" });
    const res2 = await api("/api/words/1/known", { method: "GET" });
    expect(res2.status).toBe(405);
  });
});

describe("auth", () => {
  it("no token → 401", async () => {
    const res = await SELF.fetch(`${BASE}/api/words`);
    expect(res.status).toBe(401);
    expect(res.headers.get("WWW-Authenticate")).toMatch(/^Bearer/);
    expect(await res.json()).toEqual({ error: "unauthorized" });
  });

  it("wrong token → 401 and does not echo it", async () => {
    const wrong = "wrong-token-abc123-SHOULD-NOT-ECHO";
    const res = await SELF.fetch(`${BASE}/api/words`, {
      headers: { Authorization: `Bearer ${wrong}` },
    });
    expect(res.status).toBe(401);
    const text = await res.text();
    expect(text).not.toContain(wrong);
    expect(text).not.toContain(TOKEN);
    for (const [, v] of res.headers) expect(v).not.toContain(wrong);
  });

  it("token prefix / non-bearer scheme → 401", async () => {
    for (const h of [`Bearer ${TOKEN.slice(0, -1)}`, `Basic ${TOKEN}`, `Bearer`, TOKEN]) {
      const res = await SELF.fetch(`${BASE}/api/words`, { headers: { Authorization: h } });
      expect(res.status, h).toBe(401);
    }
  });

  it("correct token → 200", async () => {
    const res = await api("/api/words");
    expect(res.status).toBe(200);
  });
});

describe("POST /api/words", () => {
  it("adds a single word and normalizes part_of_speech", async () => {
    const res = await postJson("/api/words", laconic);
    expect(res.status).toBe(200);
    const body = (await res.json()) as any;
    expect(body.added).toBe(1);
    expect(body.updated).toBe(0);
    expect(body.words[0]).toMatchObject({ word: "laconic", status: "added" });

    const list = (await (await api("/api/words")).json()) as any;
    expect(list.words[0]).toMatchObject({
      word: "laconic",
      part_of_speech: "adjective",
      known: false,
      times_shown: 0,
      total_visible_ms: 0,
      last_shown_at: null,
      weight: 1,
      source: "test",
    });
    expect(typeof list.words[0].score).toBe("number");
  });

  it("adds a batch and dedupes within it (last wins)", async () => {
    const res = await postJson("/api/words", {
      words: [
        { word: "ephemeral", definition: "first" },
        { word: "mitigate", definition: "To lessen." },
        { word: "EPHEMERAL", definition: "Lasting a very short time." },
      ],
    });
    const body = (await res.json()) as any;
    expect(body.added).toBe(2);
    expect(body.words).toHaveLength(2);
    const list = (await (await api("/api/words")).json()) as any;
    const eph = list.words.find((w: any) => w.word.toLowerCase() === "ephemeral");
    expect(eph.definition).toBe("Lasting a very short time.");
  });

  it("case-insensitive upsert keeps known state and one row", async () => {
    const first = (await (await postJson("/api/words", { ...laconic, word: "Laconic" })).json()) as any;
    const id = first.words[0].id;
    await postJson(`/api/words/${id}/known`, { known: true });

    const res = await postJson("/api/words", {
      word: "laconic",
      definition: "Concise to the point of seeming curt.",
    });
    const body = (await res.json()) as any;
    expect(body).toMatchObject({ added: 0, updated: 1 });
    expect(body.words[0]).toMatchObject({ id, status: "updated" });

    const all = (await (await api("/api/words?include_known=1")).json()) as any;
    expect(all.count).toBe(1);
    expect(all.words[0]).toMatchObject({
      id,
      known: true,
      definition: "Concise to the point of seeming curt.",
      // Empty fields in the update keep the old values.
      example: laconic.example,
      source: "test",
    });
  });

  it("handles >90 words (chunked existence check)", async () => {
    const words = Array.from({ length: 150 }, (_, i) => ({ word: `w${i}`, definition: `d${i}` }));
    const a = (await (await postJson("/api/words", { words })).json()) as any;
    expect(a).toMatchObject({ added: 150, updated: 0 });
    const b = (await (await postJson("/api/words", { words })).json()) as any;
    expect(b).toMatchObject({ added: 0, updated: 150 });
  });

  it("invalid JSON → 400", async () => {
    const res = await api("/api/words", { method: "POST", body: "{not json" });
    expect(res.status).toBe(400);
    expect(((await res.json()) as any).error).toBe("invalid_json");
  });

  it("validation errors → 400 with details", async () => {
    const cases: unknown[] = [
      { word: "", definition: "x" },
      { word: "   ", definition: "x" },
      { word: "a".repeat(65), definition: "x" },
      { word: "ok", definition: "" },
      { word: "ok", definition: "x".repeat(301) },
      { words: [] },
      { words: Array.from({ length: 201 }, (_, i) => ({ word: `w${i}`, definition: "d" })) },
      {},
    ];
    for (const c of cases) {
      const res = await postJson("/api/words", c);
      expect(res.status).toBe(400);
      const body = (await res.json()) as any;
      expect(body.error).toBe("invalid_body");
      expect(Array.isArray(body.details)).toBe(true);
    }
    // Nothing was written.
    const list = (await (await api("/api/words?include_known=1")).json()) as any;
    expect(list.count).toBe(0);
  });
});

describe("GET /api/words", () => {
  it("excludes known by default, sorts by score, include_known=1 includes", async () => {
    await postJson("/api/words", {
      words: [
        { word: "old", definition: "old word" },
        { word: "fresh", definition: "fresh word" },
        { word: "known", definition: "known word" },
        { word: "middle", definition: "middle word" },
      ],
    });
    await setAddedAt("old", new Date(Date.now() - 60 * 86_400_000).toISOString());
    await setAddedAt("middle", new Date(Date.now() - 5 * 86_400_000).toISOString());
    const all = (await (await api("/api/words?include_known=1")).json()) as any;
    const knownId = all.words.find((w: any) => w.word === "known").id;
    await postJson(`/api/words/${knownId}/known`, {});

    const res = await api("/api/words");
    const body = (await res.json()) as any;
    expect(body.count).toBe(3);
    expect(typeof body.generated_at).toBe("string");
    expect(body.words.map((w: any) => w.word)).toEqual(["fresh", "middle", "old"]);
    const scores = body.words.map((w: any) => w.score);
    expect([...scores].sort((a, b) => b - a)).toEqual(scores);

    const inc = (await (await api("/api/words?include_known=1")).json()) as any;
    expect(inc.count).toBe(4);
    expect(inc.words.some((w: any) => w.word === "known" && w.known === true)).toBe(true);
  });

  it("respects limit and caps at 1000", async () => {
    const words = Array.from({ length: 5 }, (_, i) => ({ word: `w${i}`, definition: "d" }));
    await postJson("/api/words", { words });
    expect(((await (await api("/api/words?limit=2")).json()) as any).count).toBe(2);
    expect(((await (await api("/api/words?limit=5000")).json()) as any).count).toBe(5);
    expect((await api("/api/words?limit=abc")).status).toBe(400);
  });
});

describe("POST /api/words/:id/known and /shown", () => {
  it("toggles known, 404 on missing", async () => {
    const added = (await (await postJson("/api/words", laconic)).json()) as any;
    const id = added.words[0].id;

    let res = await api(`/api/words/${id}/known`, { method: "POST" });
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ id, word: "laconic", known: true });
    expect(((await (await api("/api/words")).json()) as any).count).toBe(0);

    res = await postJson(`/api/words/${id}/known`, { known: false });
    expect(await res.json()).toEqual({ id, word: "laconic", known: false });
    expect(((await (await api("/api/words")).json()) as any).count).toBe(1);

    res = await postJson(`/api/words/999999/known`, { known: true });
    expect(res.status).toBe(404);

    res = await postJson(`/api/words/${id}/known`, { known: "yes" });
    expect(res.status).toBe(400);
  });

  it("increments times_shown (old clients: no body or {})", async () => {
    const added = (await (await postJson("/api/words", laconic)).json()) as any;
    const id = added.words[0].id;
    const before = Date.now();
    await api(`/api/words/${id}/shown`, { method: "POST" });
    const res = await postJson(`/api/words/${id}/shown`, {});
    expect(res.status).toBe(200);
    const body = (await res.json()) as any;
    expect(body).toMatchObject({ id, times_shown: 2, total_visible_ms: 0 });
    expect(Date.parse(body.last_shown_at)).toBeGreaterThanOrEqual(before - 1000);
    expect((await api(`/api/words/999999/shown`, { method: "POST" })).status).toBe(404);
    expect((await postJson(`/api/words/999999/shown`, { visible_ms: 5 })).status).toBe(404);
  });
});

describe("POST /api/words/:id/shown with an impression body", () => {
  async function addOne(): Promise<number> {
    const added = (await (await postJson("/api/words", laconic)).json()) as any;
    return added.words[0].id;
  }

  it("adds visible_ms and stores shown_at, exposed in GET /api/words", async () => {
    const id = await addOne();
    let res = await postJson(`/api/words/${id}/shown`, { visible_ms: 12_500, shown_at: "2026-12-23T10:00:00.000Z" });
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({
      id,
      times_shown: 1,
      total_visible_ms: 12_500,
      last_shown_at: "2026-12-23T10:00:00.000Z",
    });
    // Offsets are normalised to UTC.
    res = await postJson(`/api/words/${id}/shown`, { visible_ms: 500, shown_at: "2026-12-23T18:15:00+05:30" });
    expect(await res.json()).toEqual({
      id,
      times_shown: 2,
      total_visible_ms: 13_000,
      last_shown_at: "2026-12-23T12:45:00.000Z",
    });

    const list = (await (await api("/api/words")).json()) as any;
    expect(list.words[0]).toMatchObject({ id, times_shown: 2, total_visible_ms: 13_000, last_shown_at: "2026-12-23T12:45:00.000Z" });
  });

  it("a late offline report never moves last_shown_at backwards", async () => {
    const id = await addOne();
    await postJson(`/api/words/${id}/shown`, { visible_ms: 1000, shown_at: "2026-12-23T12:00:00Z" });
    const res = await postJson(`/api/words/${id}/shown`, { visible_ms: 2000, shown_at: "2026-12-22T08:00:00Z" });
    expect(await res.json()).toMatchObject({ times_shown: 2, total_visible_ms: 3000, last_shown_at: "2026-12-23T12:00:00.000Z" });
  });

  it("caps visible_ms at 24 h and clamps a future shown_at to now", async () => {
    const id = await addOne();
    const before = Date.now();
    const res = await postJson(`/api/words/${id}/shown`, { visible_ms: 10 * 86_400_000, shown_at: "2099-01-01T00:00:00Z" });
    const body = (await res.json()) as any;
    expect(body.total_visible_ms).toBe(86_400_000);
    expect(Date.parse(body.last_shown_at)).toBeLessThanOrEqual(Date.now() + 1000);
    expect(Date.parse(body.last_shown_at)).toBeGreaterThanOrEqual(before - 1000);
  });

  it("rejects bad values with 400 and changes nothing", async () => {
    const id = await addOne();
    for (const bad of [{ visible_ms: -1 }, { visible_ms: 1.5 }, { visible_ms: "10" }, { shown_at: "yesterday" }, { shown_at: 5 }]) {
      const res = await postJson(`/api/words/${id}/shown`, bad);
      expect(res.status).toBe(400);
      expect(((await res.json()) as any).error).toBe("invalid_body");
    }
    const bad = await api(`/api/words/${id}/shown`, { method: "POST", body: "{not json", headers: { "Content-Type": "application/json" } });
    expect(bad.status).toBe(400);
    const list = (await (await api("/api/words")).json()) as any;
    expect(list.words[0]).toMatchObject({ times_shown: 0, total_visible_ms: 0, last_shown_at: null });
  });

  it("still requires the token", async () => {
    const id = await addOne();
    const res = await SELF.fetch(`${BASE}/api/words/${id}/shown`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ visible_ms: 1000 }),
    });
    expect(res.status).toBe(401);
  });
});
