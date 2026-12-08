import * as z from "zod";

/** Optional text: trimmed; empty strings and null are treated as "not provided". */
const optionalText = (max: number) => z.string().trim().max(max).nullish();

export const wordInputShape = {
  word: z.string().trim().min(1).max(64).describe("The headword, e.g. \"laconic\""),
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

export const listWordsShape = {
  query: z.string().max(200).optional().describe("Case-insensitive match on word or definition"),
  known: z.boolean().optional().describe("Filter by known (true) or learning (false)"),
  source: z.string().max(64).optional().describe("Exact source tag, e.g. gemini-2026-12-08"),
  limit: z.number().int().min(1).max(500).optional().describe("Default 100"),
  offset: z.number().int().min(0).optional().describe("Default 0"),
};
export const ListWordsInput = z.object(listWordsShape);
export type ListWordsInput = z.infer<typeof ListWordsInput>;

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

export function formatIssues(error: z.ZodError): { path: string; message: string }[] {
  return error.issues.map((i) => ({ path: i.path.join("."), message: i.message }));
}
