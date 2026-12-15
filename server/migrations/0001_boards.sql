CREATE TABLE players (
    id TEXT PRIMARY KEY NOT NULL,
    name TEXT NOT NULL CHECK(length(name) BETWEEN 2 AND 20),
    token_hash TEXT NOT NULL UNIQUE
) STRICT;

CREATE TABLE bests (
    player_id TEXT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    track INTEGER NOT NULL CHECK(track IN (0, 1, 2)),
    time_ms INTEGER NOT NULL CHECK(time_ms BETWEEN 1 AND 2147483647),
    car TEXT NOT NULL CHECK(car IN ('LanEvo', 'FC', 'Skyline', 'HachiRoku', 'Ferrari')),
    mode TEXT NOT NULL CHECK(mode IN ('arcade', 'timeTrial')),
    achieved_at INTEGER NOT NULL,
    PRIMARY KEY (player_id, track)
) STRICT;

CREATE INDEX leaderboard ON bests(track, time_ms, achieved_at, player_id);
