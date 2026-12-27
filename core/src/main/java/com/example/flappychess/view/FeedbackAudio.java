package com.example.flappychess.view;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.audio.Sound;
import com.badlogic.gdx.utils.Disposable;
import com.example.flappychess.controller.GameFeedback.Kind;
import java.util.EnumMap;

/** Optional, quiet effects. Audio availability never determines whether a game can run. */
final class FeedbackAudio implements Disposable {
    private final EnumMap<Kind, Sound> sounds = new EnumMap<>(Kind.class);
    private Preferences preferences;
    private boolean enabled = true;

    FeedbackAudio() {
        try {
            preferences = Gdx.app.getPreferences("flappy-chess-settings");
            enabled = preferences.getBoolean("sound", true);
        } catch (RuntimeException unavailable) {
            Gdx.app.log("Audio", "Sound preference storage is unavailable.");
        }
        if (Gdx.audio == null || Gdx.files == null) return;
        load(Kind.FLAP, "flap");
        load(Kind.DASH, "dash");
        load(Kind.PICKUP, "pickup");
        load(Kind.DROP, "drop");
        load(Kind.CAPTURE, "capture");
        load(Kind.ILLEGAL_DROP, "invalid");
        load(Kind.CHECK, "check");
        load(Kind.LOW_TIME, "low-time");
        load(Kind.BUMP, "bump");
        load(Kind.BUMP_DROP, "bump-drop");
    }

    private void load(Kind kind, String name) {
        try {
            sounds.put(kind, Gdx.audio.newSound(Gdx.files.internal("sounds/" + name + ".wav")));
        } catch (RuntimeException unavailable) {
            Gdx.app.log("Audio", "Could not load sound: " + name, unavailable);
        }
    }

    void play(Kind kind) {
        if (!enabled) return;
        Kind sample = kind == Kind.CANCEL ? Kind.DROP : kind == Kind.NO_PIECE ? Kind.ILLEGAL_DROP : kind;
        Sound sound = sounds.get(sample);
        if (sound != null) {
            float volume = (kind == Kind.FLAP || kind == Kind.DASH) ? 0.14f
                    : kind == Kind.BUMP_DROP ? 0.52f
                    : kind == Kind.BUMP ? 0.38f
                    : 0.35f;
            try {
                sound.play(volume);
            } catch (RuntimeException unavailable) {
                sounds.remove(sample);
                sound.dispose();
                Gdx.app.log("Audio", "Could not play sound: " + sample, unavailable);
            }
        }
    }

    void toggle() {
        setEnabled(!enabled);
    }

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) for (Sound sound : sounds.values()) sound.stop();
        if (preferences != null) {
            try { preferences.putBoolean("sound", enabled).flush(); }
            catch (RuntimeException unavailable) { Gdx.app.log("Audio", "The sound preference could not be saved."); }
        }
    }

    boolean isEnabled() { return enabled; }

    @Override public void dispose() {
        for (Sound sound : sounds.values()) sound.dispose();
        sounds.clear();
    }
}
