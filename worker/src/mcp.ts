import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import type { CallToolResult } from "@modelcontextprotocol/sdk/types.js";
import * as db from "./db";
import type { Env } from "./env";
import { addWordsShape, listWordsShape, markKnownShape, removeWordShape } from "./validate";

function ok(data: object): CallToolResult {
  return {
    content: [{ type: "text", text: JSON.stringify(data) }],
    structuredContent: data as Record<string, unknown>,
  };
}

function fail(message: string): CallToolResult {
  return { content: [{ type: "text", text: message }], isError: true };
}

export function createServer(env: Env): McpServer {
  const server = new McpServer({ name: "vocab-wall", version: "0.1.0" });

  server.registerTool(
    "add_words",
    {
      title: "Add words",
      description:
        "Add or update vocabulary words for Jay's wallpaper. Keep definitions ≤15 words. " +
        "source like gemini-YYYY-MM-DD. Matching is case-insensitive: existing words get " +
        "their definition/example updated and keep their known state. 1–200 words per call.",
      inputSchema: addWordsShape,
    },
    async ({ words }) => ok(await db.upsertWords(env.DB, words)),
  );

  server.registerTool(
    "list_words",
    {
      title: "List words",
      description:
        "Search or filter Jay's vocabulary list. query matches word or definition " +
        "(case-insensitive). Results are newest first. Returns { total, words }.",
      inputSchema: listWordsShape,
    },
    async (args) => ok(await db.listWords(env.DB, args)),
  );

  server.registerTool(
    "mark_known",
    {
      title: "Mark known",
      description:
        "Mark a word as known (takes it out of wallpaper rotation), or pass known: false " +
        "to put it back. Identify the word by word or id.",
      inputSchema: markKnownShape,
    },
    async ({ word, id, known }) => {
      if (word === undefined && id === undefined) return fail("Provide word or id.");
      const row = await db.setKnown(env.DB, { word, id }, known ?? true);
      return row ? ok(row) : fail("not found");
    },
  );

  server.registerTool(
    "remove_word",
    {
      title: "Remove word",
      description: "Delete a word from the list permanently. Identify it by word or id.",
      inputSchema: removeWordShape,
    },
    async ({ word, id }) => {
      if (word === undefined && id === undefined) return fail("Provide word or id.");
      const row = await db.removeWord(env.DB, { word, id });
      return row ? ok({ removed: true, ...row }) : fail("not found");
    },
  );

  server.registerTool(
    "stats",
    {
      title: "Stats",
      description:
        "Totals for the vocabulary list: total, known vs learning, counts per source, " +
        "last added time, and the 5 most-shown words.",
    },
    async () => ok(await db.stats(env.DB)),
  );

  return server;
}
