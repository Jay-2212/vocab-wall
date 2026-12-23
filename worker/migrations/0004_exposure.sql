-- Exposure tracking (app 0.3.0): how long each row was really on screen, and when it was last shown.
-- times_shown is kept. Old rows start at 0 ms / never.
ALTER TABLE words ADD COLUMN total_visible_ms INTEGER NOT NULL DEFAULT 0;
ALTER TABLE words ADD COLUMN last_shown_at TEXT;
