import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import type { CallToolResult } from "@modelcontextprotocol/sdk/types.js";
import * as db from "./db";
import type { Env } from "./env";
import {
  addTipsShape,
  addWordsShape,
  listTipsShape,
  listWordsShape,
  markKnownShape,
  removeWordShape,
} from "./validate";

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
    "add_tips",
    {
      title: "Add tips",
      description:
        "Add short, memorable NMAT/CAT exam tips (rules of thumb, traps, grammar rules) for Jay's wallpaper. " +
        "Title ≤80 chars, body ≤220 chars, tag like LR/Grammar/Quant/VA/Strategy. " +
        "Matching is case-insensitive on the title: an existing tip gets its body/tag/example updated. " +
        "1–100 tips per call.",
      inputSchema: addTipsShape,
    },
    async ({ tips }) => ok(await db.upsertTips(env.DB, tips)),
  );

  server.registerTool(
    "list_words",
    {
      title: "List words",
      description:
        "Search or filter Jay's vocabulary list. query matches word or definition " +
        "(case-insensitive). kind limits results to words or tips. Results are newest first. " +
        "Returns { total, words }.",
      inputSchema: listWordsShape,
    },
    async (args) => ok(await db.listWords(env.DB, args)),
  );

  server.registerTool(
    "list_tips",
    {
      title: "List tips",
      description:
        "Search or filter the exam tips (kind = tip). query matches title or body " +
        "(case-insensitive). Results are newest first. Returns { total, words } where each item is a tip.",
      inputSchema: listTipsShape,
    },
    async (args) => ok(await db.listWords(env.DB, { ...args, kind: "tip" })),
  );

  server.registerTool(
    "mark_known",
    {
      title: "Mark known",
      description:
        "Mark a word or tip as known (takes it out of wallpaper rotation), or pass known: false " +
        "to put it back. Identify a word by word or id. Tips have no word key, so identify them by id.",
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
      description:
        "Delete a word or tip from the list permanently. Identify a word by word or id. " +
        "Tips have no word key, so identify them by id.",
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
        "Totals for the list: total, known vs learning, counts per kind (word, tip), counts per source, " +
        "last added time, the 5 most-shown rows (with total on-screen ms), and coverage of the active rows " +
        "as reported by the phone: never_shown, shown_last_24h, total_visible_ms, oldest_last_shown_at.",
    },
    async () => ok(await db.stats(env.DB)),
  );

  return server;
}
