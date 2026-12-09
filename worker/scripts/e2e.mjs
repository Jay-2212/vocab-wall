// End-to-end check against a deployed Worker using the real MCP client.
// Usage: VOCAB_WALL_URL=https://… VOCAB_WALL_TOKEN=… npm run e2e
import { connect, readEnv, toolJson } from "./mcp-client.mjs";

const { url, token } = readEnv();
const results = [];
const testWord = `zz-e2e-test-${Date.now()}`;

async function step(name, fn) {
  try {
    const detail = await fn();
    results.push({ name, ok: true });
    console.log(`PASS  ${name}${detail ? `: ${detail}` : ""}`);
  } catch (err) {
    results.push({ name, ok: false });
    // Only the message: never headers or the token.
    console.log(`FAIL  ${name}: ${err instanceof Error ? err.message : String(err)}`);
  }
}

let client;
await step("connect (initialize)", async () => {
  client = await connect(url, token, "vocab-wall-e2e");
  const info = client.getServerVersion();
  if (info?.name !== "vocab-wall") throw new Error(`unexpected server name ${info?.name}`);
  return `${info.name} ${info.version}`;
});

if (client) {
  await step("listTools (7 tools)", async () => {
    const { tools } = await client.listTools();
    const names = tools.map((t) => t.name).sort();
    const expected = ["add_tips", "add_words", "list_tips", "list_words", "mark_known", "remove_word", "stats"];
    if (JSON.stringify(names) !== JSON.stringify(expected)) throw new Error(names.join(","));
    return names.join(", ");
  });

  await step("add_words", async () => {
    const r = toolJson(
      await client.callTool({
        name: "add_words",
        arguments: {
          words: [
            {
              word: testWord,
              definition: "Temporary end-to-end test word.",
              example: "The e2e script added and removed this word.",
              part_of_speech: "noun",
              source: "e2e",
            },
          ],
        },
      }),
    );
    if (r.added + r.updated !== 1) throw new Error(JSON.stringify(r));
    return `added=${r.added} updated=${r.updated}`;
  });

  await step("GET /api/words includes the word", async () => {
    const res = await fetch(`${url}/api/words?include_known=1&limit=1000`, {
      headers: { Authorization: "Bearer " + token },
    });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const body = await res.json();
    if (!body.words.some((w) => w.word === testWord)) throw new Error("word not found in feed");
    return `count=${body.count}`;
  });

  await step("remove_word (cleanup)", async () => {
    const r = toolJson(await client.callTool({ name: "remove_word", arguments: { word: testWord } }));
    if (!r.removed) throw new Error(JSON.stringify(r));
  });

  await step("stats", async () => {
    const s = toolJson(await client.callTool({ name: "stats", arguments: {} }));
    return `total=${s.total} known=${s.known} learning=${s.learning}`;
  });

  await client.close().catch(() => {});
}

const failed = results.filter((r) => !r.ok).length;
console.log(`\n${failed === 0 ? "PASS" : "FAIL"}: ${results.length - failed}/${results.length} steps passed`);
process.exit(failed === 0 ? 0 : 1);
