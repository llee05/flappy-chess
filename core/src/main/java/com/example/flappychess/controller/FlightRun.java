package com.example.flappychess.controller;

import java.util.function.LongSupplier;

/** Optional elapsed-time scoring; never drives simulation or chess clocks. */
final class FlightRun {
    private final LongSupplier time;
    private final long started;
    private long stoppedMillis = -1;
    private int cleanDeliveries, missedDrops, avoidableBumps;
    private boolean dirtyDelivery;

    FlightRun(LongSupplier time) {
        this.time = time;
        started = time.getAsLong();
    }

    void miss() { missedDrops++; dirtyDelivery = true; }
    void bump() { avoidableBumps++; dirtyDelivery = true; }
    void deliver() {
        if (!dirtyDelivery) cleanDeliveries++;
        dirtyDelivery = false;
    }
    void stop() { if (stoppedMillis < 0) stoppedMillis = elapsedMillis(); }
    long elapsedMillis() {
        return stoppedMillis >= 0 ? stoppedMillis : Math.max(0, (time.getAsLong() - started) / 1_000_000);
    }
    int cleanDeliveries() { return cleanDeliveries; }
    int missedDrops() { return missedDrops; }
    int avoidableBumps() { return avoidableBumps; }
}
