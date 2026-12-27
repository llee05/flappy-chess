package com.example.flappychess.controller;

import com.badlogic.gdx.Input.Keys;
import com.example.flappychess.model.*;
import com.github.bhlangonijr.chesslib.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DashSessionTest {
    private void press(GameSession game, int key) { game.keyDown(key); game.keyUp(key); }
    @Test void eachPieceGetsItsOwnWeightAndLocalLayoutsFollowSwaps() {
        String[] pieces = {"P", "N", "B", "R", "Q", "K"};
        Birb.Weight[] weights = {Birb.Weight.PAWN, Birb.Weight.KNIGHT, Birb.Weight.BISHOP,
                Birb.Weight.ROOK, Birb.Weight.QUEEN, Birb.Weight.KING};
        for (int i = 0; i < pieces.length; i++) {
            ChessGameModel model = new ChessGameModel();
            model.restorePosition("k7/8/8/8/8/8/4" + pieces[i] + "3/" + (i == 5 ? "8" : "K7") + " w - - 0 1");
            GameSession game = new GameSession(model, MatchSettings.UNTIMED, () -> 0);
            press(game, Keys.E);
            assertEquals(weights[i], game.getWhite().getWeight());
            press(game, Keys.E);
            assertEquals(Birb.Weight.NONE, game.getWhite().getWeight());
        }
        LocalMatch local = new LocalMatch(MatchSettings.UNTIMED);
        local.keyDown(Keys.S); local.keyDown(Keys.DOWN);
        assertTrue(local.getSession().getWhite().isDashing());
        assertTrue(local.getSession().getBlack().isDashing());
        LocalMatch solo = new LocalMatch(MatchSettings.UNTIMED,
                new SoloSettings(Side.BLACK, SoloSettings.ChessLevel.PIGEON, SoloSettings.Level.MEDIUM));
        solo.keyDown(Keys.S);
        assertTrue(solo.getSession().getBlack().isDashing());
        assertFalse(solo.getSession().getWhite().isDashing());
    }

    @Test void dashAndWeightRemainIndependentOfRenderRate() {
        GameSession fast = new GameSession(MatchSettings.UNTIMED), slow = new GameSession(MatchSettings.UNTIMED);
        for (GameSession game : new GameSession[] {fast, slow}) {
            press(game, Keys.E); game.keyDown(Keys.D); press(game, Keys.S); press(game, Keys.SPACE);
        }
        for (int i = 0; i < 60; i++) fast.update(1f / 60);
        for (int i = 0; i < 10; i++) slow.update(.1f);
        assertEquals(fast.getWhite().snapshot(), slow.getWhite().snapshot());
    }

    @Test void gameOverBlocksDashAndRematchResetsFlightState() {
        java.util.concurrent.atomic.AtomicLong now = new java.util.concurrent.atomic.AtomicLong();
        LocalMatch match = new LocalMatch(() -> new GameSession(new ChessGameModel(), java.time.Duration.ofMillis(10), now::get));
        match.keyDown(Keys.E); match.keyUp(Keys.E);
        match.keyDown(Keys.S); match.keyUp(Keys.S);
        now.set(20_000_000L); match.update(0);
        assertTrue(match.getSession().isGameOver());
        match.keyDown(Keys.DOWN);
        assertFalse(match.getSession().getBlack().isDashing());
        match.nextRound(true);
        assertEquals(Birb.Weight.NONE, match.getSession().getWhite().getWeight());
        assertEquals(0, match.getSession().getWhite().getDashCooldown());
        match.keyDown(Keys.S);
        assertTrue(match.getSession().getBlack().isDashing());
    }

    @Test void layoutsEdgeTriggerAndBothTurnsUseDash() {
        GameSession game = new GameSession(MatchSettings.UNTIMED);
        game.keyDown(Keys.D); game.keyDown(Keys.S); game.keyDown(Keys.DOWN);
        assertTrue(game.getWhite().isDashing()); assertTrue(game.getBlack().isDashing());
        game.update(1f / 60);
        assertEquals(7.2, game.getWhite().getVelocityX(), 1e-8);
        for (int i = 0; i < 110; i++) game.update(1f / 60);
        game.keyDown(Keys.S);
        assertFalse(game.getWhite().isDashing());
        game.keyUp(Keys.S); game.keyDown(Keys.S);
        assertTrue(game.getWhite().isDashing());
        assertEquals(GameAction.DASH, GameAction.forKey(Keys.DOWN));
    }
    @Test void carriedWeightClearsOnCancelDeliveryAndPromotion() {
        GameSession game = new GameSession(MatchSettings.UNTIMED);
        press(game, Keys.E);
        assertEquals(Birb.Weight.PAWN, game.getWhite().getWeight());
        press(game, Keys.E);
        assertEquals(Birb.Weight.NONE, game.getWhite().getWeight());
        press(game, Keys.E); game.getWhite().setY(425); press(game, Keys.E);
        assertEquals(Birb.Weight.NONE, game.getWhite().getWeight());
        ChessGameModel model = new ChessGameModel();
        model.restorePosition("k7/4P3/8/8/8/8/8/4K3 w - - 0 1");
        GameSession promotion = new GameSession(model, MatchSettings.UNTIMED, () -> 0);
        promotion.getWhite().setY(125); press(promotion, Keys.E);
        promotion.getWhite().setY(25); press(promotion, Keys.E);
        assertTrue(promotion.getChess().hasPendingPromotion());
        assertEquals(Birb.Weight.NONE, promotion.getWhite().getWeight());
        press(promotion, Keys.S); press(promotion, Keys.DOWN);
        assertFalse(promotion.getWhite().isDashing()); assertFalse(promotion.getBlack().isDashing());
    }
    @Test void dashRamHitsHarderEndsDashAndDropsWeightWithoutChangingChess() {
        double[] knockback = new double[2];
        for (int dash = 0; dash < 2; dash++) {
            GameSession game = new GameSession(MatchSettings.UNTIMED);
            press(game, Keys.E);
            game.getWhite().reconcile(game.getWhite().snapshot().at(425, 425), 1);
            game.getBlack().restore(new Birb.Motion(480, 425, -3.6, 0));
            game.keyDown(Keys.LEFT);
            if (dash == 1) press(game, Keys.DOWN);
            for (int i = 0; game.getLastBump() == null && i < 10; i++) game.update(1f / 60);
            assertNotNull(game.getLastBump());
            knockback[dash] = Math.abs(game.getWhite().getVelocityX());
            assertFalse(game.getBlack().isDashing());
            assertEquals(Birb.Weight.NONE, game.getWhite().getWeight());
            assertNull(game.getCarrier()); assertTrue(game.getHistory().isEmpty());
            assertEquals(Piece.WHITE_PAWN, game.getBoardView().getBoard().getPiece(Square.E2));
        }
        assertTrue(knockback[1] > knockback[0]);
    }
    @Test void fastGrazingDashCannotTunnelThroughACorner() {
        GameSession game = new GameSession(MatchSettings.UNTIMED);
        game.getWhite().restore(new Birb.Motion(300, 300, 0, 4.2));
        game.getBlack().restore(new Birb.Motion(356, 254, 0, 0));
        game.keyDown(Keys.D); press(game, Keys.S);
        game.update(1f / 60);
        assertNotNull(game.getLastBump());
    }

    private GameSession glancingApproach(double defenderX) {
        GameSession game = new GameSession(MatchSettings.UNTIMED);
        press(game, Keys.E);
        var white = game.getWhite();
        white.reconcile(white.snapshot().at(300, 300), 1);
        white.setVelocityX(1.7);
        game.getBlack().restore(new Birb.Motion(defenderX, 345, 0, 0));
        game.keyDown(Keys.D);
        press(game, Keys.SPACE);
        return game;
    }

    @Test void glancingEntryDropsCargoEvenWhenCentersAreMovingFartherApart() {
        GameSession game = glancingApproach(351);
        // One pixel of air between the side faces. The loaded bird enters
        // through the left face while climbing past the defender's top corner.
        game.update(1f / 60);
        assertNotNull(game.getLastBump());
        assertEquals(Square.E2, game.getDropReturn().origin());
        assertNull(game.getCarrier());
        assertTrue(game.getHistory().isEmpty());
    }

    @Test void clearingTheCornerKeepsCargo() {
        GameSession game = glancingApproach(354);
        for (int i = 0; i < 5; i++) game.update(1f / 60);
        assertNull(game.getLastBump());
        assertNull(game.getDropReturn());
        assertEquals(Side.WHITE, game.getCarrier());
        assertEquals(Birb.Weight.PAWN, game.getWhite().getWeight());
    }
}
