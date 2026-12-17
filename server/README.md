# Global times for Super Drift 3D

One Cloudflare Worker and one D1 database. No runtime npm dependencies, separate server, custom domain or scheduled tasks. This is a standalone API. The Android app still runs offline and keeps its local boards.

## Host on the free plan

Use a Cloudflare account on **Workers Free** and a current Node.js 24 LTS installation. Check the plan in the dashboard before creating anything, especially if the account already hosts other Workers. Do not enable a paid plan. Run these commands from the repository root in PowerShell. Replace `npm` and `npx` with `npm.cmd` and `npx.cmd` if PowerShell blocks scripts.

1. Install the pinned tools and check the project locally.

   ```powershell
   cd server
   npm ci
   npm test
   npm run check
   ```

2. Sign in through Wrangler, check the account, then create the database once. Keep the returned database UUID. Decline any prompt to edit the checked-in configuration.

   ```powershell
   npx wrangler login
   npx wrangler whoami
   npx wrangler d1 create super-drift --no-update-config
   ```

3. Create a local deployment configuration with that UUID. This file is ignored by Git. Keep the binding named `DB`. If you later change the tracked configuration, repeat this step with the same database UUID.

   ```powershell
   $id = [guid]::Parse((Read-Host 'D1 database UUID').Trim())
   $source = Get-Content -Raw wrangler.jsonc
   $live = $source.Replace([guid]::Empty.ToString(), $id.ToString())
   [IO.File]::WriteAllText((Join-Path $PWD 'wrangler.live.jsonc'), $live)
   ```

4. Apply the schema, then deploy. Register a free `workers.dev` subdomain if prompted. The deploy command prints the HTTPS URL. GitHub Actions runs tests and a dry run only.

   ```powershell
   npm run migrate:live
   npm run deploy
   $base = (Read-Host 'Worker URL').TrimEnd('/')
   Invoke-RestMethod "$base/v1/boards/0"
   ```

   A new board returns Coastal City with an empty entries array. For later updates, run the migration command before deploying new code. If the database already exists, find its ID with `npx wrangler d1 list` and skip creation.

[Workers Free](https://developers.cloudflare.com/workers/platform/limits/) includes 100,000 requests per day. [D1 Free](https://developers.cloudflare.com/d1/platform/pricing/) includes 5 million row reads and 100,000 row writes per day, with 5 GB of account storage and a [500 MB limit per database](https://developers.cloudflare.com/d1/platform/limits/). Index updates count toward writes. These are shared allowances. Exhausting a daily allowance interrupts service until reset. Storage limits require cleanup. Check usage in the Workers and D1 dashboards. The project does not change your plan or cap costs on an already paid account.

## Local testing

From `server`, run `npm run migrate` and then `npm run dev`. Use the printed loopback URL in a second PowerShell window. Wrangler stores local data under the ignored `.wrangler` directory. The automated suite uses a separate temporary database.

```powershell
$base = 'http://127.0.0.1:8787'
$guest = Invoke-RestMethod "$base/v1/players" -Method Post -ContentType application/json -Body '{"name":"Apex 7"}'
$auth = @{ Authorization = "Bearer $($guest.token)" }
$run = '{"car":"Skyline","mode":"arcade","position":1,"lapTimesMs":[53421,51606]}'
Invoke-RestMethod "$base/v1/boards/2" -Method Put -Headers $auth -ContentType application/json -Body $run
Invoke-RestMethod "$base/v1/boards/2?page=1" | ConvertTo-Json -Depth 4
Invoke-RestMethod "$base/v1/me" -Headers $auth
Invoke-RestMethod "$base/v1/me" -Method Delete -Headers $auth
```

## API contract

Use HTTPS in production. JSON requests are limited to 1,024 bytes. Endpoints requiring authentication take `Authorization: Bearer <token>`. Keep the token private. The public player ID is separate.

| Request | Auth | Behavior |
| --- | --- | --- |
| `POST /v1/players` | No | Send `{"name":"Apex 7"}`. Returns 201 with `playerId`, `name`, and a guest token shown once. |
| `GET /v1/boards/{track}?page=1` | No | Returns `track`, `course`, `page`, `hasNext`, and up to ten entries. Pages 1 to 5, default 1. Responses can be cached for 15 seconds. |
| `PUT /v1/boards/{track}` | Yes | Send a finish as above. Returns `track`, `improved`, and `best` with `timeMs`, `car` and `mode`. Retries are safe. |
| `GET /v1/me` | Yes | Returns `playerId`, `name` and personal bests by track, including times outside the top 50. |
| `PUT /v1/me` | Yes | Send `{"name":"Night Drift"}` to rename the authenticated guest. Returns `playerId` and `name`. Preserves the guest token, scores and ranking timestamps. Shares the score submission rate limit. |
| `DELETE /v1/me` | Yes | Permanently deletes the guest and scores, invalidates the token and returns 204. |

The public entries contain rank, playerId, name, timeMs, car and mode. Choose a pseudonym of 2 to 20 ASCII characters with letters or digits at both ends. Internal spaces, underscores and hyphens are allowed. Names can repeat. Losing a guest token loses access to that identity. The database stores only the SHA-256 digest of each random 256-bit token.

Tracks match the game's zero-based IDs. Submit whole milliseconds from the finished race's lap times. The server sums them, keeping the original timing precision.

| Track | Course | Laps | Minimum per lap |
| --- | --- | ---: | ---: |
| 0 | Coastal City | 1 | 30,000 ms |
| 1 | Cherry Mountain | 1 | 20,000 ms |
| 2 | Neon Good Times | 2 | 15,000 ms |

The combined board accepts `arcade` and `timeTrial` finishes with numeric position 1 and a car ID of `FC`, `LanEvo`, `Skyline`, `HachiRoku` or `Ferrari`. One best per player per course. A faster time atomically replaces the old time and car. Equal times retain the earlier result. Ties between players sort by server timestamp then public ID.

**Trust boundary.** Lap floors are provisional filters for obviously invalid results. A guest can fabricate plausible times, choose a car, claim a win or register more than once. This is a casual board. Competitive prizes would need independent race verification. Avoid putting any shared server secret in the game.

Errors return an `error` code. Expect 400 for invalid data, 401 for missing or invalid credentials, 404 or 405 for unknown paths or methods, 413 or 415 for body size or type, and 429 or 503 for throttling or temporary failure. Respect `Retry-After` and avoid repeated polling. Cloudflare may also respond directly when a quota is reached. [Rate limits](https://developers.cloudflare.com/workers/runtime-apis/bindings/rate-limit/) are approximate per Cloudflare location. Each minute allows 120 requests and five registrations per source IP, plus ten submissions per player. Shared networks can hit the same IP limit.
