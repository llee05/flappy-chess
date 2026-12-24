package com.example.flappychess.controller;

import com.badlogic.gdx.Input.Keys;
import com.example.flappychess.model.ChessGameModel;
import com.example.flappychess.model.MatchSettings;
import com.github.bhlangonijr.chesslib.Side;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MatchSeriesTest {
    @Test void resultsCountOnceAndLayoutsFollowPlayersAcrossSwaps() {
        AtomicLong time = new AtomicLong();
        LocalMatch match = new LocalMatch(() -> new GameSession(new ChessGameModel(), new MatchSettings(1000, 0), time::get));
        time.set(1_000_000_000L);
        match.update(0);
        match.update(0);
        assertEquals(2, match.getSession().getSeries().secondHalfPoints());
        match.nextRound(true);
        assertEquals(2, match.getSession().getSeries().round());
        assertFalse(match.getSession().getSeries().firstWhite());
        match.keyDown(Keys.SPACE);
        assertTrue(match.getSession().getBlack().getVelocityY() > 0);
        assertEquals(0, match.getSession().getWhite().getVelocityY());
        match.keyDown(Keys.D);
        match.releaseInput();
        match.update(0.2f);
        assertEquals(0, match.getSession().getBlack().getVelocityX());
        time.set(2_000_000_000L);
        match.update(0);
        assertEquals(2, match.getSession().getSeries().firstHalfPoints());
        match.nextRound(false);
        assertFalse(match.getSession().getSeries().firstWhite());
        assertEquals("P1 1-1 P2", match.getSession().getSeries().score());
        assertTrue(new GameRecord(match.getSession()).pgn().contains("[White \"Player 2\"]"));
    }

    @Test void drawsGiveEachPlayerHalfAPoint() {
        ChessGameModel model = new ChessGameModel();
        model.restorePosition("k7/4P3/8/8/8/8/8/4K3 w - - 0 1");
        GameSession game = new GameSession(model, MatchSettings.UNTIMED, () -> 0);
        game.getWhite().setY(125);
        game.command(Side.WHITE, GameAction.CARRY, true);
        game.command(Side.WHITE, GameAction.CARRY, false);
        game.getWhite().setY(25);
        game.command(Side.WHITE, GameAction.CARRY, true);
        game.command(Side.WHITE, GameAction.KNIGHT, true);
        assertEquals("Draw", game.getResult());
        MatchSeries series = new MatchSeries(MatchSeries.Players.LOCAL);
        series.observe(game);
        series.observe(game);
        assertEquals("P1 0.5-0.5 P2", series.state().score());
    }

    @Test void timeoutAgainstLoneKingAwardsHalfPointToEachPlayerInSeries() {
        AtomicLong time = new AtomicLong();
        LocalMatch match = new LocalMatch(() -> {
            ChessGameModel model = new ChessGameModel();
            model.restorePosition("7k/8/8/8/8/8/R7/K7 w - - 0 1");
            return new GameSession(model, new MatchSettings(1000, 0), time::get);
        });
        time.set(1_100_000_000L);
        match.update(0);
        assertEquals("Draw", match.getSession().getResult());
        assertEquals(1, match.getSession().getSeries().firstHalfPoints());
        assertEquals(1, match.getSession().getSeries().secondHalfPoints());
        assertEquals("P1 0.5-0.5 P2", match.getSession().getSeries().score());
        match.nextRound(true);
        assertEquals(2, match.getSession().getSeries().round());
        assertFalse(match.getSession().getSeries().firstWhite());
        assertEquals(1, match.getSession().getSeries().firstHalfPoints());
        assertEquals(1, match.getSession().getSeries().secondHalfPoints());
    }

    @Test void postgameScoresFollowPlayersAndCountFullMoves() {
        AtomicLong time = new AtomicLong();
        LocalMatch match = new LocalMatch(() -> new GameSession(new ChessGameModel(), new MatchSettings(1000, 0), time::get));
        GameSession game = match.getSession();
        assertNull(Postgame.of(game), "A round in progress has no post-game screen");
        game.getWhite().setY(625);
        game.command(Side.WHITE, GameAction.CARRY, true);
        game.command(Side.WHITE, GameAction.CARRY, false);
        game.getWhite().setY(425);
        game.command(Side.WHITE, GameAction.CARRY, true);
        game.command(Side.WHITE, GameAction.CARRY, false);
        time.set(1_000_000_000L);
        match.update(0);
        Postgame result = Postgame.of(match.getSession());
        assertEquals("White wins", result.result());
        assertEquals("Black ran out of time", result.reason());
        assertEquals(1, result.moves(), "One ply is the first move");
        assertEquals("P1 1-0 P2", result.score());
        assertEquals("ROUND 1 COMPLETE", result.heading());
        assertEquals("MOVES 1", result.movesLabel());
        assertEquals("SCORE P1 1-0 P2", result.scoreLabel());
        assertEquals("P1 1-0 P2", result.shareScore());
        assertEquals("Moves 1 · Score P1 1-0 P2", result.line());
        assertFalse(result.online());
        assertFalse(result.waiting(), "Local rematches start at once");

        match.nextRound(true);
        time.set(2_000_000_000L);
        match.update(0);
        // Player 1 is Black after the swap and flags first; the point still goes to the same player.
        Postgame swapped = Postgame.of(match.getSession());
        assertEquals("Black wins", swapped.result());
        assertEquals("P1 2-0 P2", swapped.score());
        assertEquals("ROUND 2 COMPLETE", swapped.heading());
        assertEquals(0, swapped.moves());
        assertEquals(4, match.getSession().getSeries().halfPointsFor(true));
        assertEquals(0, match.getSession().getSeries().halfPointsFor(false));
    }

    @Test void soloPostgameNamesTheComputer() {
        MatchSeries series = new MatchSeries(MatchSeries.Players.SOLO, false);
        AtomicLong time = new AtomicLong();
        GameSession game = new GameSession(new ChessGameModel(), new MatchSettings(1000, 0), time::get);
        series.observe(game);
        time.set(1_000_000_000L);
        game.update(0);
        series.observe(game);
        // The human plays Black here, so White's timeout is the human's point.
        assertEquals("YOU 1-0 AI", Postgame.of(game).score());
        assertEquals("me 1-0 computer", Postgame.of(game).shareScore(), "Shared text names the sharer");
        assertEquals(MatchSeries.Players.SOLO, Postgame.of(game).players());
    }
}
