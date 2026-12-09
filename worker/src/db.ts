import type { Kind, TipInput, WordInput } from "./validate";
import { TIP_KEY_PREFIX } from "./validate";

/** Public row shape returned by MCP and REST. Words and tips share it. */
export interface Word {
  id: number;
  kind: Kind;
  word: string;
  definition: string;
  example: string | null;
  part_of_speech: string | null;
  source: string | null;
  added_at: string;
  times_shown: number;
  known: boolean;
  weight: number;
}

interface WordRow extends Omit<Word, "known"> {
  known: number;
}

const WORD_COLUMNS =
  "id, kind, word, definition, example, part_of_speech, source, added_at, times_shown, known, weight";

const NOW_SQL = "strftime('%Y-%m-%dT%H:%M:%fZ','now')";

/** D1 allows at most 100 bound parameters per statement. */
const IN_CHUNK = 90;

export function wordKey(word: string): string {
  return word.trim().toLowerCase();
}

/** Tips get their own key space so a tip title never collides with a word. */
export function tipKey(title: string): string {
  return TIP_KEY_PREFIX + title.trim().toLowerCase();
}

function toWord(row: WordRow): Word {
  return {
    id: row.id,
    kind: row.kind,
    word: row.word,
    definition: row.definition,
    example: row.example ?? null,
    part_of_speech: row.part_of_speech ?? null,
    source: row.source ?? null,
    added_at: row.added_at,
    times_shown: row.times_shown,
    known: row.known === 1,
    weight: row.weight,
  };
}

/** Empty / whitespace / null → null, so upserts keep the existing value. */
function nonEmpty(v: string | null | undefined): string | null {
  if (v == null) return null;
  const t = v.trim();
  return t.length > 0 ? t : null;
}

export interface UpsertResult {
  added: number;
  updated: number;
  words: { id: number; word: string; status: "added" | "updated" }[];
}

/** One row ready to upsert. `key` is the unique word_key. */
interface UpsertRow {
  kind: Kind;
  key: string;
  word: string;
  definition: string;
  example: string | null;
  part_of_speech: string | null;
  source: string | null;
}

async function upsertRows(db: D1Database, rows: UpsertRow[]): Promise<UpsertResult> {
  // Dedupe within the batch by key; the last occurrence wins.
  const byKey = new Map<string, UpsertRow>();
  for (const r of rows) byKey.set(r.key, r);
  const keys = [...byKey.keys()];

  // Find which keys already exist, in chunks to stay under the parameter limit.
  const existing = new Set<string>();
  for (let i = 0; i < keys.length; i += IN_CHUNK) {
    const chunk = keys.slice(i, i + IN_CHUNK);
    const placeholders = chunk.map(() => "?").join(", ");
    const { results } = await db
      .prepare(`SELECT word_key FROM words WHERE word_key IN (${placeholders})`)
      .bind(...chunk)
      .all<{ word_key: string }>();
    for (const r of results) existing.add(r.word_key);
  }

  // kind is set on insert only. Keys are disjoint by prefix, so an update never changes kind.
  const stmt = db.prepare(
    `INSERT INTO words (kind, word, word_key, definition, example, part_of_speech, source)
     VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)
     ON CONFLICT(word_key) DO UPDATE SET
       definition = excluded.definition,
       example = COALESCE(excluded.example, words.example),
       part_of_speech = COALESCE(excluded.part_of_speech, words.part_of_speech),
       source = COALESCE(excluded.source, words.source),
       updated_at = ${NOW_SQL}
     RETURNING id, word, word_key`,
  );
  const statements = keys.map((key) => {
    const r = byKey.get(key)!;
    return stmt.bind(r.kind, r.word, key, r.definition, r.example, r.part_of_speech, r.source);
  });
  const batchResults = await db.batch<{ id: number; word: string; word_key: string }>(statements);

  const result: UpsertResult = { added: 0, updated: 0, words: [] };
  for (const r of batchResults) {
    const row = r.results[0];
    if (!row) continue;
    const status = existing.has(row.word_key) ? "updated" : "added";
    result[status]++;
    result.words.push({ id: row.id, word: row.word, status });
  }
  return result;
}

export function upsertWords(db: D1Database, input: WordInput[]): Promise<UpsertResult> {
  return upsertRows(
    db,
    input.map((w) => ({
      kind: "word",
      key: wordKey(w.word),
      word: w.word.trim(),
      definition: w.definition.trim(),
      example: nonEmpty(w.example),
      part_of_speech: nonEmpty(w.part_of_speech)?.toLowerCase() ?? null,
      source: nonEmpty(w.source),
    })),
  );
}

/** Tips: title → word, body → definition, tag → part_of_speech (case kept, e.g. "LR"). */
export function upsertTips(db: D1Database, input: TipInput[]): Promise<UpsertResult> {
  return upsertRows(
    db,
    input.map((t) => ({
      kind: "tip",
      key: tipKey(t.title),
      word: t.title.trim(),
      definition: t.body.trim(),
      example: nonEmpty(t.example),
      part_of_speech: nonEmpty(t.tag),
      source: nonEmpty(t.source),
    })),
  );
}

/** Escape LIKE wildcards so user input is matched literally. */
export function escapeLike(s: string): string {
  return s.replace(/[\\%_]/g, (c) => `\\${c}`);
}

export interface ListFilter {
  query?: string;
  known?: boolean;
  source?: string;
  kind?: Kind;
  limit?: number;
  offset?: number;
}

