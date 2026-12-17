// Track numbers, car IDs and time units match Records and Race on Android.
// The generous lap floors are sanity checks, not proof that a race was played.
const tracks = [
  { name: "Coastal City", laps: 1, minLapMs: 30000 },
  { name: "Cherry Mountain", laps: 1, minLapMs: 20000 },
  { name: "Neon Good Times", laps: 2, minLapMs: 15000 },
];
const cars = ["LanEvo", "FC", "Skyline", "HachiRoku", "Ferrari"];
const maxBytes = 1024;

function reply(data, status = 200, headers = {}) {
  return Response.json(data, { status, headers: { "Cache-Control": "no-store", ...headers } });
}

function fail(status, error, headers) {
  throw reply({ error }, status, headers);
}

async function limit(binding, key) {
  if (!(await binding.limit({ key })).success) {
    fail(429, "rate_limited", { "Retry-After": "60" });
  }
}

async function body(request, fields) {
  if (request.headers.get("Content-Type")?.split(";")[0].trim().toLowerCase() !== "application/json") {
    fail(415, "expected_json");
  }
  if (Number(request.headers.get("Content-Length")) > maxBytes) fail(413, "body_too_large");
  const buffer = new Uint8Array(maxBytes);
  let size = 0;
  if (request.body) {
    for await (const part of request.body) {
      if (size + part.byteLength > maxBytes) fail(413, "body_too_large");
      buffer.set(part, size);
      size += part.byteLength;
    }
  }
  let value;
  try {
    value = JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(buffer.subarray(0, size)));
  } catch {
    fail(400, "invalid_json");
  }
  if (!value || typeof value !== "object" || Array.isArray(value) ||
      Object.keys(value).length !== fields.length || !fields.every(k => Object.hasOwn(value, k))) {
    fail(400, "invalid_fields");
  }
  return value;
}

function hex(bytes) {
  return Array.from(bytes, byte => byte.toString(16).padStart(2, "0")).join("");
}

async function hash(token) {
  return hex(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(token))));
}

async function playerName(request) {
  const { name } = await body(request, ["name"]);
  if (typeof name !== "string" || !/^[a-zA-Z0-9][a-zA-Z0-9 _-]{0,18}[a-zA-Z0-9]$/.test(name)) {
    fail(400, "invalid_name");
  }
  return name;
}

async function register(request, db) {
  const name = await playerName(request);
  const playerId = crypto.randomUUID();
  const token = hex(crypto.getRandomValues(new Uint8Array(32)));
  await db.prepare("INSERT INTO players (id, name, token_hash) VALUES (?, ?, ?)")
    .bind(playerId, name, await hash(token)).run();
  return reply({ playerId, name, token }, 201);
}

async function authenticate(request, db) {
  const token = /^Bearer ([a-f0-9]{64})$/i.exec(request.headers.get("Authorization") ?? "")?.[1];
  const player = token && await db.prepare("SELECT id AS playerId, name FROM players WHERE token_hash = ?")
    .bind(await hash(token)).first();
  if (!player) fail(401, "invalid_token", { "WWW-Authenticate": "Bearer" });
  return player;
}

async function submit(request, db, playerId, track) {
  const { car, mode, position, lapTimesMs } = await body(request, ["car", "mode", "position", "lapTimesMs"]);
  if (!cars.includes(car) || !["arcade", "timeTrial"].includes(mode) || position !== 1) {
    fail(400, "ineligible_result");
  }
  const { laps, minLapMs } = tracks[track];
  if (!Array.isArray(lapTimesMs) || lapTimesMs.length !== laps ||
      lapTimesMs.some(t => !Number.isSafeInteger(t) || t < minLapMs)) fail(400, "invalid_laps");
  const timeMs = lapTimesMs.reduce((sum, t) => sum + t, 0);
  if (timeMs > 2147483647) fail(400, "invalid_laps");

  // Check and replace in SQL so a slow request cannot overwrite a faster finish.
  // A retry or tie keeps the original car, mode and timestamp. D1 batches are atomic.
  const [write, read] = await db.batch([
    db.prepare(`INSERT INTO bests (player_id, track, time_ms, car, mode, achieved_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT(player_id, track) DO UPDATE SET
                  time_ms = excluded.time_ms, car = excluded.car,
                  mode = excluded.mode, achieved_at = excluded.achieved_at
                WHERE excluded.time_ms < bests.time_ms`)
      .bind(playerId, track, timeMs, car, mode, Date.now()),
    db.prepare("SELECT time_ms AS timeMs, car, mode FROM bests WHERE player_id = ? AND track = ?")
      .bind(playerId, track),
  ]);
  return reply({ track, improved: write.meta.changes === 1, best: read.results[0] });
}

