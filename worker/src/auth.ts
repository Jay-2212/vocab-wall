import type { Env } from "./env";

const encoder = new TextEncoder();

async function digest(value: string): Promise<ArrayBuffer> {
  return crypto.subtle.digest("SHA-256", encoder.encode(value));
}

/**
 * Constant-time comparison. Both values are hashed first so the comparison
 * always runs over 32 bytes and the token length does not leak.
 */
export async function safeEqual(a: string, b: string): Promise<boolean> {
  const [da, db] = await Promise.all([digest(a), digest(b)]);
  return crypto.subtle.timingSafeEqual(da, db);
}

/** Returns true when the request carries the correct bearer token. */
export async function isAuthorized(request: Request, env: Env): Promise<boolean> {
  const expected = env.MCP_TOKEN;
  if (!expected) {
    // Fail closed when the secret is not configured.
    console.error("MCP_TOKEN secret is not configured");
    return false;
  }
  const header = request.headers.get("Authorization") ?? "";
  const match = /^Bearer\s+(.+)$/i.exec(header.trim());
  const supplied = match?.[1]?.trim() ?? "";
  // Always run the comparison, even for an empty token, to keep timing uniform.
  const ok = await safeEqual(supplied, expected);
  return ok && supplied.length > 0;
}

export function unauthorized(): Response {
  return new Response(JSON.stringify({ error: "unauthorized" }), {
    status: 401,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "WWW-Authenticate": 'Bearer realm="vocab-wall"',
    },
  });
}
