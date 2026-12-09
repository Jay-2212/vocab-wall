import { SELF, env } from "cloudflare:test";
import { beforeEach, describe, expect, it } from "vitest";
import { BASE, TOKEN, api, callTool, postJson, resetDb, rpc } from "./helpers";

/** True when a tools/call was rejected, either by zod (JSON-RPC error) or by the handler (isError). */
async function toolRejected(name: string, args: Record<string, unknown>): Promise<boolean> {
  const res = await rpc("tools/call", { name, arguments: args });
  const body = (await res.json()) as any;
  return body.error !== undefined || body.result?.isError === true;
}

beforeEach(resetDb);

const parse = (r: { content: { text: string }[] }) => JSON.parse(r.content[0]!.text);

const title = "'Definitely' options are usually traps";
const tip = {
  title,
  body: "Absolute words like definitely rarely appear in correct RC or CR answers.",
  tag: "LR",
  example: "Prefer the option that hedges.",
  source: "gemini-2026-12-09",
};

describe("migration 0003", () => {
  it("rows inserted without kind default to 'word'", async () => {
    await env.DB.prepare("INSERT INTO words (word, word_key, definition) VALUES ('raw', 'raw', 'd')").run();
    const row = await env.DB.prepare("SELECT kind FROM words WHERE word_key = 'raw'").first<{ kind: string }>();
    expect(row?.kind).toBe("word");
  });

  it("creates idx_words_kind", async () => {
    const { results } = await env.DB.prepare("PRAGMA index_list('words')").all<{ name: string }>();
    expect(results.map((r) => r.name)).toContain("idx_words_kind");
  });

  it("a word and a tip with the same text both exist (keys differ by prefix)", async () => {
    await callTool("add_words", { words: [{ word: title, definition: "A word with that text." }] });
    const r = parse(await callTool("add_tips", { tips: [tip] }));
    expect(r).toMatchObject({ added: 1, updated: 0 });
    const rows = await env.DB.prepare("SELECT kind, word_key FROM words ORDER BY kind").all<{
      kind: string;
      word_key: string;
    }>();
    expect(rows.results).toEqual([
      { kind: "tip", word_key: `tip:${title.toLowerCase()}` },
      { kind: "word", word_key: title.toLowerCase() },
    ]);
  });
});

describe("add_tips (MCP)", () => {
  it("adds, then upserts by case-insensitive title and keeps known state", async () => {
    const first = parse(await callTool("add_tips", { tips: [tip] }));
    expect(first).toMatchObject({ added: 1, updated: 0 });
    const id = first.words[0].id;
    await callTool("mark_known", { id });

    const again = parse(
      await callTool("add_tips", {
        tips: [{ title: title.toUpperCase(), body: "Updated body." }],
      }),
    );
    expect(again).toMatchObject({ added: 0, updated: 1 });
    expect(again.words[0]).toMatchObject({ id, status: "updated" });

    const list = parse(await callTool("list_tips", {}));
    expect(list.total).toBe(1);
    expect(list.words[0]).toMatchObject({
      id,
      kind: "tip",
      word: title,
      definition: "Updated body.",
      part_of_speech: "LR",
      example: tip.example,
      known: true,
    });
  });

  it("rejects an over-long body and writes nothing", async () => {
    expect(await toolRejected("add_tips", { tips: [{ title: "ok", body: "x".repeat(221) }] })).toBe(true);
    expect(parse(await callTool("stats"))).toMatchObject({ total: 0 });
  });

  it("list_tips and list_words kind split the rows", async () => {
    await callTool("add_words", { words: [{ word: "laconic", definition: "Curt." }] });
    await callTool("add_tips", { tips: [tip] });
    expect(parse(await callTool("list_tips", {})).total).toBe(1);
    expect(parse(await callTool("list_words", { kind: "tip" })).total).toBe(1);
    expect(parse(await callTool("list_words", { kind: "word" })).words[0]).toMatchObject({ word: "laconic", kind: "word" });
    expect(parse(await callTool("list_words", {})).total).toBe(2);
  });

  it("mark_known and remove_word work on a tip by id", async () => {
    const id = parse(await callTool("add_tips", { tips: [tip] })).words[0].id;
    expect(parse(await callTool("mark_known", { id }))).toMatchObject({ id, known: true });
    expect(parse(await callTool("remove_word", { id }))).toMatchObject({ removed: true, id });
    expect(parse(await callTool("list_tips", {})).total).toBe(0);
  });

  it("stats counts per kind", async () => {
    await callTool("add_words", { words: [{ word: "a1", definition: "d" }, { word: "a2", definition: "d" }] });
    await callTool("add_tips", { tips: [tip, { title: "Second tip", body: "Body." }] });
    expect(parse(await callTool("stats"))).toMatchObject({
      total: 4,
      by_kind: { word: 2, tip: 2 },
    });
  });
});