async function board(db, track, page) {
  const offset = (page - 1) * 10;
  const { results } = await db.prepare(`
    SELECT b.player_id AS playerId, p.name, b.time_ms AS timeMs, b.car, b.mode
    FROM bests b JOIN players p ON p.id = b.player_id
    WHERE b.track = ? ORDER BY b.time_ms, b.achieved_at, b.player_id LIMIT ? OFFSET ?`)
    .bind(track, page < 5 ? 11 : 10, offset).all();
  const entries = results.slice(0, 10).map((row, i) => ({ rank: offset + i + 1, ...row }));
  return reply({ track, course: tracks[track].name, page, hasNext: results.length > 10, entries },
    200, { "Cache-Control": "public, max-age=15" });
}

async function route(request, env) {
  const { pathname, searchParams } = new URL(request.url);
  const { method } = request;
  const db = env.DB;
  const ip = request.headers.get("CF-Connecting-IP") ?? "local";
  await limit(env.REQUESTS, ip);
  const match = /^\/v1\/boards\/([012])$/.exec(pathname);
  if (match && method === "GET") {
    const page = searchParams.get("page") ?? "1";
    if (!/^[1-5]$/.test(page) || searchParams.size > 1) fail(400, "invalid_page");
    if (searchParams.size && !searchParams.has("page")) fail(400, "invalid_query");
    return board(db, Number(match[1]), Number(page));
  }
  if (searchParams.size) fail(400, "invalid_query");
  if (pathname === "/v1/players") {
    if (method !== "POST") fail(405, "method_not_allowed", { Allow: "POST" });
    await limit(env.SIGNUPS, ip);
    return register(request, db);
  }
  if (match) {
    if (method !== "PUT") fail(405, "method_not_allowed", { Allow: "GET, PUT" });
    const { playerId } = await authenticate(request, db);
    await limit(env.SCORES, playerId);
    return submit(request, db, playerId, Number(match[1]));
  }
  if (pathname === "/v1/me") {
    if (!["GET", "PUT", "DELETE"].includes(method)) fail(405, "method_not_allowed", { Allow: "GET, PUT, DELETE" });
    const player = await authenticate(request, db);
    if (method === "PUT") {
      await limit(env.SCORES, player.playerId);
      const name = await playerName(request);
      if (name !== player.name) {
        await db.prepare("UPDATE players SET name = ? WHERE id = ?").bind(name, player.playerId).run();
      }
      return reply({ playerId: player.playerId, name });
    }
    if (method === "DELETE") {
      await db.prepare("DELETE FROM players WHERE id = ?").bind(player.playerId).run();
      return new Response(null, { status: 204 });
    }
    const { results } = await db.prepare(`SELECT track, time_ms AS timeMs, car, mode
      FROM bests WHERE player_id = ? ORDER BY track`).bind(player.playerId).all();
    return reply({ ...player, bests: results });
  }
  fail(404, "not_found");
}

export default {
  async fetch(request, env) {
    try {
      return await route(request, env);
    } catch (error) {
      if (error instanceof Response) return error;
      // Keep credentials, query details and request bodies out of responses and logs.
      console.error("Leaderboard request failed", error.name);
      return reply({ error: "unavailable" }, 503, { "Retry-After": "60" });
    }
  },
};
