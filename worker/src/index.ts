import { WebStandardStreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/webStandardStreamableHttp.js";
import { isAuthorized, unauthorized } from "./auth";
import * as db from "./db";
import type { Env } from "./env";
import { createServer } from "./mcp";
import {
  AddTipsInput,
  AddWordsInput,
  KindParam,
  KnownBody,
  MAX_VISIBLE_MS,
  ShownBody,
  TipInput,
  WordInput,
  formatIssues,
  type Kind,
} from "./validate";
import { scoreWord } from "./weights";
import { createPairCode, redeemPairCode } from "./pair";

const JSON_TYPE = "application/json; charset=utf-8";

function json(data: unknown, status = 200, headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": JSON_TYPE, ...headers },
  });
}

const notFound = () => json({ error: "not_found" }, 404);
const methodNotAllowed = (allow: string) =>
  json({ error: "method_not_allowed" }, 405, { Allow: allow });
const badRequest = (error: string, details?: unknown) => json({ error, details }, 400);

class BadJson extends Error {}

/** Parses a JSON body. Empty body → undefined. */
async function readJson(request: Request): Promise<unknown> {
  const text = await request.text();
  if (text.trim() === "") return undefined;
  try {
    return JSON.parse(text);
  } catch {
    throw new BadJson();
  }
}

async function handleMcp(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
  if (request.method !== "POST") return methodNotAllowed("POST");
  const server = createServer(env);
  const transport = new WebStandardStreamableHTTPServerTransport({
    sessionIdGenerator: undefined,
    enableJsonResponse: true,
  });
  await server.connect(transport);
  const response = await transport.handleRequest(request);
  ctx.waitUntil(server.close());
  return response;
}

async function handleApi(request: Request, env: Env, path: string): Promise<Response> {
  if (path === "/api/pair") {
    if (request.method !== "POST") return methodNotAllowed("POST");
    return createPairCode(env);
  }
  if (path === "/api/words") {
    if (request.method === "GET") return getWords(request, env);
    if (request.method === "POST") return postWords(request, env);
    return methodNotAllowed("GET, POST");
  }
  if (path === "/api/tips") {
    if (request.method === "POST") return postTips(request, env);
    return methodNotAllowed("POST");
  }
  const m = /^\/api\/words\/(\d+)\/(known|shown)$/.exec(path);
  if (m) {
    if (request.method !== "POST") return methodNotAllowed("POST");
    const id = Number(m[1]);
    if (!Number.isSafeInteger(id) || id <= 0) return notFound();
    return m[2] === "known" ? postKnown(request, env, id) : postShown(request, env, id);
  }
  return notFound();
}

async function getWords(request: Request, env: Env): Promise<Response> {
  const url = new URL(request.url);
  const limitParam = url.searchParams.get("limit");
  let limit = 500;
  if (limitParam !== null && limitParam !== "") {
    const n = Number(limitParam);
    if (!Number.isInteger(n) || n < 1) return badRequest("invalid_limit");
    limit = Math.min(n, 1000);
  }
  const ik = url.searchParams.get("include_known");
  const includeKnown = ik === "1" || ik === "true";

  const kindParam = url.searchParams.get("kind");
  let kind: Kind | undefined;
  if (kindParam !== null && kindParam !== "") {
    const parsedKind = KindParam.safeParse(kindParam);
    if (!parsedKind.success) return badRequest("invalid_kind");
    kind = parsedKind.data;
  }

  const now = Date.now();
  const words = (await db.allWords(env.DB, includeKnown, kind))
    .map((w) => ({ ...w, score: scoreWord(w, now) }))
    .sort((a, b) => b.score - a.score || b.added_at.localeCompare(a.added_at) || b.id - a.id)
    .slice(0, limit);
  return json({ count: words.length, generated_at: new Date(now).toISOString(), words });
}

async function postWords(request: Request, env: Env): Promise<Response> {
  const body = await readJson(request);
  const isBatch = typeof body === "object" && body !== null && "words" in body;
  const parsed = isBatch ? AddWordsInput.safeParse(body) : WordInput.safeParse(body);
  if (!parsed.success) return badRequest("invalid_body", formatIssues(parsed.error));
  const words = "words" in parsed.data ? parsed.data.words : [parsed.data];
  return json(await db.upsertWords(env.DB, words));
}

async function postTips(request: Request, env: Env): Promise<Response> {
  const body = await readJson(request);
  const isBatch = typeof body === "object" && body !== null && "tips" in body;
  const parsed = isBatch ? AddTipsInput.safeParse(body) : TipInput.safeParse(body);
  if (!parsed.success) return badRequest("invalid_body", formatIssues(parsed.error));
  const tips = "tips" in parsed.data ? parsed.data.tips : [parsed.data];
  return json(await db.upsertTips(env.DB, tips));
}

async function postKnown(request: Request, env: Env, id: number): Promise<Response> {
  const parsed = KnownBody.safeParse((await readJson(request)) ?? {});
  if (!parsed.success) return badRequest("invalid_body", formatIssues(parsed.error));
  const row = await db.setKnown(env.DB, { id }, parsed.data.known ?? true);
  return row ? json(row) : notFound();
}

/**
 * One impression from the phone. Body optional: `{}` or no body counts a show now with 0 ms.
 * visible_ms is capped at 24 h; a shown_at in the future is clamped to now.
 */
async function postShown(request: Request, env: Env, id: number): Promise<Response> {
  const parsed = ShownBody.safeParse((await readJson(request)) ?? {});
  if (!parsed.success) return badRequest("invalid_body", formatIssues(parsed.error));
  const now = Date.now();
  const visibleMs = Math.min(parsed.data.visible_ms ?? 0, MAX_VISIBLE_MS);
  const at = parsed.data.shown_at !== undefined ? Date.parse(parsed.data.shown_at) : now;
  const shownAt = new Date(Number.isFinite(at) ? Math.min(at, now) : now).toISOString();
  const row = await db.recordShown(env.DB, id, visibleMs, shownAt);
  return row ? json(row) : notFound();
}

export default {
  async fetch(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    try {
      const path = new URL(request.url).pathname.replace(/\/+$/, "") || "/";

      if (path === "/") {
        if (request.method !== "GET" && request.method !== "HEAD") return methodNotAllowed("GET");
        return json({ name: "vocab-wall", ok: true, mcp: "/mcp" });
      }

      const pm = /^\/pair\/([A-Z0-9]{10})$/.exec(path);
      if (pm) return await redeemPairCode(request, env, pm[1]!);

      const isMcp = path === "/mcp";
      const isApi = path === "/api" || path.startsWith("/api/");
      if (!isMcp && !isApi) return notFound();

      // Auth runs before the MCP transport or any handler sees the request.
      if (!(await isAuthorized(request, env))) return unauthorized();

      return isMcp ? await handleMcp(request, env, ctx) : await handleApi(request, env, path);
    } catch (err) {
      if (err instanceof BadJson) return badRequest("invalid_json");
      // Log the message only: never headers, bodies or the token.
      console.error("handler error:", err instanceof Error ? err.message : String(err));
      return json({ error: "internal_error" }, 500);
    }
  },
} satisfies ExportedHandler<Env>;
