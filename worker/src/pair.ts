import type { Env } from "./env";

const ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const TTL_MS = 10 * 60 * 1000;

function newCode(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(10));
  return Array.from(bytes, (b) => ALPHABET[b % ALPHABET.length]).join("");
}

/** Authenticated: mints a single-use code valid for 10 minutes. */
export async function createPairCode(env: Env): Promise<Response> {
  const code = newCode();
  const expires = Date.now() + TTL_MS;
  await env.DB.prepare("DELETE FROM pair_codes WHERE expires_at < ? OR used = 1").bind(Date.now()).run();
  await env.DB.prepare("INSERT INTO pair_codes (code, expires_at) VALUES (?, ?)").bind(code, expires).run();
  return new Response(JSON.stringify({ code, expires_at: new Date(expires).toISOString(), path: `/pair/${code}` }), {
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
  });
}

function esc(s: string): string {
  return s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]!);
}

function page(body: string, status = 200): Response {
  const html = `<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><title>Vocab Wall</title>
<style>body{margin:0;background:#000;color:#e8e8e8;font:16px/1.5 system-ui,sans-serif;display:flex;min-height:100vh;align-items:center;justify-content:center}
main{max-width:520px;padding:28px}h1{font-family:Georgia,serif;font-weight:400;font-size:30px;margin:0 0 8px}p{color:#9a9a9a}
.box{background:#111;border:1px solid #2a2a2a;border-radius:12px;padding:14px;word-break:break-all;font:15px/1.4 ui-monospace,monospace;color:#fff;margin:14px 0}
button{background:#fff;color:#000;border:0;border-radius:999px;padding:12px 18px;font-weight:600;font-size:15px;margin:6px 6px 0 0}</style></head>
<body><main>${body}</main></body></html>`;
  return new Response(html, {
    status,
    headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store", "referrer-policy": "no-referrer", "x-robots-tag": "noindex" },
  });
}

/** Public: redeems a single-use code and shows the server URL and token once. */
export async function redeemPairCode(request: Request, env: Env, code: string): Promise<Response> {
  if (request.method === "GET" || request.method === "HEAD") {
    // Link previews fetch with GET, so GET never uses up the code.
    const live = await env.DB.prepare("SELECT code FROM pair_codes WHERE code = ? AND used = 0 AND expires_at > ?")
      .bind(code, Date.now()).first();
    if (!live) return page(`<h1>Link expired</h1><p>This setup link has already been used or has expired. Ask Hark for a new one.</p>`, 410);
    return page(`<h1>Vocab Wall</h1><p>Tap to reveal your server URL and token. They can be revealed only once.</p>
<form method="post"><button type="submit">Reveal</button></form>`);
  }
  if (request.method !== "POST") return new Response("method not allowed", { status: 405 });
  const row = await env.DB.prepare(
    "UPDATE pair_codes SET used = 1 WHERE code = ? AND used = 0 AND expires_at > ? RETURNING code",
  ).bind(code, Date.now()).first();
  if (!row || !env.MCP_TOKEN) {
    return page(`<h1>Link expired</h1><p>This setup link has already been used or has expired. Ask Hark for a new one.</p>`, 410);
  }
  const origin = new URL(request.url).origin;
  return page(`<h1>Vocab Wall</h1><p>Copy each value into the app. This page works once; don't share it.</p>
<p>Server URL</p><div class="box" id="u">${esc(origin)}</div><button onclick="navigator.clipboard.writeText(document.getElementById('u').textContent)">Copy URL</button>
<p style="margin-top:22px">Token</p><div class="box" id="t">${esc(env.MCP_TOKEN)}</div><button onclick="navigator.clipboard.writeText(document.getElementById('t').textContent)">Copy token</button>`);
}
