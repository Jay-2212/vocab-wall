import { SELF, env } from "cloudflare:test";

export const TOKEN = "test-token-not-secret";
export const BASE = "https://vocab-wall.test";

export function authHeaders(extra: Record<string, string> = {}): Record<string, string> {
  return { Authorization: `Bearer ${TOKEN}`, ...extra };
}

export async function api(path: string, init: RequestInit = {}): Promise<Response> {
  const headers = new Headers(init.headers);
  if (!headers.has("Authorization")) headers.set("Authorization", `Bearer ${TOKEN}`);
  if (init.body && !headers.has("Content-Type")) headers.set("Content-Type", "application/json");
  return SELF.fetch(`${BASE}${path}`, { ...init, headers });
}

export function postJson(path: string, body: unknown): Promise<Response> {
  return api(path, { method: "POST", body: JSON.stringify(body) });
}

export async function resetDb(): Promise<void> {
  await env.DB.exec("DELETE FROM words");
}

let rpcId = 0;
export async function rpc(
  method: string,
  params: Record<string, unknown> = {},
  headers: Record<string, string> = authHeaders(),
): Promise<Response> {
  return SELF.fetch(`${BASE}/mcp`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Accept: "application/json, text/event-stream",
      ...headers,
    },
    body: JSON.stringify({ jsonrpc: "2.0", id: ++rpcId, method, params }),
  });
}

export interface ToolResult {
  isError?: boolean;
  content: { type: string; text: string }[];
  structuredContent?: Record<string, any>;
}

export async function callTool(name: string, args: Record<string, unknown> = {}): Promise<ToolResult> {
  const res = await rpc("tools/call", { name, arguments: args });
  if (res.status !== 200) throw new Error(`tools/call ${name} → HTTP ${res.status}`);
  const body = (await res.json()) as { result?: ToolResult; error?: { message: string } };
  if (body.error) throw new Error(`JSON-RPC error: ${body.error.message}`);
  return body.result!;
}

/** Ages a word by rewriting added_at directly. */
export async function setAddedAt(word: string, iso: string): Promise<void> {
  await env.DB.prepare("UPDATE words SET added_at = ?1 WHERE word_key = ?2")
    .bind(iso, word.toLowerCase())
    .run();
}