describe("POST /api/tips", () => {
  it("adds a single tip and a batch, responding like POST /api/words", async () => {
    const single = await postJson("/api/tips", tip);
    expect(single.status).toBe(200);
    expect(await single.json()).toMatchObject({ added: 1, updated: 0, words: [{ word: title, status: "added" }] });

    const batch = await postJson("/api/tips", {
      tips: [
        { title: "Tip A", body: "Body A." },
        { title: "tip a", body: "Body A again." },
        { title: "Tip B", body: "Body B.", tag: "Grammar" },
      ],
    });
    expect(await batch.json()).toMatchObject({ added: 2, updated: 0 });
  });

  it("400 on a body over 220 characters, with details", async () => {
    const res = await postJson("/api/tips", { ...tip, body: "x".repeat(221) });
    expect(res.status).toBe(400);
    const body = (await res.json()) as any;
    expect(body.error).toBe("invalid_body");
    expect(body.details.some((d: any) => d.path === "body")).toBe(true);
  });

  it("400 on other limits: title 81, tag 33, example 221, empty body, 0 or 101 tips", async () => {
    const cases: unknown[] = [
      { ...tip, title: "t".repeat(81) },
      { ...tip, tag: "t".repeat(33) },
      { ...tip, example: "e".repeat(221) },
      { ...tip, body: "   " },
      { tips: [] },
      { tips: Array.from({ length: 101 }, (_, i) => ({ title: `t${i}`, body: "b" })) },
    ];
    for (const c of cases) {
      const res = await postJson("/api/tips", c);
      expect(res.status).toBe(400);
    }
    expect(((await (await api("/api/words?include_known=1")).json()) as any).count).toBe(0);
  });

  it("accepts exactly 100 tips and exact limits", async () => {
    const tips = Array.from({ length: 100 }, (_, i) => ({ title: `t${i}`, body: "b" }));
    expect(((await (await postJson("/api/tips", { tips })).json()) as any).added).toBe(100);
    const edge = await postJson("/api/tips", {
      title: "t".repeat(80),
      body: "b".repeat(220),
      tag: "t".repeat(32),
      example: "e".repeat(220),
    });
    expect(edge.status).toBe(200);
  });

  it("requires the bearer token and rejects other methods", async () => {
    const noAuth = await SELF.fetch(`${BASE}/api/tips`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(tip),
    });
    expect(noAuth.status).toBe(401);
    const wrong = await api("/api/tips", { method: "GET", headers: { Authorization: `Bearer ${TOKEN}` } });
    expect(wrong.status).toBe(405);
  });
});

describe("kind on words and REST filter", () => {
  beforeEach(async () => {
    await postJson("/api/words", { word: "laconic", definition: "Curt." });
    await postJson("/api/tips", tip);
  });

  it("GET /api/words returns both kinds with kind set", async () => {
    const body = (await (await api("/api/words")).json()) as any;
    expect(body.count).toBe(2);
    expect(body.words.map((w: any) => w.kind).sort()).toEqual(["tip", "word"]);
  });

  it("GET /api/words?kind=tip and ?kind=word filter", async () => {
    const tips = (await (await api("/api/words?kind=tip")).json()) as any;
    expect(tips.count).toBe(1);
    expect(tips.words[0]).toMatchObject({ kind: "tip", word: title });
    const words = (await (await api("/api/words?kind=word")).json()) as any;
    expect(words.words.map((w: any) => w.word)).toEqual(["laconic"]);
  });

  it("GET /api/words?kind=bogus → 400 invalid_kind", async () => {
    const res = await api("/api/words?kind=bogus");
    expect(res.status).toBe(400);
    expect(await res.json()).toEqual({ error: "invalid_kind" });
  });

  it("POST /api/words rejects a word that starts with tip:", async () => {
    const res = await postJson("/api/words", { word: "Tip: careful", definition: "d" });
    expect(res.status).toBe(400);
    expect(await toolRejected("add_words", { words: [{ word: "tip:x", definition: "d" }] })).toBe(true);
  });
});
