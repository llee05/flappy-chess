package com.example.flappychess.controller;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;

/** Where the device-local progress record lives. Implementations may throw when storage is unavailable. */
public interface ProgressStorage {
    /** Desktop Preferences key that holds the schema-1 progress JSON. */
    String PREFERENCES_KEY = "progress.v1";

    /** Returns the stored record, or {@code null} when none has been saved. */
    String load();
    void save(String record);

    /** Lets a platform launcher, such as the browser, replace the default storage before play starts. */
    static void install(ProgressStorage storage) { Installed.storage = storage; }

    /** The installed storage, or the shared libGDX preferences, or memory when neither is available. */
    static ProgressStorage local() {
        if (Installed.storage != null) return Installed.storage;
        try {
            if (Gdx.app != null) return preferences(Gdx.app.getPreferences("flappy-chess-settings"));
        } catch (RuntimeException unavailable) { /* Progress remains available for this visit. */ }
        return memory();
    }

    static ProgressStorage preferences(Preferences preferences) {
        return new ProgressStorage() {
            @Override public String load() {
                return preferences.contains(PREFERENCES_KEY) ? preferences.getString(PREFERENCES_KEY) : null;
            }
            @Override public void save(String record) { preferences.putString(PREFERENCES_KEY, record).flush(); }
        };
    }

    static ProgressStorage memory() {
        return new ProgressStorage() {
            private String record;
            @Override public String load() { return record; }
            @Override public void save(String record) { this.record = record; }
        };
    }

    final class Installed {
        private static ProgressStorage storage;
        private Installed() { }
    }
}
