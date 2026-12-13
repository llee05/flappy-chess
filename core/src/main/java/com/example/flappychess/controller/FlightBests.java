package com.example.flappychess.controller;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;
import com.github.bhlangonijr.chesslib.Side;
import java.util.HashMap;
import java.util.Map;

/** Device-local records using the same libGDX preferences as the sound setting. */
final class FlightBests {
    private final Preferences preferences;
    private final Map<String, Long> memory = new HashMap<>();

    static FlightBests local() {
        Preferences preferences = null;
        try {
            if (Gdx.app != null) preferences = Gdx.app.getPreferences("flappy-chess-settings");
        } catch (RuntimeException unavailable) { /* Records remain available for this visit. */ }
        return new FlightBests(preferences);
    }

    FlightBests(Preferences preferences) { this.preferences = preferences; }

    long get(FlightSchool.Drill drill, Side side) {
        String key = key(drill, side);
        if (memory.containsKey(key)) return memory.get(key);
        long best = -1;
        try {
            if (preferences != null) best = preferences.getLong(key, -1);
        } catch (RuntimeException unavailable) { /* Storage is optional. */ }
        best = Math.max(-1, best);
        memory.put(key, best);
        return best;
    }

    boolean record(FlightSchool.Drill drill, Side side, long millis) {
        long best = get(drill, side);
        if (millis < 0 || best >= 0 && best <= millis) return false;
        String key = key(drill, side);
        memory.put(key, millis);
        try {
            if (preferences != null) preferences.putLong(key, millis).flush();
        } catch (RuntimeException unavailable) { /* Keep the in-memory best when saving fails. */ }
        return true;
    }

    private String key(FlightSchool.Drill drill, Side side) {
        return "flight-school.v1." + drill.name() + "." + side.name() + ".millis";
    }
}
