import { SELF } from "cloudflare:test";
import { beforeEach, describe, expect, it } from "vitest";
import { BASE, TOKEN, callTool, resetDb, rpc } from "./helpers";

beforeEach(resetDb);

const parse = (r: { content: { text: string }[] }) => JSON.parse(r.content[0]!.text);

describe("MCP transport", () => {
  it("initialize returns serverInfo", async () => {
    const res = await rpc("initialize", {
      protocolVersion: "2025-06-18",
      capabilities: {},
      clientInfo: { name: "vitest", version: "0.0.0" },
    });
    expect(res.status).toBe(200);
    expect(res.headers.get("content-type")).toContain("application/json");
    const body = (await res.json()) as any;
    expect(body.result.serverInfo).toMatchObject({ name: "vocab-wall", version: "0.1.0" });
    expect(body.result.protocolVersion).toBe("2025-06-18");
    expect(body.result.capabilities.tools).toBeDefined();
  });

  it("tools/list lists exactly the 7 tools", async () => {
    const body = (await (await rpc("tools/list")).json()) as any;
    const names = body.result.tools.map((t: any) => t.name).sort();
    expect(names).toEqual([
      "add_tips",
      "add_words",
      "list_tips",
      "list_words",
      "mark_known",
      "remove_word",
      "stats",
    ]);
    const add = body.result.tools.find((t: any) => t.name === "add_words");
    expect(add.description).toMatch(/15 words/);
    expect(add.inputSchema.properties.words).toBeDefined();
  });

  it("without token → 401", async () => {
    const res = await rpc("tools/list", {}, {});
    expect(res.status).toBe(401);
    expect(await res.json()).toEqual({ error: "unauthorized" });
    const wrong = await rpc("tools/list", {}, { Authorization: "Bearer nope-nope" });
    expect(wrong.status).toBe(401);
    expect(await wrong.text()).not.toContain("nope-nope");
  });

  it("GET and DELETE → 405 with Allow: POST", async () => {
    for (const method of ["GET", "DELETE"]) {
      const res = await SELF.fetch(`${BASE}/mcp`, {
        method,
        headers: { Authorization: `Bearer ${TOKEN}`, Accept: "text/event-stream" },
      });
      expect(res.status).toBe(405);
      expect(res.headers.get("Allow")).toBe("POST");
    }
  });
});

