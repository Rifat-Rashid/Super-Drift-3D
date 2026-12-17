package com.genius.superdrift3d;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Serialize board reads with submissions so a late GET can't undo a successful upload. */
final class GlobalTimes {
    static final class Page {
        final String[] names = new String[10], cars = new String[10], ids = new String[10];
        final int[] times = new int[10];
        final boolean hasNext;

        Page(boolean hasNext) { this.hasNext = hasNext; }
    }

    static final class Slot {
        volatile Page page;
        volatile boolean loading, unavailable;
        long refreshed;
        boolean restored;
    }

    private final Slot[] slots = new Slot[15];
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private final SharedPreferences cache;
    private final LeaderboardApi api;
    private final String origin;
    private volatile int visible = -1;
    final ScoreSync scores;

    GlobalTimes(String origin, SharedPreferences cache) {
        this(origin, cache, LeaderboardApi::http);
    }

    GlobalTimes(String origin, SharedPreferences cache, LeaderboardApi api) {
        this.origin = origin;
        this.cache = cache;
        this.api = api;
        for (int i = 0; i < slots.length; i++) slots[i] = new Slot();
        scores = new ScoreSync(origin, cache, api, worker, this::submitted);
        scores.resume();
    }

    boolean configured() { return !origin.isEmpty(); }
    void close() { visible = -1; }

    Slot open(int track, int index) {
        int key = track * 5 + index;
        Slot slot = slots[key];
        // Show the last saved page even when the network worker is busy retrying a score.
        if (!slot.restored) {
            slot.page = parse(cache.getString(address(track, index + 1), ""), track, index + 1);
            slot.restored = true;
        }
        visible = key;
        worker.execute(() -> refresh(key));
        return slot;
    }

    private void submitted(int track) {
        // Renaming a guest affects every course.
        for (int i = 0; i < slots.length; i++)
            if (track < 0 || i / 5 == track) slots[i].refreshed = 0;
        int key = visible;
        if (key >= 0 && (track < 0 || key / 5 == track)) refresh(key);
    }

    private String address(int track, int page) {
        return origin + "/v1/boards/" + track + "?page=" + page;
    }

    private void refresh(int key) {
        Slot slot = slots[key];
        if (key != visible || slot.refreshed != 0 &&
                System.nanoTime() - slot.refreshed < TimeUnit.SECONDS.toNanos(15)) return;
        int track = key / 5, page = key % 5 + 1;
        String address = address(track, page);
        slot.loading = true;
        try {
            if (origin.isEmpty()) {
                slot.unavailable = true;
                return;
            }
            String json = api.request("GET", address, null, null);
            Page result = parse(json, track, page);
            if (result == null) throw new IOException("Invalid board");
            cache.edit().putString(address, json).apply();
            slot.page = result;
            slot.unavailable = false;
            slot.refreshed = System.nanoTime();
        } catch (IOException | RuntimeException ignored) {
            slot.unavailable = true;
        } finally {
            slot.loading = false;
        }
    }

    // The font atlas only covers ASCII. Reject a bad page as a unit to preserve saved rows.
    static Page parse(String json, int track, int page) {
        if (json.isEmpty()) return null;
        try {
            JSONObject board = new JSONObject(json);
            if (!Integer.valueOf(track).equals(board.get("track")) ||
                    !Integer.valueOf(page).equals(board.get("page")) ||
                    !(board.get("hasNext") instanceof Boolean)) return null;
            JSONArray rows = board.getJSONArray("entries");
            Page result = new Page(board.getBoolean("hasNext"));
            if (rows.length() > 10 || result.hasNext && (page == 5 || rows.length() != 10)) return null;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                int rank = (page - 1) * 10 + i + 1;
                if (!Integer.valueOf(rank).equals(row.get("rank")) ||
                        !(row.get("timeMs") instanceof Integer) || row.getInt("timeMs") <= 0 ||
                        !(row.get("name") instanceof String) || !(row.get("car") instanceof String)) return null;
                String name = row.getString("name"), car = row.getString("car");
                if (!name.matches("[A-Za-z0-9 _-]{2,20}") ||
                        !car.matches("FC|LanEvo|Skyline|HachiRoku|Ferrari")) return null;
                result.names[i] = name;
                result.ids[i] = row.optString("playerId", "");
                result.cars[i] = car;
                result.times[i] = row.getInt("timeMs");
            }
            return result;
        } catch (JSONException ignored) {
            return null;
        }
    }

    void dispose() { close(); scores.pause(); worker.shutdownNow(); }
}
