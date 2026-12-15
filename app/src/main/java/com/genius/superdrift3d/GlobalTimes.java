package com.genius.superdrift3d;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Read-only global boards. Each course/page owns its request and last valid snapshot. */
final class GlobalTimes {
    static final class Page {
        final String[] names = new String[10], cars = new String[10];
        final int[] times = new int[10];
        final boolean hasNext;

        Page(boolean hasNext) { this.hasNext = hasNext; }
    }

    static final class Slot {
        volatile Page page;
        volatile boolean loading, unavailable;
        volatile long refreshed;
    }

    private final Slot[] slots = new Slot[15];
    private final ExecutorService workers = Executors.newFixedThreadPool(2);
    private final SharedPreferences cache;
    private final String origin;

    GlobalTimes(String origin, SharedPreferences cache) {
        this.origin = origin;
        this.cache = cache;
    }

    // Called on entry and navigation only. A late response can only update its own slot.
    Slot open(int track, int index) {
        int key = track * 5 + index;
        Slot slot = slots[key];
        if (slot == null) slots[key] = slot = new Slot();
        if (!slot.loading && (slot.refreshed == 0 ||
                System.nanoTime() - slot.refreshed >= TimeUnit.SECONDS.toNanos(15))) {
            slot.loading = true;
            Slot target = slot;
            workers.execute(() -> refresh(target, track, index + 1));
        }
        return slot;
    }

    private void refresh(Slot slot, int track, int page) {
        String address = origin + "/v1/boards/" + track + "?page=" + page;
        try {
            if (slot.page == null) slot.page = parse(cache.getString(address, ""), track, page);
            if (origin.isEmpty()) {
                slot.unavailable = true;
                return;
            }
            String json = fetch(address);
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

    private static String fetch(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(4000);
            connection.setRequestProperty("Accept", "application/json");
            if (connection.getResponseCode() != 200) throw new IOException("Board unavailable");
            try (InputStream input = connection.getInputStream()) {
                byte[] bytes = new byte[8192];
                int n = 0, count;
                while (n < bytes.length && (count = input.read(bytes, n, bytes.length - n)) != -1) n += count;
                if (n == bytes.length) throw new IOException("Oversized board");
                return new String(bytes, 0, n, StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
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
                result.cars[i] = car;
                result.times[i] = row.getInt("timeMs");
            }
            return result;
        } catch (JSONException ignored) {
            return null;
        }
    }

    void dispose() { workers.shutdownNow(); }
}
