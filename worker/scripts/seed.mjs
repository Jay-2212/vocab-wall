// Seeds the deployed Worker with 15 CAT/NMAT words via the MCP add_words tool.
// Usage: VOCAB_WALL_URL=https://… VOCAB_WALL_TOKEN=… npm run seed
import { connect, readEnv, toolJson } from "./mcp-client.mjs";

const SOURCE = "seed-2026-12-08";
const words = [
  ["laconic", "adjective", "Using very few words; concise to the point of seeming curt.", "His laconic reply, ‘Fine,’ ended the debate."],
  ["obfuscate", "verb", "To make something deliberately unclear or hard to understand.", "The report obfuscated the losses behind jargon."],
  ["ephemeral", "adjective", "Lasting for a very short time.", "Fame on social media is often ephemeral."],
  ["pragmatic", "adjective", "Dealing with things sensibly and realistically rather than idealistically.", "She took a pragmatic approach to the budget cuts."],
  ["equivocal", "adjective", "Open to more than one interpretation; deliberately ambiguous.", "The minister gave an equivocal answer about the tax."],
  ["mitigate", "verb", "To make something less severe, serious, or painful.", "Planting trees can mitigate urban heat."],
  ["sanguine", "adjective", "Optimistic, especially in a difficult situation.", "Investors remained sanguine despite the slowdown."],
  ["ubiquitous", "adjective", "Present or found everywhere.", "Smartphones have become ubiquitous in Indian cities."],
  ["perfunctory", "adjective", "Done with minimum effort, as a routine duty.", "He gave the form a perfunctory glance and signed it."],
  ["alacrity", "noun", "Brisk and cheerful readiness.", "She accepted the offer with alacrity."],
  ["cogent", "adjective", "Clear, logical, and convincing.", "The author makes a cogent case for reform."],
  ["intransigent", "adjective", "Unwilling to change one's views or to agree.", "Talks stalled because both sides stayed intransigent."],
  ["venal", "adjective", "Open to bribery; motivated by money rather than principle.", "The venal official sold permits to the highest bidder."],
  ["obsequious", "adjective", "Excessively eager to please or obey.", "The obsequious waiter hovered over every table."],
  ["vindicate", "verb", "To clear of blame or prove right.", "The final results vindicated her bold strategy."],
].map(([word, part_of_speech, definition, example]) => ({ word, part_of_speech, definition, example, source: SOURCE }));

const { url, token } = readEnv();
try {
  const client = await connect(url, token, "vocab-wall-seed");
  const r = toolJson(await client.callTool({ name: "add_words", arguments: { words } }));
  console.log(`Seeded ${words.length} words: added=${r.added} updated=${r.updated}`);
  await client.close().catch(() => {});
} catch (err) {
  console.error(`Seed failed: ${err instanceof Error ? err.message : String(err)}`);
  process.exit(1);
}
