package com.genius.superdrift3d;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;

/** Simulate Worker replies and restarts without accessing the public boards. */
public class ScoreSyncTest {
    private final Map<String,Object> data = Collections.synchronizedMap(new HashMap<>());
    private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
    private final List<JSONObject> scores = Collections.synchronizedList(new ArrayList<>());
    private final CountDownLatch release = new CountDownLatch(1);
    private volatile boolean delay;
    private volatile int putStatus = 200, best;
    private volatile String publicName;
    private final String origin = "https://test.invalid";
    private GlobalTimes boards;

    private SharedPreferences storage() {
        return (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (prefs, read, args) -> {
                    if (read.getName().startsWith("get")) return data.getOrDefault(args[0], args[1]);
                    if (!read.getName().equals("edit")) throw new AssertionError(read);
                    return Proxy.newProxyInstance(getClass().getClassLoader(),
                            new Class<?>[]{SharedPreferences.Editor.class}, (edit, write, values) -> {
                                String method = write.getName();
                                if (method.equals("apply")) return null;
                                if (method.equals("commit")) return true;
                                if (method.equals("remove")) data.remove(values[0]);
                                else if (method.startsWith("put")) data.put((String) values[0], values[1]);
                                else throw new AssertionError(write);
                                return edit;
                            });
                });
    }

    private GlobalTimes open() { return new GlobalTimes(origin, storage(), this::request); }

    @Before public void connect() { boards = open(); }

    private String request(String method, String address, String body, String token) throws IOException {
        assertTrue(address.startsWith(origin + "/"));
        String path = address.substring(origin.length());
        String key = "a".repeat(64);
        requests.add(method + " " + path + " " + (token == null ? "public" :
                token.equals(key) ? "guest" : "invalid"));
        try {
            if (method.equals("POST")) {
                publicName = new JSONObject(body).getString("name");
                return new JSONObject(body).put("playerId", "guest1").put("token", key).toString();
            }
            if (path.equals("/v1/me") && method.equals("PUT")) {
                if (putStatus != 200) throw new LeaderboardApi.Failure(putStatus, 60);
                publicName = new JSONObject(body).getString("name");
                return new JSONObject(body).put("playerId", "guest1").toString();
            }
            if (method.equals("PUT")) {
                JSONObject run = new JSONObject(body);
                scores.add(run);
                if (delay) release.await(3, TimeUnit.SECONDS);
                if (putStatus != 200) throw new LeaderboardApi.Failure(putStatus, 60);
                int total = 0;
                JSONArray laps = run.getJSONArray("lapTimesMs");
                for (int i = 0; i < laps.length(); i++) total += laps.getInt(i);
                if (best == 0 || total < best) best = total;
                return "{\"track\":" + path.charAt(path.length()-1) + ",\"best\":{\"timeMs\":" + best + "}}";
            }
            String row = best == 0 ? "" : "{\"rank\":1,\"playerId\":\"guest1\",\"name\":\"" + publicName + "\",\"car\":\"FC\",\"timeMs\":" + best + "}";
            return "{\"track\":1,\"page\":1,\"hasNext\":false,\"entries\":[" + row + "]}";
        } catch (InterruptedException | JSONException e) { throw new AssertionError(e); }
    }

