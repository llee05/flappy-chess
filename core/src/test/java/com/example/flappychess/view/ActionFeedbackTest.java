package com.example.flappychess.view;

import com.badlogic.gdx.Input.Keys;
import com.example.flappychess.controller.GameSession;
import com.example.flappychess.model.Birb;
import com.example.flappychess.model.MatchSettings;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ActionFeedbackTest {
    private static void triggerCarryingBump(GameSession game, double whiteVx, double blackVx) {
        game.keyDown(Keys.E);
        game.keyUp(Keys.E);
        game.getWhite().restore(new Birb.Motion(425, 425, whiteVx, 0));
        game.getBlack().restore(new Birb.Motion(455, 425, blackVx, 0));
        game.update(1f / 60);
    }

    private static void triggerEmptyBump(GameSession game, double whiteVx, double blackVx) {
        game.getWhite().restore(new Birb.Motion(425, 425, whiteVx, 0));
        game.getBlack().restore(new Birb.Motion(455, 425, blackVx, 0));
        game.update(1f / 60);
    }

    @Test void reducedMotionDashStillPlaysSoundOnceAndRespectsMute() {
        var previousApp = com.badlogic.gdx.Gdx.app;
        var previousAudio = com.badlogic.gdx.Gdx.audio;
        var previousFiles = com.badlogic.gdx.Gdx.files;
        var volumes = new java.util.ArrayList<Float>();
        var dash = proxy(com.badlogic.gdx.audio.Sound.class, (object, method, args) -> {
            if (method.getName().equals("play")) volumes.add((Float) args[0]);
            return method.getReturnType() == long.class ? 0L : null;
        });
        var silent = proxy(com.badlogic.gdx.audio.Sound.class, (object, method, args) ->
                method.getReturnType() == long.class ? 0L : null);
        var preferences = proxy(com.badlogic.gdx.Preferences.class, (object, method, args) ->
                method.getName().equals("getBoolean") ? true : null);
        try {
            com.badlogic.gdx.Gdx.app = proxy(com.badlogic.gdx.Application.class, (object, method, args) ->
                    method.getName().equals("getPreferences") ? preferences : null);
            com.badlogic.gdx.Gdx.files = proxy(com.badlogic.gdx.Files.class, (object, method, args) ->
                    new com.badlogic.gdx.files.FileHandle((String) args[0]));
            com.badlogic.gdx.Gdx.audio = proxy(com.badlogic.gdx.Audio.class, (object, method, args) ->
                    ((com.badlogic.gdx.files.FileHandle) args[0]).name().equals("dash.wav") ? dash : silent);
            ActionFeedback feedback = new ActionFeedback();
            try {
                feedback.setReducedMotion(true);
                GameSession game = new GameSession(MatchSettings.UNTIMED);
                game.keyDown(Keys.S);
                feedback.update(game, 0);
                assertEquals(java.util.List.of(0.14f), volumes, "Reduced motion must preserve the quiet dash sound");
                feedback.update(game, 0);
                assertEquals(1, volumes.size(), "The same event must not replay");
                feedback.setSoundEnabled(false);
                GameSession muted = new GameSession(MatchSettings.UNTIMED);
                muted.keyDown(Keys.S);
                feedback.update(muted, 0);
                assertEquals(1, volumes.size(), "Reduced motion must still respect device-local mute");
            } finally { feedback.dispose(); }
        } finally {
            com.badlogic.gdx.Gdx.app = previousApp;
            com.badlogic.gdx.Gdx.audio = previousAudio;
            com.badlogic.gdx.Gdx.files = previousFiles;
        }
    }

    @Test void repeatedReplicaPickupsExpireAndReducedMotionKeepsTheMessageWithoutTheBob() {
        GameSession host = new GameSession(MatchSettings.UNTIMED);
        GameSession replica = new GameSession(MatchSettings.UNTIMED);
        host.keyDown(Keys.E);
        var snapshot = host.snapshot();
        replica.restoreReplica(snapshot);
        ActionFeedback feedback = new ActionFeedback(null);
        feedback.update(replica, 0);
        assertTrue(feedback.pickupOffset(Side.WHITE) < 0);
        String pickup = feedback.message();
        assertFalse(pickup.isEmpty());
        feedback.setReducedMotion(true);
        assertEquals(0, feedback.pickupOffset(Side.WHITE));
        assertEquals(pickup, feedback.message());
        feedback.setReducedMotion(false);
        replica.restoreReplica(snapshot);
        feedback.update(replica, 0.25f);
        assertEquals(0, feedback.pickupOffset(Side.WHITE));
        assertEquals(pickup, feedback.message());
        replica.restoreReplica(snapshot);
        feedback.update(replica, 2f);
        assertEquals("", feedback.message());
    }

    @Test void missingAndFailedSamplesLeaveOtherNumberedSoundsUsable() {
        var previousApp = com.badlogic.gdx.Gdx.app;
        var previousAudio = com.badlogic.gdx.Gdx.audio;
        var previousFiles = com.badlogic.gdx.Gdx.files;
        var played = new java.util.ArrayList<String>();
        var disposed = new java.util.ArrayList<String>();
        try {
            com.badlogic.gdx.Gdx.app = proxy(com.badlogic.gdx.Application.class, (o, method, args) -> null);
            com.badlogic.gdx.Gdx.files = proxy(com.badlogic.gdx.Files.class, (o, method, args) ->
                    new com.badlogic.gdx.files.FileHandle((String) args[0]));
            com.badlogic.gdx.Gdx.audio = proxy(com.badlogic.gdx.Audio.class, (o, method, args) -> {
                String name = ((com.badlogic.gdx.files.FileHandle) args[0]).name();
                if (name.equals("dash.wav")) throw new IllegalStateException("Unavailable sample");
                return proxy(com.badlogic.gdx.audio.Sound.class, (sound, call, values) -> {
                    if (call.getName().equals("play")) {
                        played.add(name);
                        if (name.equals("flap.wav")) throw new IllegalStateException("Unavailable playback");
                        return 1L;
                    }
                    if (call.getName().equals("dispose")) disposed.add(name);
                    return null;
                });
            });
            GameSession host = new GameSession(MatchSettings.UNTIMED);
            host.keyDown(Keys.S);
            host.keyDown(Keys.SPACE);
            host.keyDown(Keys.E);
            var snapshot = host.snapshot();
            GameSession peer = new GameSession(MatchSettings.UNTIMED);
            ActionFeedback feedback = new ActionFeedback();
            try {
                for (int i = 0; i < 3; i++) {
                    peer.restoreReplica(snapshot);
                    feedback.update(peer, 0.1f);
                }
                assertEquals(java.util.List.of("flap.wav", "pickup.wav"), played);
                assertEquals(java.util.List.of("flap.wav"), disposed);
                feedback.setSoundEnabled(false);
                host.keyUp(Keys.E);
                host.keyDown(Keys.E);
                peer.restoreReplica(host.snapshot());
                feedback.update(peer, 0);
                assertEquals(2, played.size());
            } finally { feedback.dispose(); }
            assertEquals(9, disposed.size());
            assertEquals(9, new java.util.HashSet<>(disposed).size());
        } finally {
            com.badlogic.gdx.Gdx.app = previousApp;
            com.badlogic.gdx.Gdx.audio = previousAudio;
            com.badlogic.gdx.Gdx.files = previousFiles;
        }
    }

    private static <T> T proxy(Class<T> type, java.lang.reflect.InvocationHandler handler) {
        return type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    @Test void carryingBumpProducesStrongerShakeFlashAndCalloutThanEmptyBump() {
        GameSession carrying = new GameSession(MatchSettings.UNTIMED);
        ActionFeedback carryingFeedback = new ActionFeedback(null);
        triggerCarryingBump(carrying, 0, -3.6);
        carryingFeedback.update(carrying, 0);

        GameSession empty = new GameSession(MatchSettings.UNTIMED);
        ActionFeedback emptyFeedback = new ActionFeedback(null);
        triggerEmptyBump(empty, 0, -3.6);
        emptyFeedback.update(empty, 0);

        assertTrue(carryingFeedback.currentShakeAmplitude() > emptyFeedback.currentShakeAmplitude());
        assertTrue(carryingFeedback.boardFlashAlpha() > 0);
        assertEquals(0, emptyFeedback.boardFlashAlpha(), 1e-6);
        assertEquals("DROPPED!", carryingFeedback.calloutText());
        assertEquals("", emptyFeedback.calloutText());
        assertEquals("Bumped! Piece dropped!", carryingFeedback.message());
        assertEquals("Midair bump!", emptyFeedback.message());

        // Empty bump shake settles before carrying bump shake finishes.
        carryingFeedback.update(carrying, ActionFeedback.EMPTY_SHAKE_DURATION + 0.01f);
        emptyFeedback.update(empty, ActionFeedback.EMPTY_SHAKE_DURATION + 0.01f);
        assertEquals(0, emptyFeedback.currentShakeAmplitude(), 1e-6);
        assertTrue(carryingFeedback.currentShakeAmplitude() > 0);
    }

    @Test void cameraShakeScalesWithImpactSpeed() {
        GameSession slow = new GameSession(MatchSettings.UNTIMED);
        ActionFeedback slowFeedback = new ActionFeedback(null);
        triggerCarryingBump(slow, 0, -1.6);
        slowFeedback.update(slow, 0);

        GameSession fast = new GameSession(MatchSettings.UNTIMED);
        ActionFeedback fastFeedback = new ActionFeedback(null);
        triggerCarryingBump(fast, 3.6, -3.6);
        fastFeedback.update(fast, 0);

        assertTrue(fastFeedback.currentShakeAmplitude() > slowFeedback.currentShakeAmplitude());
    }

    @Test void reducedMotionDisablesShakeAndBoardFlashWhileKeepingCalloutAndMessage() {
        GameSession game = new GameSession(MatchSettings.UNTIMED);
        ActionFeedback feedback = new ActionFeedback(null);
        feedback.setReducedMotion(true);
        triggerCarryingBump(game, 3.6, -3.6);
        feedback.update(game, 0);

        assertEquals(0, feedback.currentShakeAmplitude(), 1e-6);
        assertEquals(0, feedback.shakeX(), 1e-6);
        assertEquals(0, feedback.shakeY(), 1e-6);
        assertEquals(0, feedback.boardFlashAlpha(), 1e-6);
        assertEquals("DROPPED!", feedback.calloutText());
        assertEquals("Bumped! Piece dropped!", feedback.message());
    }

    @Test void droppedPieceLandingBounceOccursAtReturnArrivalAndDoesNotReplay() {
        GameSession game = new GameSession(MatchSettings.UNTIMED);
        ActionFeedback feedback = new ActionFeedback(null);
        triggerCarryingBump(game, 0, -3.6);
        feedback.update(game, 0);

        assertEquals(0, feedback.dropOffset(Square.E2), 1e-6);
        int steps = 0;
        while (game.getDropReturn() != null) {
            assertEquals(0, feedback.dropOffset(Square.E2), 1e-6);
            game.update(1f / 60);
            feedback.update(game, 1f / 60);
            assertTrue(++steps < 60, "Dropped piece did not return within one second");
        }
        assertTrue(feedback.dropOffset(Square.E2) > 0);

        // Once callout and shake expire, repeated updates without new events do not re-trigger them.
        feedback.update(game, 1.0f);
        assertEquals(0, feedback.currentShakeAmplitude(), 1e-6);
        assertEquals("", feedback.calloutText());
        assertEquals(0, feedback.dropOffset(Square.E2), 1e-6);
        feedback.update(game, 0.016f);
        assertEquals(0, feedback.currentShakeAmplitude(), 1e-6);
        assertEquals("", feedback.calloutText());
    }
}
