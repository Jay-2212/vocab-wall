import * as z from "zod";

/** Optional text: trimmed; empty strings and null are treated as "not provided". */
const optionalText = (max: number) => z.string().trim().max(max).nullish();

/** Word keys for tips start with this prefix, so a word can never use it. */
export const TIP_KEY_PREFIX = "tip:";

export const wordInputShape = {
  word: z
    .string()
    .trim()
    .min(1)
    .max(64)
    .refine((w) => !w.toLowerCase().startsWith(TIP_KEY_PREFIX), "word must not start with \"tip:\"")
    .describe("The headword, e.g. \"laconic\""),
  definition: z
    .string()
    .trim()
    .min(1)
    .max(300)
    .describe("Concise plain-English definition, 15 words max"),
  example: optionalText(400).describe("One natural example sentence using the word"),
  part_of_speech: z
    .string()
    .trim()
    .toLowerCase()
    .max(32)
    .nullish()
    .describe("noun, verb, adjective, adverb, …"),
  source: optionalText(64).describe("Where the word came from, e.g. gemini-2026-12-08"),
};

export const WordInput = z.object(wordInputShape);
export type WordInput = z.infer<typeof WordInput>;

export const addWordsShape = {
  words: z.array(WordInput).min(1).max(200).describe("1–200 words to add or update"),
};
export const AddWordsInput = z.object(addWordsShape);

export const KINDS = ["word", "tip"] as const;
export type Kind = (typeof KINDS)[number];
export const KindParam = z.enum(KINDS);

const listFilterShape = {
  query: z.string().max(200).optional().describe("Case-insensitive match on word or definition"),
  known: z.boolean().optional().describe("Filter by known (true) or learning (false)"),
  source: z.string().max(64).optional().describe("Exact source tag, e.g. gemini-2026-12-08"),
  limit: z.number().int().min(1).max(500).optional().describe("Default 100"),
  offset: z.number().int().min(0).optional().describe("Default 0"),
};

export const listWordsShape = {
  ...listFilterShape,
  kind: KindParam.optional().describe("Only words or only tips. Default: both"),
};
export const ListWordsInput = z.object(listWordsShape);
export type ListWordsInput = z.infer<typeof ListWordsInput>;

export const listTipsShape = { ...listFilterShape };
export const ListTipsInput = z.object(listTipsShape);

/**
 * A short exam tip. Stored in the words table with kind = 'tip':
 * title → word, body → definition, tag → part_of_speech.
 */
export const tipInputShape = {
  title: z
    .string()
    .trim()
    .min(1)
    .max(80)
    .describe("Short title, e.g. \"'Definitely' options are usually traps\""),
  body: z.string().trim().min(1).max(220).describe("The tip itself, 220 characters max"),
  tag: optionalText(32).describe("Topic tag such as LR, Grammar, Quant, VA or Strategy"),
  example: optionalText(220).describe("Optional short example"),
  source: optionalText(64).describe("Where the tip came from, e.g. gemini-2026-12-09"),
};

export const TipInput = z.object(tipInputShape);
export type TipInput = z.infer<typeof TipInput>;

export const addTipsShape = {
  tips: z.array(TipInput).min(1).max(100).describe("1–100 tips to add or update"),
};
export const AddTipsInput = z.object(addTipsShape);

const wordRef = {
  word: z.string().trim().min(1).max(64).optional().describe("The word (case-insensitive)"),
  id: z.number().int().positive().optional().describe("The word id"),
};

export const markKnownShape = {
  ...wordRef,
  known: z.boolean().optional().describe("Default true; false puts the word back in rotation"),
};
export const removeWordShape = { ...wordRef };

export const KnownBody = z.object({ known: z.boolean().optional() });

/** Longest single impression the server records (the phone caps it too). */
export const MAX_VISIBLE_MS = 86_400_000;

/**
 * Body of POST /api/words/:id/shown. Both fields are optional so old clients sending `{}` keep working.
 * visible_ms: how long the item was really on screen. shown_at: when the impression started.
 */
export const ShownBody = z.object({
  visible_ms: z.number().int().min(0).optional(),
  shown_at: z.iso.datetime({ offset: true }).optional(),
});

export function formatIssues(error: z.ZodError): { path: string; message: string }[] {
  return error.issues.map((i) => ({ path: i.path.join("."), message: i.message }));
}
