import { after, before, beforeEach, test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { Miniflare, convertV4MiniflareOptions } from "miniflare";

const config = JSON.parse(readFileSync("wrangler.jsonc", "utf8"));
const worker = new Miniflare(convertV4MiniflareOptions({
  cf: false,
  modules: true,
  scriptPath: config.main,
  compatibilityDate: config.compatibility_date,
  d1Databases: ["DB"],
  ratelimits: Object.fromEntries(config.ratelimits.map(({ name, ...opts }) => [name, opts])),
}));
let db;
before(async () => {
  db = await worker.getD1Database("DB");
  for (const file of readdirSync("migrations").filter(f => f.endsWith(".sql")).sort()) {
    const sql = readFileSync("migrations/" + file, "utf8");
    await db.batch(sql.split(";").filter(s => s.trim()).map(s => db.prepare(s)));
  }
});
after(() => worker.dispose());
beforeEach(async () => {
  await db.prepare("DELETE FROM players").run();
});

let ip = 1;
async function call(path, method = "GET", token, data, status = 200, address = ip++) {
  const headers = { "CF-Connecting-IP": "192.0.2." + address };
  if (token) headers.Authorization = "Bearer " + token;
  if (data !== undefined) headers["Content-Type"] = "application/json";
  const response = await worker.dispatchFetch("https://test.invalid/v1/" + path, {
    method, headers, body: typeof data === "string" ? data : JSON.stringify(data),
  });
  const text = await response.text();
  assert.equal(response.status, status, method + " " + path + " " + text);
  if (token || method === "POST") assert.doesNotMatch(response.headers.get("Cache-Control") ?? "", /public/);
  return text ? JSON.parse(text) : null;
}
const join = name => call("players", "POST", null, { name }, 201);
const result = (time, car = "FC") => ({ car, mode: "arcade", position: 1, lapTimesMs: [time] });
const submit = (track, player, score) => call("boards/" + track, "PUT", player.token, score);

test("a guest owns their times and can delete them and revoke their token", async () => {
  const a = await join("Ace 01");
  const b = await join("Ace 01");
  assert.notEqual(a.playerId, b.playerId);
  const row = await db.prepare("SELECT token_hash FROM players WHERE id=?").bind(a.playerId).first();
  assert.notEqual(row.token_hash, a.token);
  const entry = result(120013);
  await call("boards/0", "PUT", a.playerId, entry, 401);
  await call("boards/0", "PUT", "a".repeat(64), entry, 401);
  await call("boards/0", "PUT", b.token, { ...entry, playerId: a.playerId }, 400);
  assert.equal((await submit(0, a, entry)).improved, true);
  assert.equal((await call("me", "GET", b.token)).bests.length, 0);
  assert.deepEqual((await call("boards/0")).entries, [
    { rank: 1, playerId: a.playerId, name: a.name, timeMs: 120013, car: "FC", mode: "arcade" },
  ]);
  await call("me", "DELETE", a.token, undefined, 204);
  await call("me", "GET", a.token, undefined, 401);
  assert.equal(await db.prepare("SELECT COUNT(*) AS n FROM bests").first("n"), 0);
});

test("a rename keeps the same guest, ranks and times on every course", async () => {
  const guest = await join("RACER ABC123");
  const other = await join("Rival");
  await submit(0, guest, result(121000));
  await submit(1, other, result(68000));
  await submit(1, guest, result(69000));
  const before = await call("me", "GET", guest.token);
  const name = "Blue_Drift-7";
  await call("me", "PUT", null, { name }, 401);
  await call("me", "PUT", guest.token, { name, playerId: other.playerId }, 400);
  for (const invalid of ["A", "-Ace", "Ace!", "Ace ", "A".repeat(21)])
    await call("me", "PUT", guest.token, { name: invalid }, 400);
  assert.deepEqual(await call("me", "GET", guest.token), before);
  for (let i = 0; i < 2; i++)
    assert.deepEqual(await call("me", "PUT", guest.token, { name }), { name, playerId: guest.playerId });
  assert.deepEqual(await call("me", "GET", guest.token), { ...before, name });
  assert.equal((await call("boards/0")).entries[0].name, name);
  assert.deepEqual((await call("boards/1")).entries.map(r => r.name), ["Rival", name]);
});

test("retries, ties and concurrent finishes preserve the winning car and mode", async () => {
  const racer = await join("Drift");
  await submit(1, racer, result(82000));
  const winner = { ...result(69003, "HachiRoku"), mode: "timeTrial" };
  await Promise.all([winner, result(71000), result(77000, "Ferrari")].map(s => submit(1, racer, s)));
  const best = { timeMs: 69003, car: "HachiRoku", mode: "timeTrial" };
  for (const score of [winner, result(69003), result(92000)]) {
    assert.deepEqual(await submit(1, racer, score), { track: 1, improved: false, best });
  }
  const night = await submit(2, racer, { ...result(1, "Skyline"), lapTimesMs: [50000, 58001] });
  assert.equal(night.best.timeMs, 108001);
  assert.deepEqual((await call("me", "GET", racer.token)).bests,
    [{ track: 1, ...best }, { track: 2, ...night.best }]);
  assert.equal((await call("boards/1")).entries.length, 1);
  assert.equal((await call("boards/2")).entries.length, 1);
});

test("only first-place results with valid car, mode and full lap times qualify", async () => {
  const { token } = await join("Checker");
  for (const bad of [{ car: "Other" }, { position: 2 }, { mode: "replay" }, { position: "1" },
    { lapTimesMs: [1000] }, { lapTimesMs: [63000.1] }, { lapTimesMs: ["70000"] },
    { lapTimesMs: [40000, 50000] }, { lapTimesMs: [2147483648] }, { rank: 1 }]) {
    await call("boards/1", "PUT", token, { ...result(71000), ...bad }, 400);
  }
  const other = await join("Night");
  await call("boards/2", "PUT", other.token, result(99000), 400);
  await call("boards/0", "PUT", null, result(110000), 401);
  await call("boards/1", "POST", token, result(80000), 405);
  assert.deepEqual((await call("me", "GET", token)).bests, []);
});

test("malformed requests, large payloads and registration bursts are rejected", async () => {
  await call("players", "POST", null, undefined, 415);
  await call("players", "POST", null, "{", 400);
  await call("players", "POST", null, { name: "A".repeat(1024) }, 413);
  await call("players", "POST", null, { name: "<user>" }, 400);
  await call("boards/3", "GET", null, undefined, 404);
  // Allow for a 60-second window to roll over during the burst.
  for (let i = 0; i < 11; i++) {
    const response = await worker.dispatchFetch("https://test.invalid/v1/players", {
      method: "POST", headers: { "Content-Type": "application/json", "CF-Connecting-IP": "192.0.2.240" },
      body: JSON.stringify({ name: "Guest" }),
    });
    await response.text();
    if (response.status === 429) {
      assert.ok(i >= 5);
      assert.equal(response.headers.get("Retry-After"), "60");
      return;
    }
    assert.equal(response.status, 201);
  }
  assert.fail("signup limit was not applied");
});

test("global ranks stop at 50 with stable ties across page boundaries", async () => {
  const statements = [];
  for (let i = 51; i >= 1; i--) {
    const id = "p" + String(i).padStart(2, "0");
    statements.push(db.prepare("INSERT INTO players VALUES (?, ?, ?)").bind(id, id, id));
    statements.push(db.prepare("INSERT INTO bests VALUES (?, 0, ?, 'LanEvo', 'arcade', ?)")
      .bind(id, i === 11 ? 90110 : 90100 + i, i));
  }
  for (let i = 0; i < statements.length; i += 30) await db.batch(statements.slice(i, i + 30));
  for (let page = 1; page <= 5; page++) {
    const { entries, hasNext } = await call("boards/0?page=" + page);
    assert.equal(entries.length, 10);
    assert.equal(hasNext, page < 5);
    entries.forEach(({ rank, playerId }, i) => {
      assert.equal(rank, (page - 1) * 10 + i + 1);
      assert.equal(playerId, "p" + String(rank).padStart(2, "0"));
    });
  }
  for (const query of ["page=0", "page=6", "page=2&page=1", "limit=999"]) {
    await call("boards/0?" + query, "GET", null, undefined, 400);
  }
});