describe("MCP tools", () => {
  it("add_words adds and updates, with structuredContent", async () => {
    const r = await callTool("add_words", {
      words: [
        { word: "laconic", definition: "Using very few words.", part_of_speech: "ADJECTIVE", source: "gemini-2026-12-08" },
        { word: "mitigate", definition: "To make less severe.", part_of_speech: "verb", source: "gemini-2026-12-08" },
      ],
    });
    expect(r.isError).toBeFalsy();
    const data = parse(r);
    expect(data).toMatchObject({ added: 2, updated: 0 });
    expect(r.structuredContent).toEqual(data);

    const again = parse(await callTool("add_words", { words: [{ word: "Laconic", definition: "Curt." }] }));
    expect(again).toMatchObject({ added: 0, updated: 1 });
    expect(again.words[0].status).toBe("updated");
  });

  it("list_words with query, filters and escaped wildcards", async () => {
    await callTool("add_words", {
      words: [
        { word: "ephemeral", definition: "Lasting a very short time.", source: "a" },
        { word: "cogent", definition: "Clear, logical, and convincing.", source: "b" },
        { word: "pct", definition: "100% sure_thing", source: "b" },
      ],
    });
    let data = parse(await callTool("list_words", { query: "SHORT" }));
    expect(data.total).toBe(1);
    expect(data.words[0]).toMatchObject({ word: "ephemeral", known: false, example: null });
    expect(Object.keys(data.words[0]).sort()).toEqual(
      [
        "added_at",
        "definition",
        "example",
        "id",
        "kind",
        "known",
        "last_shown_at",
        "part_of_speech",
        "source",
        "times_shown",
        "total_visible_ms",
        "weight",
        "word",
      ].sort(),
    );

    data = parse(await callTool("list_words", { query: "%" }));
    expect(data.words.map((w: any) => w.word)).toEqual(["pct"]);
    data = parse(await callTool("list_words", { query: "_" }));
    expect(data.words.map((w: any) => w.word)).toEqual(["pct"]);

    data = parse(await callTool("list_words", { source: "b", limit: 1 }));
    expect(data.total).toBe(2);
    expect(data.words).toHaveLength(1);

    data = parse(await callTool("list_words", {}));
    expect(data.total).toBe(3);
  });

  it("mark_known by word, then known filter, not found is isError", async () => {
    await callTool("add_words", { words: [{ word: "sanguine", definition: "Optimistic." }] });
    const r = await callTool("mark_known", { word: "SANGUINE" });
    expect(r.isError).toBeFalsy();
    expect(parse(r)).toMatchObject({ word: "sanguine", known: true });

    expect(parse(await callTool("list_words", { known: true })).total).toBe(1);
    expect(parse(await callTool("list_words", { known: false })).total).toBe(0);

    const back = parse(await callTool("mark_known", { word: "sanguine", known: false }));
    expect(back.known).toBe(false);

    const missing = await callTool("mark_known", { word: "nonexistent" });
    expect(missing.isError).toBe(true);
    expect(missing.content[0]!.text).toMatch(/not found/);

    const neither = await callTool("mark_known", {});
    expect(neither.isError).toBe(true);
  });

  it("remove_word by word and by id", async () => {
    const added = parse(
      await callTool("add_words", {
        words: [
          { word: "venal", definition: "Open to bribery." },
          { word: "cogent", definition: "Convincing." },
        ],
      }),
    );
    const r = parse(await callTool("remove_word", { word: "Venal" }));
    expect(r).toMatchObject({ removed: true, word: "venal" });
    const cogentId = added.words.find((w: any) => w.word === "cogent").id;
    expect(parse(await callTool("remove_word", { id: cogentId }))).toMatchObject({ removed: true, id: cogentId });
    expect(parse(await callTool("list_words", {})).total).toBe(0);
    expect((await callTool("remove_word", { word: "venal" })).isError).toBe(true);
  });

  it("stats counts", async () => {
    let s = parse(await callTool("stats"));
    expect(s).toEqual({
      total: 0,
      known: 0,
      learning: 0,
      by_kind: { word: 0, tip: 0 },
      sources: [],
      last_added_at: null,
      most_shown: [],
      coverage: { active: 0, never_shown: 0, shown_last_24h: 0, total_visible_ms: 0, oldest_last_shown_at: null },
    });

    const added = parse(
      await callTool("add_words", {
        words: [
          { word: "a1", definition: "d", source: "gemini-2026-12-08" },
          { word: "a2", definition: "d", source: "gemini-2026-12-08" },
          { word: "a3", definition: "d", source: "seed" },
        ],
      }),
    );
    await callTool("mark_known", { word: "a3" });
    const id = added.words[0].id;
    await SELF.fetch(`${BASE}/api/words/${id}/shown`, {
      method: "POST",
      headers: { Authorization: `Bearer ${TOKEN}`, "Content-Type": "application/json" },
      body: JSON.stringify({ visible_ms: 21_000 }),
    });

    s = parse(await callTool("stats"));
    expect(s).toMatchObject({ total: 3, known: 1, learning: 2 });
    expect(s.sources).toEqual([
      { source: "gemini-2026-12-08", count: 2 },
      { source: "seed", count: 1 },
    ]);
    expect(typeof s.last_added_at).toBe("string");
    expect(s.most_shown).toEqual([{ word: "a1", times_shown: 1, total_visible_ms: 21_000 }]);
    // a3 is known, so coverage counts a1 and a2 only; a1 was just shown.
    expect(s.coverage).toMatchObject({ active: 2, never_shown: 1, shown_last_24h: 1, total_visible_ms: 21_000 });
    expect(typeof s.coverage.oldest_last_shown_at).toBe("string");
  });

  it("validation: empty word, 65-char word, 201 words → error, nothing written", async () => {
    const bad = [
      { words: [{ word: "", definition: "d" }] },
      { words: [{ word: "a".repeat(65), definition: "d" }] },
      { words: Array.from({ length: 201 }, (_, i) => ({ word: `w${i}`, definition: "d" })) },
      { words: [] },
    ];
    for (const args of bad) {
      const res = await rpc("tools/call", { name: "add_words", arguments: args });
      const body = (await res.json()) as any;
      const isErr = body.error !== undefined || body.result?.isError === true;
      expect(isErr).toBe(true);
    }
    expect(parse(await callTool("stats")).total).toBe(0);
  });
});
