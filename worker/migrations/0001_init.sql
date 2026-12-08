-- Vocab Wall: words table
CREATE TABLE IF NOT EXISTS words (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  word TEXT NOT NULL,
  word_key TEXT NOT NULL UNIQUE,          -- lower(trim(word)), for case-insensitive uniqueness
  definition TEXT NOT NULL,
  example TEXT,
  part_of_speech TEXT,
  source TEXT,
  added_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
  updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
  times_shown INTEGER NOT NULL DEFAULT 0,
  known INTEGER NOT NULL DEFAULT 0,       -- 0/1
  weight REAL NOT NULL DEFAULT 1.0
);
CREATE INDEX IF NOT EXISTS idx_words_known ON words(known);
CREATE INDEX IF NOT EXISTS idx_words_added ON words(added_at);