    @After public void stop() {
        release.countDown();
        boards.dispose();
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean() && System.nanoTime() < end) Thread.sleep(10);
        assertTrue("Expected leaderboard update", condition.getAsBoolean());
    }

    @Test public void retriesFastestOfflineSplitsAsSameGuestAfterRestart() throws Exception {
        boards.scores.setName("Apex");
        putStatus = 503;
        boards.scores.finish(2, true, 1, 120000, "FC", new int[]{60000,60000});
        await(() -> scores.size() == 1 && "UPLOAD QUEUED".equals(boards.scores.status(2)));
        String name = boards.scores.name;
        int[] laps = {56006, 51003};
        boards.scores.finish(2, false, 1, 107009, "Ferrari", laps);
        laps[0] = 0;
        boards.scores.finish(2, true, 1, 110000, "FC", new int[]{59000,51000});
        boards.dispose();
        putStatus = 200;
        boards = open();
        await(() -> "TIME SUBMITTED".equals(boards.scores.status(2)));
        assertEquals(name, boards.scores.name);
        assertEquals(List.of("POST /v1/players public", "PUT /v1/boards/2 guest", "PUT /v1/boards/2 guest"), requests);
        JSONObject retry = scores.get(1);
        assertEquals("timeTrial", retry.getString("mode"));
        assertEquals("Ferrari", retry.getString("car"));
        assertEquals(1, retry.getInt("position"));
        assertEquals("[56006,51003]", retry.getJSONArray("lapTimesMs").toString());
        assertEquals(107009, best);
    }

    @Test public void slowReplyCannotEraseFasterRaceAndVisiblePageRefreshes() throws Exception {
        boards.scores.setName("Apex");
        GlobalTimes.Slot board = boards.open(1, 0);
        await(() -> board.page != null);
        assertEquals(0, board.page.times[0]);
        delay = true;
        boards.scores.finish(1, true, 1, 79000, "FC", new int[]{79000});
        await(() -> scores.size() == 1);
        boards.scores.finish(1, true, 1, 76432, "FC", new int[]{76432});
        release.countDown();
        await(() -> board.page.times[0] == 76432);
        assertEquals(boards.scores.playerId, board.page.ids[0]);
        assertEquals("arcade", scores.get(1).getString("mode"));
        boards.scores.finish(1, false, 1, 76432, "FC", new int[]{76432});
        boards.scores.finish(1, false, 1, 93000, "FC", new int[]{93000});
        assertEquals("BEST UNCHANGED", boards.scores.status(1));
        assertEquals(2, scores.size());
        assertEquals("GET /v1/boards/1?page=1 public", requests.get(requests.size()-1));
    }

    @Test public void noSignupForLossBadLapsOrDisabledSharing() {
        boards.scores.pause();
        boards.scores.finish(0, true, 2, 140000, "FC", new int[]{140000});
        boards.scores.finish(0, false, 1, 29999, "FC", new int[]{29999});
        boards.scores.finish(1, true, 1, 68000, "FC", new int[]{67000});
        boards.scores.finish(2, true, 1, 98000, "FC", new int[]{98000});
        assertTrue(data.isEmpty());
        boards.scores.finish(0, true, 1, 140000, "FC", new int[]{140000});
        boards.scores.setEnabled(false);
        boards.dispose();
        boards = open();
        assertFalse(boards.scores.enabled);
        boards.scores.finish(0, true, 1, 130000, "FC", new int[]{130000});
        assertEquals(1, data.size());
        assertTrue(requests.isEmpty());
    }

    @Test public void revokedGuestIsReplacedWithoutLosingPendingTime() throws Exception {
        boards.scores.setName("Apex");
        putStatus = 401;
        boards.scores.finish(0, true, 1, 139820, "LanEvo", new int[]{139820});
        await(() -> scores.size() == 1 && "UPLOAD QUEUED".equals(boards.scores.status(0)));
        assertTrue(boards.scores.playerId.isEmpty());
        boards.dispose();
        putStatus = 200;
        boards = open();
        await(() -> "TIME SUBMITTED".equals(boards.scores.status(0)));
        assertEquals("POST /v1/players public", requests.get(2));
        assertEquals(scores.get(0).toString(), scores.get(1).toString());
        assertEquals(139820, best);
    }

    @Test public void rejectedTimeDoesNotBlockLaterRunsOrRetryForever() throws Exception {
        boards.scores.setName("Apex");
        putStatus = 400;
        boards.scores.finish(1, true, 1, 58000, "FC", new int[]{58000});
        await(() -> "LOCAL ONLY".equals(boards.scores.status(1)));
        putStatus = 200;
        boards.scores.finish(1, true, 1, 62000, "FC", new int[]{62000});
        await(() -> "TIME SUBMITTED".equals(boards.scores.status(1)));
        assertEquals(62000, best);
        assertEquals(2, scores.size());
    }

    @Test public void aDifferentServerCannotReceiveTheGuestOrPendingRuns() {
        boards.scores.setName("Apex");
        boards.scores.pause();
        boards.scores.finish(1, true, 1, 61000, "FC", new int[]{61000});
        boards.dispose();
        boards = new GlobalTimes("https://other.invalid", storage(), this::request);
        assertTrue(boards.scores.name.isEmpty());
        assertNull(boards.scores.status(1));
        boards.dispose();
        boards = new GlobalTimes("", storage(), this::request);
        assertFalse(boards.scores.enabled);
        boards.scores.finish(1, true, 1, 56000, "FC", new int[]{56000});
        assertTrue(requests.isEmpty());
    }

    @Test public void aFinishWaitsForAChosenNameEvenAcrossRestarts() throws Exception {
        boards.scores.finish(1, false, 1, 72000, "FC", new int[]{72000});
        for (String invalid : List.of("", "X", "_A", "A!", "A🚗B", "A".repeat(21)))
            boards.scores.setName(invalid);
        assertTrue(boards.scores.awaitingName());
        boards.dispose();
        boards = open();
        assertTrue(boards.scores.awaitingName());
        assertTrue(requests.isEmpty());
        boards.scores.setName("Blue Racer_1-2");
        await(() -> best == 72000);
        assertEquals("Blue Racer_1-2", publicName);
        assertEquals(List.of("POST /v1/players public", "PUT /v1/boards/1 guest"), requests);
    }

    @Test public void versionFiveGuestRenamesWithoutLosingScoresOrWaitingForCacheExpiry() throws Exception {
        boards.dispose();
        data.put(origin + "/id", "guest1");
        data.put(origin + "/name", "RACER ABC123");
        data.put(origin + "/token", "a".repeat(64));
        data.put(origin + "/best1", 70000);
        publicName = "RACER ABC123";
        best = 70000;
        boards = open();
        GlobalTimes.Slot slot = boards.open(1, 0);
        await(() -> slot.page != null);
        assertEquals(publicName, slot.page.names[0]);
        boards.scores.setName("Night Drift");
        await(() -> "Night Drift".equals(slot.page.names[0]));
        assertEquals("guest1", slot.page.ids[0]);
        assertEquals(70000, slot.page.times[0]);
        assertFalse(boards.scores.renamePending());
        boards.scores.finish(1, true, 1, 73000, "FC", new int[]{73000});
        assertEquals("BEST UNCHANGED", boards.scores.status(1));
        assertEquals(List.of("GET /v1/boards/1?page=1 public", "PUT /v1/me guest",
                "GET /v1/boards/1?page=1 public"), requests);
    }

    @Test public void offlineRenameRetriesOnLaunchWithoutAnotherRace() throws Exception {
        boards.scores.setName("First");
        boards.scores.finish(1, true, 1, 68000, "FC", new int[]{68000});
        await(() -> "TIME SUBMITTED".equals(boards.scores.status(1)));
        putStatus = 503;
        boards.scores.setName("Second");
        await(() -> requests.contains("PUT /v1/me guest"));
        boards.dispose();
        putStatus = 200;
        boards = open();
        await(() -> !boards.scores.renamePending());
        assertEquals("Second", publicName);
        assertEquals(1, scores.size());
    }
}