export async function listWords(
  db: D1Database,
  f: ListFilter,
): Promise<{ total: number; words: Word[] }> {
  // Only fixed SQL fragments are concatenated; all user values are bound.
  const where: string[] = [];
  const params: (string | number)[] = [];
  const query = f.query?.trim();
  if (query) {
    params.push(`%${escapeLike(query)}%`);
    const n = params.length;
    where.push(`(word LIKE ?${n} ESCAPE '\\' OR definition LIKE ?${n} ESCAPE '\\')`);
  }
  if (f.known !== undefined) {
    params.push(f.known ? 1 : 0);
    where.push(`known = ?${params.length}`);
  }
  if (f.source !== undefined) {
    params.push(f.source);
    where.push(`source = ?${params.length}`);
  }
  if (f.kind !== undefined) {
    params.push(f.kind);
    where.push(`kind = ?${params.length}`);
  }
  const whereSql = where.length ? `WHERE ${where.join(" AND ")}` : "";
  const limit = f.limit ?? 100;
  const offset = f.offset ?? 0;

  const totalRow = await db
    .prepare(`SELECT COUNT(*) AS total FROM words ${whereSql}`)
    .bind(...params)
    .first<{ total: number }>();
  const { results } = await db
    .prepare(
      `SELECT ${WORD_COLUMNS} FROM words ${whereSql}
       ORDER BY added_at DESC, id DESC
       LIMIT ?${params.length + 1} OFFSET ?${params.length + 2}`,
    )
    .bind(...params, limit, offset)
    .all<WordRow>();
  return { total: totalRow?.total ?? 0, words: results.map(toWord) };
}

/** All active rows for the app feed (scoring happens in JS). Optionally one kind only. */
export async function allWords(
  db: D1Database,
  includeKnown: boolean,
  kind?: Kind,
): Promise<Word[]> {
  const where: string[] = [];
  const params: string[] = [];
  if (!includeKnown) where.push("known = 0");
  if (kind !== undefined) {
    params.push(kind);
    where.push(`kind = ?1`);
  }
  const whereSql = where.length ? `WHERE ${where.join(" AND ")}` : "";
  const { results } = await db
    .prepare(`SELECT ${WORD_COLUMNS} FROM words ${whereSql}`)
    .bind(...params)
    .all<WordRow>();
  return results.map(toWord);
}

export interface WordRef {
  id?: number;
  word?: string;
}

export async function setKnown(
  db: D1Database,
  ref: WordRef,
  known: boolean,
): Promise<{ id: number; word: string; known: boolean } | null> {
  const [cond, value] = refCondition(ref);
  const row = await db
    .prepare(
      `UPDATE words SET known = ?1, updated_at = ${NOW_SQL} WHERE ${cond} RETURNING id, word, known`,
    )
    .bind(known ? 1 : 0, value)
    .first<{ id: number; word: string; known: number }>();
  return row ? { id: row.id, word: row.word, known: row.known === 1 } : null;
}

export async function removeWord(
  db: D1Database,
  ref: WordRef,
): Promise<{ id: number; word: string } | null> {
  const [cond, value] = refCondition(ref, 1);
  return db
    .prepare(`DELETE FROM words WHERE ${cond} RETURNING id, word`)
    .bind(value)
    .first<{ id: number; word: string }>();
}

export async function incrementShown(
  db: D1Database,
  id: number,
): Promise<{ id: number; times_shown: number } | null> {
  return db
    .prepare(`UPDATE words SET times_shown = times_shown + 1 WHERE id = ?1 RETURNING id, times_shown`)
    .bind(id)
    .first<{ id: number; times_shown: number }>();
}

/**
 * Builds `id = ?N` or `word_key = ?N`. Prefers id when both are given.
 * Tips are looked up by id; a word ref matches only word rows.
 */
function refCondition(ref: WordRef, n = 2): [string, string | number] {
  if (ref.id !== undefined) return [`id = ?${n}`, ref.id];
  if (ref.word !== undefined) return [`word_key = ?${n}`, wordKey(ref.word)];
  throw new Error("word or id required");
}

export interface Stats {
  total: number;
  known: number;
  learning: number;
  by_kind: Record<Kind, number>;
  sources: { source: string | null; count: number }[];
  last_added_at: string | null;
  most_shown: { word: string; times_shown: number }[];
}

export async function stats(db: D1Database): Promise<Stats> {
  const [totals, kinds, sources, mostShown] = await db.batch([
    db.prepare(
      `SELECT COUNT(*) AS total, COALESCE(SUM(known), 0) AS known, MAX(added_at) AS last_added_at FROM words`,
    ),
    db.prepare(`SELECT kind, COUNT(*) AS count FROM words GROUP BY kind`),
    db.prepare(
      `SELECT source, COUNT(*) AS count FROM words GROUP BY source ORDER BY count DESC, source ASC`,
    ),
    db.prepare(
      `SELECT word, times_shown FROM words WHERE times_shown > 0
       ORDER BY times_shown DESC, word ASC LIMIT 5`,
    ),
  ]);
  const t = (totals?.results[0] ?? {}) as {
    total?: number;
    known?: number;
    last_added_at?: string | null;
  };
  const total = t.total ?? 0;
  const known = t.known ?? 0;
  const by_kind: Record<Kind, number> = { word: 0, tip: 0 };
  for (const r of (kinds?.results ?? []) as { kind: Kind; count: number }[]) {
    by_kind[r.kind] = r.count;
  }
  return {
    total,
    known,
    learning: total - known,
    by_kind,
    sources: (sources?.results ?? []) as Stats["sources"],
    last_added_at: t.last_added_at ?? null,
    most_shown: (mostShown?.results ?? []) as Stats["most_shown"],
  };
}
