package com.genius.superdrift3d;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;

/** One guest and at most one pending personal best per course, scoped to a Worker. */
final class ScoreSync {
    private static final int[] MIN_LAP = {30000, 20000, 15000};
    private final String origin, prefix;
    private final SharedPreferences prefs;
    private final LeaderboardApi api;
    private final ScheduledExecutorService worker;
    private final IntConsumer updated;
    private final String[] pending = new String[3], status = new String[3];
    private boolean paused, scheduled;
    private int backoff = 15;
    volatile boolean enabled;
    volatile String name, playerId;

    ScoreSync(String origin, SharedPreferences prefs, LeaderboardApi api,
              ScheduledExecutorService worker, IntConsumer updated) {
        this.origin = origin;
        this.prefs = prefs;
        this.api = api;
        this.worker = worker;
        this.updated = updated;
        prefix = origin + "/";
        enabled = !origin.isEmpty() && prefs.getBoolean(prefix + "enabled", true);
        name = prefs.getString(prefix + "name", "");
        playerId = prefs.getString(prefix + "id", "");
        if (enabled) for (int i = 0; i < 3; i++) {
            pending[i] = prefs.getString(prefix + "pending" + i, null);
            if (pending[i] != null) status[i] = "UPLOAD QUEUED";
        }
    }

    synchronized void setEnabled(boolean value) {
        if (origin.isEmpty()) return;
        enabled = value;
        SharedPreferences.Editor edit = prefs.edit().putBoolean(prefix + "enabled", value);
        if (!enabled) for (int i = 0; i < 3; i++) {
            clear(edit, i);
            status[i] = null;
        }
        edit.apply();
    }

    synchronized String status(int track) { return status[track]; }

    // Snapshot the splits now. Restarting the race clears the live lap array.
    synchronized void finish(int track, boolean arcade, int position, int time, String car, int[] laps) {
        if (!enabled || position != 1) return;
        status[track] = "LOCAL ONLY";
        if (laps.length != (track == 2 ? 2 : 1)) return;
        long total = 0;
        JSONArray splits = new JSONArray();
        for (int lap : laps) {
            if (lap < MIN_LAP[track]) return;
            total += lap;
            splits.put(lap);
        }
        if (total != time) return;
        int best = prefs.getInt(prefix + "best" + track, 0);
        if (best > 0 && time >= best) {
            status[track] = "BEST UNCHANGED";
            return;
        }
        if (pending[track] == null || time < prefs.getInt(prefix + "time" + track, Integer.MAX_VALUE)) {
            try {
                pending[track] = new JSONObject().put("car", car).put("position", position)
                        .put("mode", arcade ? "arcade" : "timeTrial").put("lapTimesMs", splits).toString();
            } catch (JSONException invalid) { return; }
            prefs.edit().putString(prefix + "pending" + track, pending[track])
                    .putInt(prefix + "time" + track, time).apply();
        }
        status[track] = "UPLOAD QUEUED";
        schedule(0);
    }

    synchronized void pause() { paused = true; }
    synchronized void resume() { paused = false; schedule(0); }

    private void clear(SharedPreferences.Editor edit, int track) {
        pending[track] = null;
        edit.remove(prefix + "pending" + track).remove(prefix + "time" + track);
    }

    private int next() {
        for (int i = 0; i < 3; i++) if (pending[i] != null) return i;
        return -1;
    }

    // Called under the queue lock. Network calls never hold it.
    private void schedule(int seconds) {
        if (scheduled || paused || !enabled || next() < 0) return;
        scheduled = true;
        worker.schedule(this::send, seconds, TimeUnit.SECONDS);
    }

    private String register() throws JSONException, IOException {
        String alias = "RACER " + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT);
        String body = new JSONObject().put("name", alias).toString();
        JSONObject result = new JSONObject(api.request("POST", origin + "/v1/players", body, null));
        String id = result.getString("playerId"), token = result.getString("token");
        if (!alias.equals(result.getString("name")) || id.isEmpty() || !token.matches("[0-9a-f]{64}"))
            throw new IOException("Invalid registration");
        // Persist the one-time credential before sending the first score.
        if (!prefs.edit().putString(prefix + "name", alias).putString(prefix + "id", id)
                .putString(prefix + "token", token).commit()) throw new IOException("Cannot save guest");
        playerId = id;
        name = alias;
        return token;
    }

    private void send() {
        int track, submitted;
        String body;
        synchronized (this) {
            track = next();
            if (paused || !enabled || track < 0) { scheduled = false; return; }
            body = pending[track];
            submitted = prefs.getInt(prefix + "time" + track, 0);
            status[track] = "SENDING TIME";
        }
        int best = 0, wait = 0;
        boolean rejected = false;
        String token = prefs.getString(prefix + "token", null);
        try {
            if (token == null) token = register();
            synchronized (this) {
                if (!enabled || pending[track] != body || paused) {
                    scheduled = false;
                    if (pending[track] == body) status[track] = "UPLOAD QUEUED";
                    schedule(0);
                    return;
                }
            }
            String response = api.request("PUT", origin + "/v1/boards/" + track, body, token);
            JSONObject result = new JSONObject(response);
            Object time = result.getJSONObject("best").get("timeMs");
            if (Integer.valueOf(track).equals(result.get("track")) && time instanceof Integer &&
                    (int) time > 0 && (int) time <= submitted)
                best = (int) time;
        } catch (LeaderboardApi.Failure failure) {
            wait = failure.retryAfter;
            if (failure.status == 401 && token != null) {
                // The Worker no longer recognizes this guest. Keep the unsent runs.
                SharedPreferences.Editor edit = prefs.edit().remove(prefix + "token")
                        .remove(prefix + "id").remove(prefix + "name");
                for (int i = 0; i < 3; i++) edit.remove(prefix + "best" + i);
                edit.apply();
                playerId = name = "";
            }
            rejected = failure.status == 400 || failure.status == 413 || failure.status == 415;
        } catch (IOException | JSONException | RuntimeException transientError) {
            // Keep the exact body for an idempotent retry, even if the reply was lost.
        }
        synchronized (this) {
            scheduled = false;
            if (best == 0 && !rejected) {
                if (pending[track] == body) status[track] = "UPLOAD QUEUED";
                schedule(Math.max(wait, backoff));
                backoff = Math.min(300, backoff * 2);
                return;
            }
            SharedPreferences.Editor edit = prefs.edit();
            if (best > 0) edit.putInt(prefix + "best" + track, best);
            // A better finish might have replaced this particular request while it was in flight.
            if (pending[track] == body) {
                clear(edit, track);
                status[track] = rejected ? "LOCAL ONLY" : best < submitted ? "BEST UNCHANGED" : "TIME SUBMITTED";
            }
            edit.apply();
            backoff = 15;
            schedule(0);
        }
        if (best > 0) updated.accept(track);
    }
}
