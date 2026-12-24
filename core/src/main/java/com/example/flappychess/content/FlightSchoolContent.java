package com.example.flappychess.content;

/** Shared instruction catalog for the native HUD, accessible summary, and touch UI. */
public final class FlightSchoolContent {
    private final GameContent text = new GameContent("flight-school");

    public String get(String key) {
        if (!text.has(key)) throw new IllegalArgumentException("Missing Flight School content: " + key);
        return text.get(key);
    }
}
