-- data.db schema v3: vitals corrections owed because attribute settling never completed.

CREATE TABLE IF NOT EXISTS vitals_corrections(
  player_uuid TEXT PRIMARY KEY,
  health REAL NOT NULL,
  absorption REAL NOT NULL
);
