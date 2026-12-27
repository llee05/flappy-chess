package com.example.flappychess.controller;

import com.badlogic.gdx.Input.Keys;
import com.example.flappychess.model.Birb;
import com.example.flappychess.model.MatchSettings;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import java.util.Locale;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Fixed input sweeps for before/after comparisons. Counts describe windows, not player success rates. */
class FlightMeasurementsTest {
    private static void step(GameSession game, int count) {
        for (int i = 0; i < count; i++) game.update(1f / 60);
    }

    private static void tap(GameSession game, int key) {
        game.keyDown(key);
        game.keyUp(key);
    }

    @Test void openingPawnPickupAndSingleFlapDeliveryWindows() {
        int pawn = 0, king = 0, delivered = 0, cancelled = 0, retained = 0;
        for (int tick = 0; tick <= 60; tick++) {
            GameSession game = new GameSession(MatchSettings.UNTIMED);
            step(game, tick);
            tap(game, Keys.E);
            assertEquals(Side.WHITE, game.getCarrier());
            switch (game.getBoardView().getHiddenPieceSquare()) {
                case E2 -> pawn++;
                case E1 -> king++;
                default -> fail("Unsteered pickup left the starting file");
            }
        }
        for (int tick = 0; tick <= 90; tick++) {
            GameSession game = new GameSession(MatchSettings.UNTIMED);
            tap(game, Keys.E);
            tap(game, Keys.SPACE);
            step(game, tick);
            tap(game, Keys.E);
            if (!game.getHistory().isEmpty()) {
                assertEquals(1, game.getHistory().size());
                assertEquals("e2e3", game.getHistory().get(0).coordinate());
                assertNull(game.getCarrier());
                delivered++;
            } else if (game.getCarrier() == null) {
                assertEquals(Square.NONE, game.getBoardView().getHiddenPieceSquare());
                cancelled++;
            } else {
                assertEquals(Square.E2, game.getBoardView().getHiddenPieceSquare());
                retained++;
            }
        }
        assertTrue(pawn > 0 && delivered > 0 && cancelled > 0);
        System.out.printf("flight pickup e2=%d e1=%d; drop e3=%d cancel=%d retained=%d%n",
                pawn, king, delivered, cancelled, retained);
    }

    @Test void twoFileApproachWithEarlyAndLateReleases() {
        // Start at e1 after landing. At 60 Hz the original flight passes x=650 near step 60.
        // Use fixed press lengths even when tuning changes. Run to rest before selecting.
        for (int release : new int[] {42, 60}) {
            int hits = 0;
            double error = 0;
            for (int offset = -6; offset <= 6; offset++) {
                GameSession game = new GameSession(MatchSettings.UNTIMED);
                step(game, 60);
                game.keyDown(Keys.D);
                step(game, release + offset);
                game.keyUp(Keys.D);
                step(game, 180);
                assertEquals(0, game.getWhite().getVelocityX(), 1e-6);
                double x = game.getWhite().getX() + 25;
                error += Math.abs(x - 650);
                tap(game, Keys.E);
                boolean knight = game.getBoardView().getHiddenPieceSquare() == Square.G1;
                assertEquals(x >= 600 && x < 700, knight, "The center selects the square");
                if (knight) hits++;
            }
            System.out.printf(Locale.ROOT, "flight release=%d +/-6 g1=%d/13 meanAbsoluteError=%.2fpx%n",
                    release, hits, error / 13);
        }
    }

    @Test void coastAfterCruisingOrDashingWithEachLoad() {
        for (Birb.Weight weight : Birb.Weight.values()) {
            for (boolean dash : new boolean[] {false, true}) {
                Birb bird = new Birb(200, 400, 50, 50);
                bird.setWeight(weight);
                BirbController controls = new BirbController(bird, 800, 800);
                controls.handleKeyPressed(Keys.D);
                for (int i = 0; i < 30; i++) controls.update();
                if (dash) {
                    controls.handleKeyPressed(Keys.S);
                    for (int i = 0; i < Birb.DASH_STEPS; i++) controls.update();
                    controls.handleKeyReleased(Keys.S);
                }
                controls.handleKeyReleased(Keys.D);
                double start = bird.getX();
                for (int i = 0; i < 180; i++) controls.update();
                assertEquals(0, bird.getVelocityX(), 1e-6);
                assertTrue(bird.getX() < 750, "A wall would truncate the measurement");
                System.out.printf(Locale.ROOT, "flight weight=%s dash=%b coast=%.2fpx%n",
                        weight, dash, bird.getX() - start);
            }
        }
    }

    @Test void headOnImpactDropsCargoOnceAndReleasesStun() {
        GameSession game = new GameSession(MatchSettings.UNTIMED);
        tap(game, Keys.E);
        for (int tick = 0; tick < 120 && game.getLastBump() == null; tick++) {
            if (tick % 18 == 0) {
                tap(game, Keys.SPACE);
                tap(game, Keys.UP);
            }
            step(game, 1);
        }
        assertNotNull(game.getLastBump());
        assertTrue(game.getLastBump().dropped());
        assertNull(game.getCarrier());
        assertEquals(Square.E2, game.getDropReturn().origin());
        int freeze = game.getHitStopSteps(), recovery = 0;
        while ((game.isInHitStop() || game.getWhite().isStunned()) && recovery < 120) {
            step(game, 1);
            recovery++;
        }
        assertFalse(game.isInHitStop() || game.getWhite().isStunned());
        assertEquals(1, game.getFeedback().events().stream()
                .filter(event -> event.kind() == GameFeedback.Kind.BUMP_DROP).count());
        assertTrue(game.getHistory().isEmpty());
        tap(game, Keys.SPACE);
        assertTrue(game.getWhite().getVelocityY() < 0);
        System.out.printf("flight impact freeze=%d recoveryIncludingFreeze=%d steps%n", freeze, recovery);
    }
}
