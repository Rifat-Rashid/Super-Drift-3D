package com.genius.superdrift3d;

/** Select display callbacks without sleeping the UI or render thread. */
final class FramePacer {
    private long next;

    void reset() { next=0; }

    boolean due(long now,int fps) {
        long period=1_000_000_000L/fps;
        if (next==0 || now-next>=period) next=now;
        if (now+500_000L<next) return false;
        next+=period;
        return true;
    }
}
