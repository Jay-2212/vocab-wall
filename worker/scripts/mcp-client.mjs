// Shared helper for e2e/seed: connects a real MCP client to the deployed Worker.
// Reads VOCAB_WALL_URL and VOCAB_WALL_TOKEN from the environment. Never prints the token.
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StreamableHTTPClientTransport } from "@modelcontextprotocol/sdk/client/streamableHttp.js";

export function readEnv() {
  const url = (process.env.VOCAB_WALL_URL ?? "").replace(/\/+$/, "");
  const token = process.env.VOCAB_WALL_TOKEN ?? "";
  if (!url || !token) {
    console.error("Set VOCAB_WALL_URL and VOCAB_WALL_TOKEN in the environment.");
    process.exit(2);
  }
  return { url, token };
}

export async function connect(url, token, name) {
  const client = new Client({ name, version: "0.1.0" });
  const transport = new StreamableHTTPClientTransport(new URL(`${url}/mcp`), {
    requestInit: { headers: { Authorization: "Bearer " + token } },
  });
  await client.connect(transport);
  return client;
}

/** Parses the JSON text content of a tool result. */
export function toolJson(result) {
  if (result.isError) throw new Error(`tool error: ${result.content?.[0]?.text ?? "unknown"}`);
  return result.structuredContent ?? JSON.parse(result.content[0].text);
}
