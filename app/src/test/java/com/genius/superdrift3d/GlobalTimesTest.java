package com.genius.superdrift3d;

import org.junit.Test;
import static org.junit.Assert.*;

public class GlobalTimesTest {
    private static final String PAGE = "{\"track\":1,\"page\":2,\"hasNext\":false,\"entries\":[" +
            "{\"rank\":11,\"playerId\":\"x\",\"name\":\"Apex 7\",\"timeMs\":73412,\"car\":\"FC\",\"mode\":\"arcade\"}]}";

    @Test public void readsPublicBoardWithOneBasedRanksAndUnfilledRows() {
        GlobalTimes.Page p = GlobalTimes.parse(PAGE, 1, 2);
        assertEquals("Apex 7", p.names[0]);
        assertEquals("FC", p.cars[0]);
        assertEquals(73412, p.times[0]);
        assertEquals(0, p.times[1]);
        assertFalse(p.hasNext);
    }

    @Test public void aBadResponseMustNotReplaceLastGoodPage() {
        assertNull(GlobalTimes.parse(PAGE, 0, 2));
        assertNull(GlobalTimes.parse(PAGE, 1, 1));
        for (String bad : new String[]{"", "bad gateway", "{}", PAGE.replace("false", "true"),
                PAGE.replace("11,", "12,"), PAGE.replace("73412", "-2"), PAGE.replace("73412", "1.5"),
                PAGE.replace("Apex 7", "Apex\u00e9"), PAGE.replace("FC", "unknown")}) {
            assertNull(bad, GlobalTimes.parse(bad, 1, 2));
        }
    }

    @Test public void successfulEmptyBoardCanClearOldScores() {
        GlobalTimes.Page p = GlobalTimes.parse("{\"track\":2,\"page\":1,\"hasNext\":false,\"entries\":[]}", 2, 1);
        assertEquals(0, p.times[0]);
        assertFalse(p.hasNext);
    }
}