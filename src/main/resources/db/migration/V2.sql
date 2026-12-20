-- data.db schema v2: monotonic backup clock surviving world rollback after a crash.

CREATE TABLE IF NOT EXISTS backup_clock(
  id INTEGER PRIMARY KEY CHECK (id = 1),
  game_tick INTEGER NOT NULL,
  restore_tick INTEGER NOT NULL
);
