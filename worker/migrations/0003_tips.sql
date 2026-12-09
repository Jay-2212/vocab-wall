-- Tips share the words table. kind = 'word' (vocabulary) or 'tip' (exam tip).
-- Existing rows keep the default 'word'.
ALTER TABLE words ADD COLUMN kind TEXT NOT NULL DEFAULT 'word';
CREATE INDEX IF NOT EXISTS idx_words_kind ON words(kind);
