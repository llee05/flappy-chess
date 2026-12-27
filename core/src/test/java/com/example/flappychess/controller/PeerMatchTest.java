package com.example.flappychess.controller;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.utils.JsonValue;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import com.example.flappychess.model.ChessGameModel;
import com.example.flappychess.model.MatchSettings;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.example.flappychess.controller.PeerProtocol.*;

class PeerMatchTest {
    private static final class Pair {
        final AtomicLong time = new AtomicLong();
        final ArrayDeque<String> toHost = new ArrayDeque<>(), toGuest = new ArrayDeque<>();
        final PeerMatch host, guest;
        Pair() { this(Duration.ofMinutes(5), null); }
        Pair(MatchSettings settings) {
            host = new PeerMatch(true, toGuest::add, time::get, settings);
            guest = new PeerMatch(false, toHost::add, time::get);
            host.open();
            guest.open();
            flush();
        }
        Pair(Duration duration, String fen) {
            host = new PeerMatch(true, toGuest::add, time::get, () -> session(duration, fen));
            guest = new PeerMatch(false, toHost::add, time::get, () -> session(duration, fen));
            host.open();
            guest.open();
            flush();
        }
        GameSession session(Duration duration, String fen) {
            ChessGameModel model = new ChessGameModel();
            if (fen != null) model.restorePosition(fen);
            return new GameSession(model, duration, time::get);
        }
        void flush() {
            for (int i = 0; !toHost.isEmpty() || !toGuest.isEmpty(); i++) {
                assertTrue(i < 100, "Unexpected message loop");
                while (!toHost.isEmpty()) host.receive(toHost.remove());
                while (!toGuest.isEmpty()) guest.receive(toGuest.remove());
            }
        }
        void advance(int steps) {
            for (int i = 0; i < steps; i++) {
                time.addAndGet(16_666_667);
                host.update(1f / 60);
                flush();
                guest.update(1f / 60);
                flush();
            }
        }
        void press(PeerMatch match, int key) { match.keyDown(key); match.keyUp(key); flush(); }
    }

    private static void assertMotionEquals(com.example.flappychess.model.Birb.Motion expected,
            com.example.flappychess.model.Birb.Motion actual) {
        assertEquals(expected.x(), actual.x(), 1e-7);
        assertEquals(expected.y(), actual.y(), 1e-7);
        assertEquals(expected.velocityX(), actual.velocityX(), 1e-7);
        assertEquals(expected.velocityY(), actual.velocityY(), 1e-7);
    }

    @Test void weightedDashStateRoundTripsAndGuestPredictsBothLayouts() {
        Pair pair = new Pair(Duration.ofMinutes(5), "k7/4q3/8/8/8/8/8/K7 b - - 0 1");
        pair.host.getSession().getBlack().setY(125);
        pair.host.getSession().command(Side.BLACK, GameAction.CARRY, true);
        pair.host.getSession().command(Side.BLACK, GameAction.CARRY, false);
        pair.advance(6);
        assertEquals(com.example.flappychess.model.Birb.Weight.QUEEN, pair.guest.getSession().getBlack().getWeight());
        pair.press(pair.guest, Keys.E);
        pair.advance(6); // Guest carry intent is applied on the host input timeline.
        assertEquals(com.example.flappychess.model.Birb.Weight.NONE, pair.guest.getSession().getBlack().getWeight());
        pair.press(pair.guest, Keys.E);
        pair.advance(6);
        pair.guest.keyDown(Keys.D);
        pair.guest.keyDown(Keys.S);
        assertTrue(pair.guest.getSession().getBlack().isDashing());
        pair.guest.keyUp(Keys.S); pair.flush();
        pair.advance(6);
        var state = pair.host.getSession().snapshot();
        assertEquals(state, PeerProtocol.snapshot(PeerProtocol.snapshot(state)));
        assertTrue(pair.host.getSession().getBlack().isDashing());
        assertEquals(pair.host.getSession().getBlack().getDashCooldown(), pair.guest.getSession().getBlack().getDashCooldown(), 2);
        pair.guest.keyUp(Keys.D); pair.flush(); pair.advance(120);
        pair.guest.keyDown(Keys.DOWN); pair.flush();
        assertTrue(pair.guest.getSession().getBlack().isDashing());
        pair.advance(2);
        assertTrue(pair.host.getSession().getBlack().isDashing());
    }

    @Test void protocolRejectsOutOfRangeDashAndWeightState() {
        Pair pair = new Pair();
        for (int index = 4; index < 9; index++) {
            JsonValue state = PeerProtocol.snapshot(pair.host.getSession().snapshot());
            state.get("white").get(index).set(9999L, "9999");
            assertThrows(IllegalArgumentException.class, () -> PeerProtocol.snapshot(state));
        }
    }

    @Test void hostInterruptionAndRecoveryPreserveWeightedDashState() {
        Pair pair = new Pair(Duration.ofMinutes(5), "k7/4q3/8/8/8/8/8/K7 b - - 0 1");
        GameSession game = pair.host.getSession();
        game.getBlack().setY(125);
        game.command(Side.BLACK, GameAction.CARRY, true);
        game.command(Side.BLACK, GameAction.CARRY, false);
        pair.press(pair.guest, Keys.DOWN);
        var before = game.getBlack().snapshot();
        pair.time.set(4_000_000_000L);
        pair.host.pulse(); pair.flush();
        assertTrue(pair.host.isInterrupted());
        assertEquals(before, pair.guest.getSession().getBlack().snapshot());
        for (int i = 0; i < 8; i++) {
            pair.time.addAndGet(250_000_000L); pair.host.pulse(); pair.flush();
        }
        assertFalse(pair.host.isInterrupted());
        assertEquals(before, pair.guest.getSession().getBlack().snapshot());
        pair.advance(12);
        assertEquals(com.example.flappychess.model.Birb.Weight.QUEEN, pair.guest.getSession().getBlack().getWeight());
        assertEquals(game.getBlack().getDashCooldown(), pair.guest.getSession().getBlack().getDashCooldown(), 2);
        assertFalse(pair.guest.getSession().getBlack().isDashing());
    }

    @Test void latencyAwareDashReplayPreservesWeightCooldownAndDoesNotRepeatHeldDash() {
        AtomicLong now = new AtomicLong(10_000_000_000L);
        long lagNanos = 150_000_000L;
        var wires = new java.util.ArrayList<DelayedWire>();
        java.util.function.Supplier<GameSession> sessions = () -> {
            ChessGameModel model = new ChessGameModel();
            model.restorePosition("k7/4q3/8/8/8/8/8/K7 b - - 0 1");
            GameSession game = new GameSession(model, MatchSettings.UNTIMED, now::get);
            game.getBlack().setY(125);
            game.command(Side.BLACK, GameAction.CARRY, true);
            game.command(Side.BLACK, GameAction.CARRY, false);
            return game;
        };
        PeerMatch host = new PeerMatch(true, text -> wires.add(new DelayedWire(now.get() + lagNanos, false, text)), now::get, sessions);
        PeerMatch guest = new PeerMatch(false, text -> wires.add(new DelayedWire(now.get() + lagNanos, true, text)), now::get, sessions);
        host.open(); guest.open();
        for (int step = 0; step < 180; step++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60); guest.update(1f / 60);
        }
        guest.keyDown(Keys.A); guest.keyDown(Keys.S);
        assertTrue(guest.getSession().getBlack().isDashing());
        boolean hostDashed = false;
        for (int step = 0; step < 180; step++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60); guest.update(1f / 60);
            hostDashed |= host.getSession().getBlack().isDashing();
            assertEquals(com.example.flappychess.model.Birb.Weight.QUEEN, guest.getSession().getBlack().getWeight());
            if (step > 40) assertEquals(host.getSession().getBlack().getDashCooldown(), guest.getSession().getBlack().getDashCooldown(), 2);
        }
        assertTrue(hostDashed);
        assertFalse(host.getSession().getBlack().isDashing());
        assertEquals(0, guest.getSession().getBlack().getDashCooldown());
        assertFalse(guest.isDisconnected());
    }

    @Test void creatorStartPositionReachesTheGuestAndInvalidPositionsFallBack() {
        String fen = "7k/4P3/8/8/8/8/8/4K3 w - - 0 1";
        for (String requested : new String[] {fen, "not a position"}) {
            AtomicLong time = new AtomicLong();
            ArrayDeque<String> toHost = new ArrayDeque<>(), toGuest = new ArrayDeque<>();
            PeerMatch host = new PeerMatch(true, toGuest::add, time::get, MatchSettings.DEFAULT, requested);
            PeerMatch guest = new PeerMatch(false, toHost::add, time::get);
            host.open();
            guest.open();
            while (!toHost.isEmpty() || !toGuest.isEmpty()) {
                while (!toHost.isEmpty()) host.receive(toHost.remove());
                while (!toGuest.isEmpty()) guest.receive(toGuest.remove());
            }
            String expected = requested == fen ? fen : new com.github.bhlangonijr.chesslib.Board().getFen();
            assertEquals(expected, host.getSession().getChess().getInitialFen());
            assertEquals(expected, guest.getSession().getChess().getInitialFen());
            assertEquals(expected, guest.getSession().getBoardView().getBoard().getFen());
        }
    }

    @Test void handshakeStartsOneSharedMatchWithFiveMinuteClocks() {
        Pair pair = new Pair();
        assertTrue(pair.host.isStarted());
        assertTrue(pair.guest.isStarted());
        assertEquals(Side.WHITE, pair.host.getOwnSide());
        assertEquals(Side.BLACK, pair.guest.getOwnSide());
        assertEquals(pair.host.getSession().snapshot(), pair.guest.getSession().snapshot());
        pair.advance(60);
        assertEquals(299, pair.host.getSession().getClock().getRemainingSeconds(Side.WHITE));
        assertEquals(300, pair.host.getSession().getClock().getRemainingSeconds(Side.BLACK));
    }

    @Test void missingFirstGuestReadyRecoversWithoutStartingTheClockTwice() {
        AtomicLong now = new AtomicLong();
        var toHost = new ArrayDeque<String>();
        var toGuest = new ArrayDeque<String>();
        var host = new PeerMatch(true, toGuest::add, now::get);
        var guest = new PeerMatch(false, toHost::add, now::get);
        host.open();
        guest.open();
        String initialReady = toHost.remove();
        guest.receive(toGuest.remove());
        now.set(2_000_000_000L);
        assertFalse(host.isStarted());
        guest.pulse();
        while (!toHost.isEmpty()) host.receive(toHost.remove());
        while (!toGuest.isEmpty()) guest.receive(toGuest.remove());
        assertTrue(host.isStarted());
        assertTrue(guest.isStarted());
        now.addAndGet(500_000_000L);
        host.receive(initialReady);
        host.pulse();
        assertEquals(299_500, host.getSession().snapshot().whiteMillis());
        assertEquals(1, host.getSession().getSeries().round());
    }

    @Test void hostsTimeControlOverridesGuestsDefaultAndIncrementCanExceedInitialTime() {
        Pair pair = new Pair(MatchSettings.minutes(10, 5));
        assertEquals(MatchSettings.minutes(10, 5), pair.guest.getSession().getSettings());
        pair.press(pair.host, Keys.E);
        pair.host.getSession().getWhite().setY(425);
        pair.press(pair.host, Keys.E);
        assertEquals(605_000, pair.guest.getSession().getClock().getRemainingMillis(Side.WHITE));
        assertFalse(pair.guest.isDisconnected());
        assertEquals(pair.host.getSession().snapshot(), PeerProtocol.snapshot(PeerProtocol.snapshot(pair.host.getSession().snapshot())));
    }

    @Test void guestCannotStartOrPlayUntilDelayedSnapshotInstallsExactHostSettings() {
        for (MatchSettings settings : new MatchSettings[] {
                MatchSettings.minutes(1, 5), MatchSettings.UNTIMED,
                MatchSettings.minutes(60, 60), MatchSettings.DEFAULT }) {
            for (boolean guestReadyFirst : new boolean[] {false, true}) {
                AtomicLong time = new AtomicLong();
                ArrayDeque<String> toGuest = new ArrayDeque<>(), toHost = new ArrayDeque<>();
                PeerMatch host = new PeerMatch(true, toGuest::add, time::get, settings);
                PeerMatch guest = new PeerMatch(false, toHost::add, time::get);
                if (guestReadyFirst) {
                    guest.open();
                    host.receive(toHost.remove()); // Ready arrives before the host's first frame.
                    assertFalse(host.isStarted());
                    host.open();
                } else {
                    host.open();
                    guest.receive(toGuest.remove());
                    guest.open();
                    host.receive(toHost.remove());
                }
                assertTrue(host.isStarted());
                assertFalse(guest.isStarted(), "Loading/ready packets cannot start a replica");
                assertFalse(guest.keyDown(Keys.D), "No input before authoritative settings arrive");
                double blackX = guest.getSession().getBlack().getX();
                time.addAndGet(100_000_000L);
                guest.update(0.1f); // Placeholder frame while the initial state is delayed.
                assertEquals(blackX, guest.getSession().getBlack().getX());
                assertEquals(MatchSettings.DEFAULT, guest.getSession().getSettings());

                while (!toGuest.isEmpty()) guest.receive(toGuest.remove());
                // This is the state observed by the packet callback, before another update/render.
                assertTrue(guest.isStarted());
                assertFalse(guest.isDisconnected());
                assertEquals(settings, guest.getSession().getSettings());
                assertEquals(settings.initialMillis(), guest.getSession().getClock().getRemainingMillis(Side.BLACK));
                assertEquals(settings.timed(), guest.getSession().isTimed());
                assertTrue(guest.keyDown(Keys.D));
            }
        }
    }

    @Test void untimedReplicasDoNotConsumeClockTimeAndRematchesKeepHostSettings() {
        Pair untimed = new Pair(MatchSettings.UNTIMED);
        untimed.advance(180);
        assertEquals(MatchSettings.UNTIMED, untimed.guest.getSession().getSettings());
        assertEquals(untimed.host.getSession().snapshot().whiteMillis(), untimed.guest.getSession().snapshot().whiteMillis());
        assertFalse(untimed.guest.getSession().isGameOver());
        Pair timed = new Pair(new MatchSettings(1000, 2000));
        timed.advance(61);
        assertTrue(timed.guest.getSession().isGameOver());
        timed.host.requestRematch();
        timed.guest.requestRematch();
        timed.flush();
        assertEquals(new MatchSettings(1000, 2000), timed.guest.getSession().getSettings());
        assertFalse(timed.guest.getSession().isGameOver());
    }

    @Test void resultSnapshotImmediatelyRestoresBothAuthoritativeBirds() {
        Pair pair = new Pair(Duration.ofSeconds(1), null);
        var hostWhite = new com.example.flappychess.model.Birb.Motion(125, 225, 2.5, -1.5);
        var hostBlack = new com.example.flappychess.model.Birb.Motion(525, 325, -2.5, 1.5);
        pair.host.getSession().getWhite().restore(hostWhite);
        pair.host.getSession().getBlack().restore(hostBlack);
        pair.guest.getSession().getWhite().restore(new com.example.flappychess.model.Birb.Motion(700, 700, 0, 0));
        pair.guest.getSession().getBlack().restore(new com.example.flappychess.model.Birb.Motion(25, 25, 0, 0));

        pair.time.addAndGet(1_000_000_001L);
        pair.host.update(0);
        pair.flush();

        assertTrue(pair.guest.getSession().isGameOver());
        assertMotionEquals(hostWhite, pair.guest.getSession().getWhite().snapshot());
        assertMotionEquals(hostBlack, pair.guest.getSession().getBlack().snapshot());
    }

    @Test void eachKeyboardControlsOnlyItsOwnBirdAndGuestPredictsImmediately() {
        Pair pair = new Pair();
        pair.host.keyDown(Keys.RIGHT); // Host may use arrows, but controls White.
        pair.guest.keyDown(Keys.D); // Guest may use WASD, but controls Black.
        pair.guest.keyDown(Keys.SPACE);
        pair.guest.update(1f / 60);
        assertTrue(pair.guest.getSession().getBlack().getVelocityY() > 0);
        assertEquals(0, pair.host.getSession().getBlack().getVelocityY());
        pair.flush();
        pair.advance(12);
        assertTrue(pair.host.getSession().getWhite().getX() > 425);
        assertTrue(pair.host.getSession().getBlack().getX() > 425);
        assertFalse(pair.host.isDisconnected());
    }

    @Test void hostMovesAndCarryStateReachGuestWithSanAndTurnSwitch() {
        Pair pair = new Pair();
        pair.press(pair.guest, Keys.E); // Black cannot pick up during White's turn.
        assertNull(pair.host.getSession().getCarrier());
        pair.press(pair.host, Keys.E);
        assertEquals(Side.WHITE, pair.guest.getSession().getCarrier());
        assertEquals(Square.E2, pair.guest.getSession().getBoardView().getHiddenPieceSquare());
        assertTrue(pair.guest.getSession().getBoardView().getLegalTargets().contains(Square.E4));
        pair.host.getSession().getWhite().setY(425);
        pair.press(pair.host, Keys.E);
        assertEquals(Side.BLACK, pair.guest.getSession().getChess().getSideToMove());
        assertEquals("e4", pair.guest.getSession().getHistory().get(0).notation());
        assertEquals(pair.host.getSession().snapshot().fen(), pair.guest.getSession().snapshot().fen());
        assertNull(pair.guest.getSession().getCarrier());
        pair.press(pair.guest, Keys.E);
        assertEquals(Side.BLACK, pair.host.getSession().getCarrier());
        pair.host.getSession().getBlack().setY(325);
        pair.press(pair.guest, Keys.E);
        assertEquals("e5", pair.guest.getSession().getHistory().get(1).notation());
    }

    @Test void promotionBelongsToMoverAndIsReplicatedAfterSelection() {
        Pair pair = new Pair(Duration.ofMinutes(5), "k7/4P3/8/8/8/8/8/4K3 w - - 0 1");
        pair.host.getSession().getWhite().setY(125);
        pair.press(pair.host, Keys.E);
        pair.host.getSession().getWhite().setY(25);
        pair.press(pair.host, Keys.E);
        assertTrue(pair.guest.getSession().getChess().hasPendingPromotion());
        pair.time.set(Duration.ofSeconds(2).toNanos());
        pair.press(pair.guest, Keys.Q);
        assertTrue(pair.host.getSession().getChess().hasPendingPromotion());
        assertTrue(pair.host.getSession().getHistory().isEmpty());
        pair.time.set(Duration.ofSeconds(4).toNanos());
        pair.press(pair.host, Keys.N);
        assertFalse(pair.guest.getSession().getChess().hasPendingPromotion());
        assertEquals(Piece.WHITE_KNIGHT, pair.guest.getSession().getBoardView().getBoard().getPiece(Square.E8));
        assertEquals(296_000, pair.guest.getSession().getClock().getRemainingMillis(Side.WHITE));
        assertEquals(300_000, pair.guest.getSession().getClock().getRemainingMillis(Side.BLACK));
    }

    @Test void focusReleaseStopsOnlyThePlayerWhoLostFocus() {
        Pair pair = new Pair();
        pair.host.getSession().getWhite().restore(new com.example.flappychess.model.Birb.Motion(100, 625, 0, 0));
        pair.host.keyDown(Keys.D);
        pair.guest.keyDown(Keys.D);
        pair.flush();
        pair.advance(12);
        pair.guest.releaseInput();
        pair.flush();
        double before = pair.host.getSession().getBlack().getX();
        pair.advance(130);
        assertEquals(0, pair.host.getSession().getBlack().getVelocityX());
        assertTrue(pair.host.getSession().getBlack().getX() - before < 75);
        assertTrue(pair.host.getSession().getWhite().getVelocityX() > 0);
    }

    @Test void bothPlayersCanUseTheSamePromotionKeyOnFollowingTurns() {
        Pair pair = new Pair(Duration.ofMinutes(5), "k7/4P3/8/8/8/8/3p4/7K w - - 0 1");
        pair.host.getSession().getWhite().setY(125);
        pair.press(pair.host, Keys.E);
        pair.host.getSession().getWhite().setY(25);
        pair.press(pair.host, Keys.E);
        pair.press(pair.host, Keys.N);
        assertEquals(Side.BLACK, pair.host.getSession().getChess().getSideToMove());

        pair.host.getSession().getBlack().restore(new com.example.flappychess.model.Birb.Motion(325, 625, 0, 0));
        pair.press(pair.guest, Keys.E);
        pair.host.getSession().getBlack().setY(725);
        pair.press(pair.guest, Keys.E);
        assertTrue(pair.guest.getSession().getChess().hasPendingPromotion());
        pair.press(pair.guest, Keys.N);
        assertFalse(pair.host.getSession().getChess().hasPendingPromotion());
        assertEquals(Piece.BLACK_KNIGHT, pair.guest.getSession().getBoardView().getBoard().getPiece(Square.D1));
        assertEquals(2, pair.guest.getSession().getHistory().size());
    }

    @Test void releasingOneKeyboardAliasDoesNotReleaseTheOther() {
        Pair pair = new Pair();
        pair.guest.keyDown(Keys.D);
        pair.guest.keyDown(Keys.RIGHT);
        pair.guest.keyUp(Keys.D);
        pair.flush();
        pair.advance(12);
        assertEquals(3.6, pair.host.getSession().getBlack().getVelocityX(), 1e-7);
        pair.guest.keyUp(Keys.RIGHT);
        pair.flush();
        pair.advance(120);
        assertEquals(0, pair.host.getSession().getBlack().getVelocityX());
    }

    @Test void rematchNeedsBothPlayersAndRejectsOldRoundInputs() {
        Pair pair = new Pair(Duration.ofMillis(1), null);
        pair.guest.keyDown(Keys.D);
        String stale = pair.toHost.peek();
        pair.flush();
        pair.advance(1);
        assertTrue(pair.host.getSession().isGameOver());
        pair.host.requestRematch();
        pair.flush();
        assertTrue(pair.host.getSession().isGameOver());
        assertTrue(pair.guest.status().contains("opponent wants"));
        pair.guest.requestRematch();
        pair.flush();
        assertFalse(pair.host.getSession().isGameOver());
        assertFalse(pair.guest.getSession().isGameOver());
        pair.host.receive(stale);
        assertEquals(0, pair.host.getSession().getBlack().getVelocityX());
    }

    @Test void swappingNeedsMatchingVotesAndChangesAuthorityAndPrediction() {
        Pair pair = new Pair(new MatchSettings(1000, 0));
        pair.advance(61);
        pair.host.requestRematch(true);
        pair.guest.requestRematch(false);
        pair.flush();
        assertTrue(pair.host.getSession().isGameOver());
        pair.guest.requestRematch(true);
        pair.flush();
        assertFalse(pair.guest.isDisconnected());
        assertEquals(Side.BLACK, pair.host.getOwnSide());
        assertEquals(Side.WHITE, pair.guest.getOwnSide());
        assertEquals(2, pair.guest.getSession().getSeries().secondHalfPoints());
        pair.guest.keyDown(Keys.SPACE);
        pair.guest.update(1f / 60);
        assertTrue(pair.guest.getSession().getWhite().getVelocityY() < 0);
        pair.guest.keyUp(Keys.SPACE);
        pair.flush();
        pair.host.getSession().getWhite().setY(625);
        pair.press(pair.guest, Keys.E);
        assertEquals(Side.WHITE, pair.host.getSession().getCarrier());
        pair.host.getSession().getWhite().setY(425);
        pair.press(pair.guest, Keys.E);
        assertEquals("e4", pair.host.getSession().getHistory().get(0).notation());
        pair.press(pair.host, Keys.E);
        assertEquals(Side.BLACK, pair.guest.getSession().getCarrier());
    }

    @Test void aChangedGuestVoteInTransitCannotUndoAnAlreadyAgreedRound() {
        for (boolean swap : new boolean[]{true, false}) {
            Pair pair = new Pair(Duration.ofSeconds(1), null);
            pair.advance(61);
            pair.guest.requestRematch(swap);
            pair.host.receive(pair.toHost.remove());
            pair.host.requestRematch(swap); // Round two is committed, but the guest has not heard yet.
            pair.guest.requestRematch(!swap);
            pair.flush();
            assertFalse(pair.guest.isDisconnected());
            assertEquals(2, pair.guest.getSession().getSeries().round());
            assertEquals(swap ? Side.WHITE : Side.BLACK, pair.guest.getOwnSide());
            assertEquals(pair.host.getSession().getSeries(), pair.guest.getSession().getSeries());
        }
    }

    @Test void heldKeysNeedANewPressAfterAnAgreedRematch() {
        Pair pair = new Pair(Duration.ofSeconds(1), null);
        for (PeerMatch peer : new PeerMatch[]{pair.host, pair.guest}) peer.keyDown(Keys.D);
        pair.advance(61);
        pair.host.requestRematch(true);
        pair.guest.requestRematch(true);
        pair.flush();
        for (PeerMatch peer : new PeerMatch[]{pair.host, pair.guest}) peer.keyDown(Keys.D);
        pair.advance(2);
        assertEquals(0, pair.host.getSession().getWhite().getVelocityX());
        assertEquals(0, pair.host.getSession().getBlack().getVelocityX());
        for (PeerMatch peer : new PeerMatch[]{pair.host, pair.guest}) {
            peer.keyUp(Keys.D);
            peer.keyDown(Keys.D);
        }
        pair.advance(2);
        assertTrue(pair.host.getSession().getWhite().getVelocityX() > 0);
        assertTrue(pair.host.getSession().getBlack().getVelocityX() > 0);
    }

    @Test void guestVoteChangesCoalesceUntilTheHostHasSeenThePreviousChoice() {
        Pair pair = new Pair(Duration.ofSeconds(1), null);
        pair.advance(61);
        pair.guest.requestRematch(true);
        pair.guest.requestRematch(false);
        pair.guest.requestRematch(true);
        pair.guest.requestRematch(false);
        assertEquals(1, pair.toHost.size());
        pair.flush();
        assertTrue(pair.host.rematch().otherRequested());
        assertFalse(pair.host.rematch().otherSwap());
        pair.host.requestRematch(true);
        pair.flush();
        assertEquals(1, pair.host.getSession().getSeries().round());
        pair.host.requestRematch(false);
        pair.flush();
        assertEquals(Side.BLACK, pair.guest.getOwnSide());
        assertEquals(2, pair.guest.getSession().getSeries().round());
    }

    @Test void flagAtThePromotionDeadlinePrecedesTheChoiceOnBothPeers() {
        for (boolean opponentHasRook : new boolean[]{true, false}) {
            Pair pair = new Pair(Duration.ofSeconds(1),
                    (opponentHasRook ? "kr6" : "k7") + "/4P3/8/8/8/8/8/7K w - - 0 1");
            pair.host.getSession().getWhite().setY(125);
            pair.press(pair.host, Keys.E);
            pair.host.getSession().getWhite().setY(25);
            pair.press(pair.host, Keys.E);
            assertTrue(pair.guest.getSession().getChess().hasPendingPromotion());
            pair.time.set(1_000_000_000L);
            pair.press(pair.host, Keys.Q);
            for (PeerMatch peer : new PeerMatch[]{pair.host, pair.guest}) {
                assertEquals(opponentHasRook ? "Black wins" : "Draw", peer.getSession().getResult());
                assertTrue(peer.getSession().getHistory().isEmpty());
                assertEquals(0, peer.getSession().snapshot().whiteMillis());
                assertEquals(1_000, peer.getSession().snapshot().blackMillis());
            }
        }
    }

    @Test void staleSnapshotsAndDuplicateInputsCannotRewindTheMatch() {
        Pair pair = new Pair();
        pair.host.keyDown(Keys.D);
        String staleState = pair.toGuest.peek();
        pair.flush();
        pair.advance(12);
        String current = pair.guest.getSession().snapshot().fen();
        double x = pair.guest.getSession().getWhite().getX();
        pair.guest.receive(staleState);
        assertEquals(current, pair.guest.getSession().snapshot().fen());
        assertEquals(x, pair.guest.getSession().getWhite().getX());
        pair.guest.keyDown(Keys.SPACE);
        String input = pair.toHost.peek();
        pair.flush();
        pair.advance(5);
        double velocity = pair.host.getSession().getBlack().getVelocityY();
        pair.host.receive(input);
        assertEquals(velocity, pair.host.getSession().getBlack().getVelocityY());
    }

    @Test void guestCanRequestRematchFirstAndHeldInputsDoNotCarryIntoNewRound() {
        Pair pair = new Pair(Duration.ofMillis(1), null);
        pair.host.keyDown(Keys.D);
        pair.advance(4);
        assertTrue(pair.guest.getSession().isGameOver());
        pair.guest.requestRematch();
        pair.flush();
        assertTrue(pair.host.status().contains("opponent wants"));
        pair.host.requestRematch();
        pair.flush();
        assertFalse(pair.guest.getSession().isGameOver());
        assertEquals(425, pair.host.getSession().getWhite().getX());
        assertEquals(0, pair.host.getSession().getWhite().getVelocityX());
    }

    @Test void disconnectedMatchFreezesPhysicsClockAndInput() {
        Pair pair = new Pair();
        pair.host.keyDown(Keys.D);
        pair.advance(12);
        pair.host.disconnect("Opponent left");
        SessionSnapshot frozen = pair.host.getSession().snapshot();
        pair.time.addAndGet(10_000_000_000L);
        pair.host.keyDown(Keys.SPACE);
        pair.host.update(0.25f);
        pair.host.pulse();
        assertEquals(frozen, pair.host.getSession().snapshot());
        assertEquals("Opponent left", pair.host.status());
    }

    private static String presence(boolean hidden) {
        JsonValue value = packet("presence");
        put(value, "hidden", hidden);
        return encode(value);
    }

    @Test void awayGuestKeepsAWaitingHostAliveAndExplainsTheDelay() {
        java.util.List<String> sent = new java.util.ArrayList<>();
        AtomicLong time = new AtomicLong();
        PeerMatch host = new PeerMatch(true, sent::add, time::get);
        host.open();
        // The guest's game has not loaded in its background tab, so only its shell's
        // presence keepalive arrives. Clocks must not start until the guest is ready.
        for (int second = 2; second <= 30; second += 2) {
            time.set(Duration.ofSeconds(second).toNanos());
            host.receive(presence(true));
            host.pulse();
        }
        assertFalse(host.isDisconnected());
        assertFalse(host.isStarted());
        assertTrue(host.isRemoteAway());
        assertEquals("Your opponent switched to another tab or app. The match starts when they return.", host.notice());
        assertEquals("AWAY", host.connectionHealthLabel());
        host.receive(presence(false));
        assertEquals("", host.notice());
        assertEquals("CONNECTING", host.connectionHealthLabel());
        assertTrue(sent.stream().noneMatch(message -> message.contains("\"state\"")), "No snapshot before readiness");
    }

    @Test void silenceWarnsWithACountdownBeforeTheHeartbeatEndsTheMatch() {
        Pair pair = new Pair();
        assertEquals("", pair.host.notice());
        // The host keeps running, but nothing arrives from the guest.
        for (int i = 0; i < 20; i++) {
            pair.time.addAndGet(Duration.ofMillis(250).toNanos());
            pair.host.pulse();
            pair.toGuest.clear();
        }
        assertTrue(pair.host.isUnstable());
        assertEquals(PeerMatch.ConnectionQuality.POOR, pair.host.getConnectionQuality());
        assertEquals("UNSTABLE", pair.host.connectionHealthLabel());
        assertEquals("Connection unstable: no reply for 5 s. The match ends after 20 s without a reply.", pair.host.notice());
        assertFalse(pair.host.isDisconnected());
        // One heartbeat from the guest restores the connection before the deadline.
        pair.guest.pulse();
        pair.flush();
        assertFalse(pair.host.isUnstable());
        assertEquals("", pair.host.notice());
        for (int i = 0; i < 21; i++) {
            pair.time.addAndGet(Duration.ofSeconds(1).toNanos());
            pair.host.pulse();
            pair.toGuest.clear();
        }
        assertTrue(pair.host.isDisconnected());
        assertEquals("Connection lost. Return to the lobby to start another match.", pair.host.status());
        assertEquals("", pair.host.notice(), "The connection-ended dialog replaces the notice");
    }

    @Test void awayOpponentAndSuspendedTabEachNameTheirOwnTimeoutReason() {
        Pair pair = new Pair();
        pair.guest.pulse();
        pair.toHost.add(presence(true));
        pair.flush();
        assertEquals("Your opponent switched to another tab or app. The match continues.", pair.host.notice());
        assertTrue(pair.host.status().startsWith("You are P1"), "Away is a notice; play continues");
        for (int second = 2; second <= 20; second += 2) {
            pair.time.set(Duration.ofSeconds(second).toNanos());
            pair.host.pulse();
            pair.toGuest.clear();
        }
        assertTrue(pair.host.notice().startsWith("Your opponent is away and not replying (20 s)"));
        pair.time.set(Duration.ofSeconds(22).toNanos());
        pair.host.pulse();
        assertEquals("Your opponent stayed in another tab or app for too long, so the match ended. "
                + "Return to the lobby to play again.", pair.host.status());

        // The guest's own page stopped running: its timers resume long after the last heartbeat.
        pair.guest.pulse();
        assertTrue(pair.guest.isDisconnected());
        assertEquals("The match ended while this tab was in the background. Return to the lobby to play again.",
                pair.guest.status());
    }

    @Test void disconnectDuringPromotionFreezesTheChoiceClockAndBoard() {
        Pair pair = new Pair(Duration.ofMinutes(5), "k7/4P3/8/8/8/8/8/4K3 w - - 0 1");
        pair.host.getSession().getWhite().setY(125);
        pair.press(pair.host, Keys.E);
        pair.host.getSession().getWhite().setY(25);
        pair.press(pair.host, Keys.E);
        assertTrue(pair.guest.getSession().getChess().hasPendingPromotion());
        pair.time.set(Duration.ofSeconds(3).toNanos());
        pair.host.update(0);
        pair.flush();
        pair.guest.disconnect("Your opponent left the match.");
        pair.host.disconnect("Your opponent left the match.");
        long white = pair.host.getSession().getClock().getRemainingMillis(Side.WHITE);
        pair.time.set(Duration.ofSeconds(60).toNanos());
        for (PeerMatch match : new PeerMatch[] {pair.host, pair.guest}) {
            assertFalse(match.keyDown(Keys.Q), "A promotion choice after disconnect is ignored");
            match.keyUp(Keys.Q);
            match.update(0.25f);
            match.pulse();
            assertTrue(match.getSession().getChess().hasPendingPromotion());
            assertTrue(match.getSession().getHistory().isEmpty());
            assertFalse(match.getSession().isGameOver(), "A frozen promotion is not a result");
            assertEquals("Your opponent left the match.", match.status());
        }
        assertEquals(white, pair.host.getSession().getClock().getRemainingMillis(Side.WHITE), "The clock stays frozen");
        assertTrue(pair.toGuest.isEmpty() && pair.toHost.isEmpty(), "Nothing is sent after disconnect");
    }

    @Test void rematchVotesDuringOrAfterADisconnectCannotStartAnotherRound() {
        Pair pair = new Pair(Duration.ofMillis(1), null);
        pair.advance(4);
        assertTrue(pair.guest.getSession().isGameOver());
        pair.guest.requestRematch();
        String vote = pair.toHost.peek();
        pair.toHost.clear();
        pair.host.disconnect("Your opponent left the match.");
        pair.host.receive(vote);
        pair.host.requestRematch();
        assertTrue(pair.toGuest.isEmpty(), "A disconnected host neither starts nor offers a round");
        assertTrue(pair.host.getSession().isGameOver());
        assertEquals("Your opponent left the match.", pair.host.status());
        pair.guest.disconnect("Your opponent left the match.");
        pair.guest.requestRematch(true);
        assertTrue(pair.toHost.isEmpty());
        assertEquals("Your opponent left the match.", pair.guest.status());
    }

    @Test void oldRoundVotesAndSnapshotsCannotAffectARematch() {
        Pair pair = new Pair(Duration.ofMillis(1), null);
        pair.advance(4);
        assertTrue(pair.host.getSession().isGameOver());
        pair.host.requestRematch();
        String oldHostState = pair.toGuest.peekLast();
        pair.guest.requestRematch();
        String oldGuestVote = pair.toHost.peek();
        pair.flush();
        assertFalse(pair.host.getSession().isGameOver());
        assertEquals(2, pair.host.getSession().getSeries().round());
        // The round-one vote and finished snapshot arrive late, after round two began.
        pair.host.receive(oldGuestVote);
        pair.guest.receive(oldHostState);
        assertFalse(pair.host.isDisconnected());
        assertFalse(pair.guest.isDisconnected());
        assertFalse(pair.guest.getSession().isGameOver(), "A stale result cannot end the new round");
        assertFalse(pair.host.status().contains("rematch"), pair.host.status());
        assertEquals(2, pair.guest.getSession().getSeries().round());
    }

    @Test void snapshotRoundTripKeepsEveryPresentationField() {
        Pair pair = new Pair();
        pair.press(pair.host, Keys.E);
        SessionSnapshot state = pair.host.getSession().snapshot();
        assertEquals(state, snapshot(snapshot(state)));
    }

    @Test void peersKeepExactCaptureHistoryAndCanReviewIndependently() {
        Pair pair = new Pair(Duration.ofSeconds(1), "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1");
        pair.host.getSession().getWhite().setY(325);
        pair.press(pair.host, Keys.E);
        pair.host.getSession().getWhite().restore(new com.example.flappychess.model.Birb.Motion(325, 225, 0, 0));
        pair.press(pair.host, Keys.E);
        assertEquals(Piece.BLACK_PAWN, pair.guest.getSession().getHistory().get(0).captured());
        assertEquals(pair.host.getSession().getHistory(), pair.guest.getSession().getHistory());
        pair.advance(61);
        assertTrue(pair.guest.getSession().isGameOver());
        assertEquals(new GameRecord(pair.host.getSession()).pgn(), new GameRecord(pair.guest.getSession()).pgn());
        SessionSnapshot finished = pair.host.getSession().snapshot();
        PostgameReview guestReview = new PostgameReview();
        guestReview.bind(pair.guest.getSession());
        guestReview.keyDown(Keys.V);
        guestReview.keyDown(Keys.HOME);
        assertEquals(0, guestReview.getPly());
        assertEquals(finished, pair.host.getSession().snapshot());
        pair.host.requestRematch();
        pair.guest.requestRematch();
        pair.flush();
        guestReview.bind(pair.guest.getSession());
        assertFalse(guestReview.isActive());
        assertTrue(pair.guest.getSession().getHistory().isEmpty());
    }

    @Test void maximumMoveHistoryFitsTheBoundedWireFormat() {
        Pair pair = new Pair();
        SessionSnapshot state = pair.host.getSession().snapshot();
        var moves = new java.util.ArrayList<ChessController.CompletedMove>();
        for (int i = 0; i < 2048; i++) {
            Side side = i % 2 == 0 ? Side.WHITE : Side.BLACK;
            moves.add(new ChessController.CompletedMove(side, "exd8=Q+", Square.E7, Square.D8,
                    Piece.make(side, com.github.bhlangonijr.chesslib.PieceType.QUEEN),
                    Piece.make(side.flip(), com.github.bhlangonijr.chesslib.PieceType.ROOK)));
        }
        SessionSnapshot full = new SessionSnapshot(state.fen(), state.white(), state.black(),
                state.whiteStunSteps(), state.blackStunSteps(), state.bumpCooldown(), state.hitStopSteps(),
                state.dropReturn(), state.lastBump(), state.whiteMillis(), state.blackMillis(),
                state.selected(), state.hidden(), state.targets(), state.promotion(), state.carrier(), moves, state.result(), state.reason(),
                state.feedback(), state.settings(), state.initialFen(), state.series());
        JsonValue packet = packet("state");
        packet.addChild("state", snapshot(full));
        String text = encode(packet);
        assertTrue(text.length() < MAX_MESSAGE);
        assertEquals(full, snapshot(parse(text).require("state")));
    }

    @Test void guestReceivesInvalidDropFeedbackOnceEvenWhenInputsOrSnapshotsRepeat() {
        Pair pair = new Pair();
        pair.press(pair.host, Keys.E);
        pair.host.getSession().getWhite().setY(425);
        pair.press(pair.host, Keys.E);
        pair.press(pair.guest, Keys.E);
        pair.host.getSession().getBlack().setY(425); // A pawn cannot drop onto occupied e4.
        pair.guest.keyDown(Keys.E);
        String repeatedInput = pair.toHost.peek();
        pair.flush();
        var events = pair.host.getSession().snapshot().feedback();
        assertEquals(GameFeedback.Kind.ILLEGAL_DROP, events.get(events.size() - 1).kind());
        assertEquals(events, pair.guest.getSession().snapshot().feedback());
        pair.host.receive(repeatedInput);
        pair.advance(4);
        assertEquals(events, pair.guest.getSession().snapshot().feedback());
        assertEquals(Side.BLACK, pair.guest.getSession().getCarrier());
    }

    @Test void feedbackProtocolRejectsUnboundedOrOutOfOrderEvents() {
        for (boolean oversized : new boolean[] {false, true}) {
            Pair pair = new Pair();
            pair.host.keyDown(Keys.E);
            JsonValue value = parse(pair.toGuest.peek());
            JsonValue events = value.get("state").get("feedback");
            if (oversized) {
                for (int i = 0; i < GameFeedback.LIMIT; i++) {
                    events.addChild(new JsonValue(JsonValue.ValueType.nullValue));
                }
            } else events.get(0).get("sequence").set(0L, "0");
            pair.guest.receive(encode(value));
            assertTrue(pair.guest.isDisconnected());
        }
    }

    @Test void invalidOrOversizedPacketsStopTheConnectionWithoutMutatingTheBoard() {
        for (String invalid : new String[] {"not json", "{}", "{\"version\":999,\"type\":\"ready\"}", "x".repeat(MAX_MESSAGE + 1)}) {
            Pair pair = new Pair();
            String fen = pair.host.getSession().snapshot().fen();
            pair.host.receive(invalid);
            assertTrue(pair.host.isDisconnected());
            assertEquals(fen, pair.host.getSession().snapshot().fen());
        }
        Pair pair = new Pair();
        pair.host.keyDown(Keys.D);
        JsonValue value = parse(pair.toGuest.peek());
        value.get("state").get("black").get(0).set(9000L, "9000");
        pair.guest.receive(encode(value));
        assertTrue(pair.guest.isDisconnected());
    }

    @Test void hiddenHostTimerAdvancesFlightAndClocksAtForegroundSpeed() {
        Pair foreground = new Pair();
        Pair hidden = new Pair();
        for (Pair pair : new Pair[] {foreground, hidden}) {
            pair.guest.keyDown(Keys.D);
            pair.guest.keyDown(Keys.SPACE);
            pair.flush();
        }
        foreground.advance(60);
        hidden.time.set(1_000_000_000L); // Throttled background timer, no renders.
        hidden.host.pulse();
        hidden.flush();
        assertMotionEquals(foreground.host.getSession().getBlack().snapshot(), hidden.host.getSession().getBlack().snapshot());
        assertTrue(hidden.host.getSession().getBlack().getX() > 600);
        assertEquals(299_000, hidden.host.getSession().snapshot().whiteMillis());
        assertFalse(hidden.host.isInterrupted());
        // A render and a timer at the same instant must not consume time twice.
        SessionSnapshot once = hidden.host.getSession().snapshot();
        hidden.host.update(1);
        hidden.host.pulse();
        assertEquals(once, hidden.host.getSession().snapshot());
    }

    @Test void timerAndRenderingShareOneTimelineAndInputsDoNotApplyRetroactively() {
        Pair pair = new Pair();
        pair.time.set(200_000_000L);
        pair.guest.keyDown(Keys.D);
        pair.flush();
        assertEquals(425, pair.host.getSession().getBlack().getX());
        pair.time.set(400_000_000L);
        pair.host.update(0); // The monotonic clock, not caller delta, owns advancement.
        assertTrue(pair.host.getSession().getBlack().getX() > 440);
        var beforeRelease = pair.host.getSession().getBlack().snapshot();
        pair.guest.releaseInput();
        pair.flush();
        pair.host.update(10);
        assertMotionEquals(beforeRelease, pair.host.getSession().getBlack().snapshot());
        for (int i = 0; i < 8; i++) {
            pair.time.addAndGet(250_000_000L);
            pair.host.pulse();
            pair.flush();
        }
        assertEquals(0, pair.host.getSession().getBlack().getVelocityX());
        assertEquals(297_600, pair.host.getSession().snapshot().whiteMillis());
    }

    @Test void hidingEitherOrBothPeersDoesNotChangeHostClockOrPhysics() {
        for (boolean hostHidden : new boolean[] {false, true}) {
            for (boolean guestHidden : new boolean[] {false, true}) {
                Pair pair = new Pair();
                pair.host.keyDown(Keys.D);
                pair.guest.keyDown(Keys.D);
                pair.flush();
                if (hostHidden) pair.host.releaseInput();
                if (guestHidden) pair.guest.releaseInput();
                pair.flush();
                for (int i = 0; i < 8; i++) {
                    pair.time.addAndGet(250_000_000L);
                    if (hostHidden) pair.host.pulse(); else pair.host.update(0.25f);
                    pair.flush();
                    if (guestHidden) pair.guest.pulse(); else pair.guest.update(0.25f);
                    pair.flush();
                }
                assertEquals(hostHidden ? 425 : 750, pair.host.getSession().getWhite().getX());
                assertEquals(guestHidden ? 425 : 750, pair.host.getSession().getBlack().getX());
                assertEquals(298_000, pair.host.getSession().snapshot().whiteMillis());
                assertFalse(pair.host.isInterrupted());
                assertFalse(pair.guest.isInterrupted());
                var returned = pair.host.getSession().snapshot();
                pair.host.update(2);
                assertEquals(returned, pair.host.getSession().snapshot());
            }
        }
    }

    @Test void hostSuspensionAnnouncesInterruptionRejectsQueuedInputsAndResumesWithFreshPress() {
        Pair pair = new Pair();
        pair.host.keyDown(Keys.D);
        pair.guest.keyDown(Keys.D);
        pair.flush();
        pair.advance(12);
        pair.guest.keyDown(Keys.SPACE);
        String queued = pair.toHost.remove();
        var before = pair.host.getSession().getBlack().snapshot();
        pair.time.set(4_200_000_000L);
        pair.guest.pulse();
        assertTrue(pair.guest.isInterrupted());
        assertTrue(pair.guest.status().contains("Host interrupted"));
        pair.guest.update(0.25f);
        pair.host.receive(queued); // An input callback can be the first task after thaw.
        pair.flush();
        assertTrue(pair.host.isInterrupted());
        assertTrue(pair.guest.isInterrupted());
        assertMotionEquals(before, pair.guest.getSession().getBlack().snapshot());
        assertMotionEquals(before, pair.host.getSession().getBlack().snapshot());
        assertEquals(295_800, pair.host.getSession().snapshot().whiteMillis());
        pair.host.keyDown(Keys.SPACE);
        pair.guest.keyDown(Keys.SPACE);
        pair.flush();
        assertMotionEquals(before, pair.host.getSession().getBlack().snapshot());
        for (int i = 0; i < 8; i++) {
            pair.time.addAndGet(250_000_000L);
            pair.host.pulse();
            pair.flush();
        }
        assertFalse(pair.host.isInterrupted());
        assertFalse(pair.guest.isInterrupted());
        pair.host.receive(queued); // Old generation must remain invalid after recovery.
        assertMotionEquals(before, pair.host.getSession().getBlack().snapshot());
        pair.advance(120);
        assertEquals(0, pair.host.getSession().getBlack().getVelocityX());
        assertEquals(0, pair.host.getSession().getWhite().getVelocityX());
        pair.guest.keyDown(Keys.D); // Auto-repeat cannot revive the old held key.
        pair.host.keyDown(Keys.D);
        pair.flush();
        pair.advance(6);
        assertEquals(0, pair.host.getSession().getBlack().getVelocityX());
        assertEquals(0, pair.host.getSession().getWhite().getVelocityX());
        pair.guest.keyUp(Keys.D);
        pair.guest.keyDown(Keys.D);
        pair.flush();
        pair.advance(6);
        assertTrue(pair.host.getSession().getBlack().getVelocityX() > 0);
    }

    @Test void guestStopsPredictionButKeepsClockRunningWhenHostSnapshotsStop() {
        Pair pair = new Pair();
        pair.guest.keyDown(Keys.D);
        pair.flush();
        pair.time.set(4_000_000_000L);
        pair.guest.update(0.25f);
        var frozen = pair.guest.getSession().getBlack().snapshot();
        assertTrue(pair.guest.isInterrupted());
        pair.time.set(5_000_000_000L);
        pair.guest.keyDown(Keys.SPACE);
        pair.guest.update(0.25f);
        assertMotionEquals(frozen, pair.guest.getSession().getBlack().snapshot());
        assertEquals(295_000, pair.guest.getSession().snapshot().whiteMillis());
        assertFalse(pair.guest.isDisconnected());
    }

    @Test void suspensionStillChargesClockAndCanEndGameWithoutReplayingFlight() {
        Pair pair = new Pair(new MatchSettings(1000, 0));
        var before = pair.host.getSession().getWhite().snapshot();
        pair.time.set(5_000_000_000L);
        pair.host.pulse();
        pair.flush();
        assertTrue(pair.host.getSession().isGameOver());
        assertTrue(pair.guest.getSession().isGameOver());
        assertEquals(0, pair.host.getSession().snapshot().whiteMillis());
        assertFalse(pair.host.isInterrupted());
        assertFalse(pair.guest.isInterrupted());
        assertMotionEquals(before, pair.host.getSession().getWhite().snapshot());
    }

    @Test void heartbeatKeepsHostClockRunningWithoutRenderingAndDetectsLostPeers() {
        Pair pair = new Pair();
        pair.time.set(3_000_000_000L);
        pair.host.pulse();
        pair.flush();
        assertEquals(297, pair.guest.getSession().getClock().getRemainingSeconds(Side.WHITE));
        pair.time.set(25_000_000_000L);
        pair.guest.pulse();
        assertTrue(pair.guest.isDisconnected());
    }

    @Test void hostBumpSynchronizesDroppedPieceKnockbackAndFeedbackWithGuest() {
        Pair pair = new Pair();
        pair.press(pair.host, Keys.E);
        assertEquals(Side.WHITE, pair.guest.getSession().getCarrier());
        assertEquals(Square.E2, pair.guest.getSession().getBoardView().getHiddenPieceSquare());

        pair.host.getSession().getWhite().restore(new com.example.flappychess.model.Birb.Motion(425, 425, 0, 0));
        pair.host.getSession().getBlack().restore(new com.example.flappychess.model.Birb.Motion(455, 425, -3.6, 0));
        pair.advance(1);

        assertNull(pair.host.getSession().getCarrier());
        assertNull(pair.guest.getSession().getCarrier());
        assertEquals(Square.NONE, pair.guest.getSession().getBoardView().getHiddenPieceSquare());
        assertEquals(Piece.WHITE_PAWN, pair.guest.getSession().getBoardView().getBoard().getPiece(Square.E2));
        assertTrue(pair.guest.getSession().getHistory().isEmpty());
        assertEquals(-GameSession.BUMP_KNOCKBACK_X, pair.guest.getSession().getWhite().getVelocityX(), 1e-7);
        assertTrue(pair.guest.getSession().getWhite().isStunned());
        assertEquals(GameSession.CARRY_HIT_STOP_STEPS - 1, pair.guest.getSession().getHitStopSteps());
        assertNotNull(pair.guest.getSession().getDropReturn());
        assertEquals(pair.host.getSession().getDropReturn(), pair.guest.getSession().getDropReturn());
        assertEquals(pair.host.getSession().getLastBump(), pair.guest.getSession().getLastBump());

        var hostEvents = pair.host.getSession().snapshot().feedback();
        var guestEvents = pair.guest.getSession().snapshot().feedback();
        assertEquals(GameFeedback.Kind.BUMP_DROP, hostEvents.get(hostEvents.size() - 1).kind());
        assertEquals(hostEvents, guestEvents);

        // A stale pre-bump state packet cannot restore the dropped carry or rewind feedback.
        JsonValue stalePacket = packet("state");
        put(stalePacket, "epoch", 1);
        put(stalePacket, "sequence", 1);
        put(stalePacket, "ack", 0);
        put(stalePacket, "hostRematch", false);
        put(stalePacket, "guestRematch", false);
        put(stalePacket, "hostSwap", false);
        put(stalePacket, "guestSwap", false);
        stalePacket.addChild("state", snapshot(pair.host.getSession().snapshot()));
        pair.guest.receive(encode(stalePacket));

        int bumpCount = (int) guestEvents.stream().filter(e -> e.kind() == GameFeedback.Kind.BUMP_DROP).count();
        assertEquals(1, bumpCount);
        pair.advance(5);
        assertEquals(1, pair.guest.getSession().snapshot().feedback().stream()
                .filter(e -> e.kind() == GameFeedback.Kind.BUMP_DROP).count());
        assertFalse(pair.guest.isDisconnected());
    }

    @Test void emptyHandedBumpSynchronizesWithoutStunningEitherBird() {
        Pair pair = new Pair();
        pair.host.getSession().getWhite().restore(new com.example.flappychess.model.Birb.Motion(425, 425, 0, 0));
        pair.host.getSession().getBlack().restore(new com.example.flappychess.model.Birb.Motion(455, 425, -3.6, 0));

        pair.time.addAndGet(16_666_667);
        pair.host.update(1f / 60);
        pair.flush();

        assertEquals(pair.host.getSession().snapshot(), pair.guest.getSession().snapshot());
        assertEquals(-GameSession.EMPTY_BUMP_KNOCKBACK_X,
                pair.guest.getSession().getWhite().getVelocityX(), 1e-7);
        assertEquals(GameSession.EMPTY_BUMP_RECOIL_X,
                pair.guest.getSession().getBlack().getVelocityX(), 1e-7);
        assertEquals(GameSession.EMPTY_HIT_STOP_STEPS, pair.guest.getSession().getHitStopSteps());
        assertNull(pair.guest.getSession().getDropReturn());
        assertNotNull(pair.guest.getSession().getLastBump());
        assertFalse(pair.guest.getSession().getLastBump().dropped());
        assertFalse(pair.host.getSession().getWhite().isStunned());
        assertFalse(pair.host.getSession().getBlack().isStunned());
        assertFalse(pair.guest.getSession().getWhite().isStunned());
        assertFalse(pair.guest.getSession().getBlack().isStunned());
    }

    @Test void catchUpSnapshotKeepsRemainingBumpStunDropReturnAndCooldown() {
        Pair pair = new Pair();
        pair.press(pair.host, Keys.E);
        pair.host.getSession().getWhite().restore(new com.example.flappychess.model.Birb.Motion(425, 425, 0, 0));
        pair.host.getSession().getBlack().restore(new com.example.flappychess.model.Birb.Motion(455, 425, -3.6, 0));

        pair.time.addAndGet(250_000_000);
        pair.host.update(0.25f);
        pair.flush();

        // 15 steps at 60 Hz: 1 bump step + 4 hit-stop steps + 10 active steps.
        int activeSteps = 15 - 1 - GameSession.CARRY_HIT_STOP_STEPS;
        assertEquals(0, pair.host.getSession().getHitStopSteps());
        assertEquals(GameSession.BUMP_STUN_STEPS - activeSteps, pair.host.getSession().getWhite().getStunSteps());
        assertEquals(GameSession.BUMP_COOLDOWN_STEPS - activeSteps, pair.host.getSession().getBumpCooldown());
        assertEquals(GameSession.DROP_RETURN_STEPS - activeSteps, pair.host.getSession().getDropReturn().stepsRemaining());
        SessionSnapshot hostState = pair.host.getSession().snapshot();
        SessionSnapshot guestState = pair.guest.getSession().snapshot();
        assertEquals(hostState.fen(), guestState.fen());
        assertMotionEquals(hostState.white(), guestState.white());
        assertMotionEquals(hostState.black(), guestState.black());
        assertEquals(hostState.feedback(), guestState.feedback());
        assertEquals(hostState.hitStopSteps(), guestState.hitStopSteps());
        assertEquals(hostState.dropReturn(), guestState.dropReturn());
        assertEquals(hostState.lastBump(), guestState.lastBump());
        assertEquals(GameSession.BUMP_STUN_STEPS - activeSteps, pair.guest.getSession().getWhite().getStunSteps());
        assertEquals(0, pair.guest.getSession().getBlack().getStunSteps());
        assertEquals(GameSession.BUMP_COOLDOWN_STEPS - activeSteps, pair.guest.getSession().getBumpCooldown());
    }

    @Test void guestReplicaRespectsHitStopAndAdvancesDropReturnInLockstep() {
        Pair pair = new Pair();
        pair.press(pair.host, Keys.E);
        pair.host.getSession().getWhite().restore(new com.example.flappychess.model.Birb.Motion(425, 425, 0, 0));
        pair.host.getSession().getBlack().restore(new com.example.flappychess.model.Birb.Motion(455, 425, -3.6, 0));

        pair.time.addAndGet(16_666_667);
        pair.host.update(1f / 60);
        pair.flush();

        double guestBlackX = pair.guest.getSession().getBlack().getX();
        for (int i = 0; i < GameSession.CARRY_HIT_STOP_STEPS; i++) {
            pair.guest.update(1f / 60);
            assertEquals(guestBlackX, pair.guest.getSession().getBlack().getX(), 1e-7);
            assertEquals(GameSession.DROP_RETURN_STEPS, pair.guest.getSession().getDropReturn().stepsRemaining());
        }
        assertEquals(0, pair.guest.getSession().getHitStopSteps());
        pair.guest.update(1f / 60);
        assertTrue(pair.guest.getSession().getBlack().getX() > guestBlackX);
        assertEquals(GameSession.DROP_RETURN_STEPS - 1, pair.guest.getSession().getDropReturn().stepsRemaining());
    }

    @Test void invalidBumpTimedStateInPacketDisconnectsGuest() {
        Pair pair = new Pair();
        pair.host.keyDown(Keys.D);
        JsonValue packet = parse(pair.toGuest.peek());
        packet.get("state").get("hitStopSteps").set(GameSession.CARRY_HIT_STOP_STEPS + 1L,
                Integer.toString(GameSession.CARRY_HIT_STOP_STEPS + 1));
        pair.guest.receive(encode(packet));
        assertTrue(pair.guest.isDisconnected());
    }

    @Test void edgeClampedKnockbackKeepsBumpStunAndCooldown() {
        Pair pair = new Pair();
        pair.press(pair.host, Keys.E);
        pair.host.getSession().getWhite().restore(new com.example.flappychess.model.Birb.Motion(0, 425, 0, 0));
        pair.host.getSession().getBlack().restore(new com.example.flappychess.model.Birb.Motion(30, 425, -3.6, 0));

        pair.time.addAndGet(16_666_667);
        pair.host.update(1f / 60);
        pair.flush();

        assertEquals(0, pair.host.getSession().getWhite().getVelocityX(), 1e-7);
        assertEquals(GameSession.BUMP_STUN_STEPS, pair.host.getSession().getWhite().getStunSteps());
        assertEquals(GameSession.BUMP_COOLDOWN_STEPS, pair.host.getSession().getBumpCooldown());
        assertEquals(GameSession.CARRY_HIT_STOP_STEPS, pair.host.getSession().getHitStopSteps());
        SessionSnapshot hostState = pair.host.getSession().snapshot();
        SessionSnapshot guestState = pair.guest.getSession().snapshot();
        assertEquals(hostState.fen(), guestState.fen());
        assertMotionEquals(hostState.white(), guestState.white());
        assertMotionEquals(hostState.black(), guestState.black());
        assertEquals(hostState.feedback(), guestState.feedback());
        assertEquals(GameSession.BUMP_STUN_STEPS, pair.guest.getSession().getWhite().getStunSteps());
        assertEquals(0, pair.guest.getSession().getBlack().getStunSteps());
        assertEquals(GameSession.BUMP_COOLDOWN_STEPS, pair.guest.getSession().getBumpCooldown());
        assertEquals(GameSession.CARRY_HIT_STOP_STEPS, pair.guest.getSession().getHitStopSteps());
    }

    @Test void collisionRetainsNewerUnacknowledgedFlapForReplay() {
        Pair pair = new Pair();
        pair.host.getSession().getWhite().restore(new com.example.flappychess.model.Birb.Motion(425, 425, 0, 0));
        pair.host.getSession().getBlack().restore(new com.example.flappychess.model.Birb.Motion(455, 425, -3.6, 0));
        pair.time.addAndGet(16_666_667L);
        pair.host.update(1f / 60);
        String collision = pair.toGuest.removeLast();
        pair.toGuest.clear();

        pair.guest.update(0.05f);
        pair.guest.keyDown(Keys.SPACE);
        pair.guest.keyUp(Keys.SPACE);
        pair.guest.receive(collision);
        pair.time.addAndGet(50_000_000L);
        pair.host.pulse();
        String followingState = pair.toGuest.removeLast();
        pair.toGuest.clear();

        pair.guest.receive(followingState);
        pair.guest.update(0);

        assertTrue(pair.guest.getSession().getBlack().getVelocityY() > 4.5);
        assertFalse(pair.toHost.isEmpty());
    }

    @Test void incompatibleProtocolVersionDisconnectsWithReloadMessage() {
        Pair pair = new Pair();
        pair.host.keyDown(Keys.D);
        JsonValue packet = parse(pair.toGuest.peek());
        packet.get("version").set(PeerProtocol.VERSION - 1, Integer.toString(PeerProtocol.VERSION - 1));
        pair.guest.receive(encode(packet));
        assertTrue(pair.guest.isDisconnected());
        assertEquals("Incompatible match data. Both players should reload the game.", pair.guest.status());
    }

    @Test void protocolVersionMatchesExpectedVersion() {
        assertEquals(11, PeerMatch.protocolVersion());
        assertEquals(PeerProtocol.VERSION, PeerMatch.protocolVersion());
    }

    @Test void timeoutAgainstLoneKingResultsInDrawOnBothPeers() {
        Pair pair = new Pair(Duration.ofMillis(1000), "7k/8/8/8/8/8/R7/K7 w - - 0 1");
        pair.time.addAndGet(1_100_000_000L);
        pair.host.pulse();
        pair.guest.pulse();
        pair.flush();

        assertEquals("Draw", pair.host.getSession().getResult());
        assertEquals("Draw", pair.guest.getSession().getResult());
        assertEquals("White ran out of time", pair.host.getSession().getReason());
        assertEquals("White ran out of time", pair.guest.getSession().getReason());
        assertEquals(1, pair.host.getSession().getSeries().firstHalfPoints());
        assertEquals(1, pair.host.getSession().getSeries().secondHalfPoints());
        assertEquals(1, pair.guest.getSession().getSeries().firstHalfPoints());
        assertEquals(1, pair.guest.getSession().getSeries().secondHalfPoints());
    }

    private record DelayedWire(long dueAt, boolean toHost, String payload) { }

    private static void deliverDueWires(java.util.List<DelayedWire> wires, long now,
            PeerMatch host, PeerMatch guest, double[] maxSingleCorrection) {
        for (int round = 0; round < 10; round++) {
            var due = new java.util.ArrayList<DelayedWire>();
            for (DelayedWire wire : wires) {
                if (wire.dueAt() <= now) due.add(wire);
            }
            if (due.isEmpty()) break;
            wires.removeAll(due);
            for (DelayedWire wire : due) {
                boolean guestWasStarted = guest.isStarted();
                double beforeX = guest.getSession().getBlack().getX();
                double beforeY = guest.getSession().getBlack().getY();
                (wire.toHost() ? host : guest).receive(wire.payload());
                if (!wire.toHost() && guestWasStarted && maxSingleCorrection != null) {
                    double correction = Math.hypot(
                            guest.getSession().getBlack().getX() - beforeX,
                            guest.getSession().getBlack().getY() - beforeY);
                    maxSingleCorrection[0] = Math.max(maxSingleCorrection[0], correction);
                }
            }
        }
    }

    @Test void preAckSteeringReplaysFromItsAuthoritativePredictionBase() {
        Pair pair = new Pair();
        pair.advance(20);
        pair.guest.keyDown(Keys.D);
        for (int step = 0; step < 60; step++) {
            pair.time.addAndGet(16_666_667L);
            pair.host.update(1f / 60);
            pair.guest.update(1f / 60);
        }
        double predictedX = pair.guest.getSession().getBlack().getX();

        while (!pair.toGuest.isEmpty()) pair.guest.receive(pair.toGuest.remove());
        assertEquals(predictedX, pair.guest.getSession().getBlack().getX(), 1e-7);
        pair.guest.update(0);

        assertTrue(pair.guest.getSession().getBlack().getX() >= predictedX - 1e-7);
        assertFalse(pair.toHost.isEmpty());
    }

    @Test void queuedSnapshotsApplyOneBoundedCorrectionPerUpdate() {
        Pair pair = new Pair();
        pair.guest.getSession().getBlack().restore(
                new com.example.flappychess.model.Birb.Motion(700, 400, 0, 0));
        for (int snapshot = 0; snapshot < 20; snapshot++) {
            pair.time.addAndGet(50_000_000L);
            pair.host.pulse();
        }
        double beforeX = pair.guest.getSession().getBlack().getX();
        double beforeY = pair.guest.getSession().getBlack().getY();

        while (!pair.toGuest.isEmpty()) pair.guest.receive(pair.toGuest.remove());
        assertEquals(beforeX, pair.guest.getSession().getBlack().getX(), 1e-7);
        pair.guest.update(0);

        assertTrue(Math.hypot(pair.guest.getSession().getBlack().getX() - beforeX,
                pair.guest.getSession().getBlack().getY() - beforeY) <= 12.0 + 1e-6);
    }

    @Test void partialAcknowledgementReplaysEachFlapTransitionOnce() {
        Pair pair = new Pair();
        pair.guest.keyDown(Keys.SPACE);
        pair.guest.keyUp(Keys.SPACE);
        pair.guest.keyDown(Keys.SPACE);
        while (!pair.toHost.isEmpty()) pair.host.receive(pair.toHost.remove());
        pair.time.addAndGet(50_000_000L);
        pair.host.pulse();
        pair.guest.update(0.05f);
        pair.guest.update(1f / 60);
        pair.guest.keyUp(Keys.SPACE);
        double predictedVelocity = pair.guest.getSession().getBlack().getVelocityY();
        String acknowledgedThirdInput = pair.toGuest.removeLast();
        pair.toGuest.clear();

        pair.guest.receive(acknowledgedThirdInput);
        pair.guest.update(0);

        assertEquals(predictedVelocity, pair.guest.getSession().getBlack().getVelocityY(), 1e-7);
        assertFalse(pair.toHost.isEmpty());
    }

    @Test void secondDelayedInputBurstStartsFromCurrentReplicaState() {
        AtomicLong now = new AtomicLong(10_000_000_000L);
        long lagNanos = 300_000_000L;
        var wires = new java.util.ArrayList<DelayedWire>();
        PeerMatch host = new PeerMatch(true,
                text -> wires.add(new DelayedWire(now.get() + lagNanos, false, text)), now::get);
        PeerMatch guest = new PeerMatch(false,
                text -> wires.add(new DelayedWire(now.get() + lagNanos, true, text)), now::get);
        host.open();
        guest.open();
        for (int step = 0; step < 120 && (!host.isStarted() || !guest.isStarted()); step++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60);
            guest.update(1f / 60);
        }
        assertTrue(host.isStarted());
        assertTrue(guest.isStarted());

        guest.keyDown(Keys.D);
        for (int step = 0; step < 6; step++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60);
            guest.update(1f / 60);
        }
        guest.keyUp(Keys.D);
        for (int step = 0; step < 45; step++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60);
            guest.update(1f / 60);
        }

        double secondBurstX = guest.getSession().getBlack().getX();
        guest.keyDown(Keys.SPACE);
        guest.keyUp(Keys.SPACE);
        double minimumX = secondBurstX;
        for (int step = 0; step < 15; step++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60);
            guest.update(1f / 60);
            minimumX = Math.min(minimumX, guest.getSession().getBlack().getX());
        }

        assertTrue(minimumX >= secondBurstX - 1e-7,
                "Second burst rewound X from " + secondBurstX + " to " + minimumX);
    }

    @Test void delayedLinksKeepGuestClocksAndPredictionAlignedWithIndependentClockOrigins() {
        for (int delayMillis : new int[] {0, 100, 300, 1000}) {
            AtomicLong now = new AtomicLong(10_000_000_000L);
            long guestClockSkew = 500_000_000_000L;
            long lagNanos = delayMillis * 1_000_000L;
            var wires = new java.util.ArrayList<DelayedWire>();
            PeerMatch host = new PeerMatch(true,
                    text -> wires.add(new DelayedWire(now.get() + lagNanos, false, text)),
                    now::get, MatchSettings.minutes(5, 0));
            PeerMatch guest = new PeerMatch(false,
                    text -> wires.add(new DelayedWire(now.get() + lagNanos, true, text)),
                    () -> now.get() + guestClockSkew);
            host.open();
            guest.open();
            double[] maxSingleCorrection = {0};
            double maxGuestX = 0;
            long maxGuestClockAhead = 0;
            long maxClockGap = 0;
            boolean commanded = false;
            boolean initialFlightChecked = false;
            int timer = 0;
            for (int n = 0; n < 600; n++) {
                now.addAndGet(16_666_667L);
                deliverDueWires(wires, now.get(), host, guest, maxSingleCorrection);
                if (host.isStarted() && guest.isStarted()) {
                    if (!initialFlightChecked) {
                        assertEquals(host.getSession().getBlack().getY(),
                                guest.getSession().getBlack().getY(), 5.0, "delay=" + delayMillis + "ms");
                        initialFlightChecked = true;
                    }
                    timer++;
                    if (timer == 20) {
                        guest.keyDown(Keys.D);
                        guest.keyDown(Keys.SPACE);
                        guest.keyUp(Keys.SPACE);
                        commanded = true;
                    }
                    if (timer == 50) {
                        guest.keyUp(Keys.D);
                    }
                    host.update(1f / 60);
                    guest.update(1f / 60);
                    if (commanded) {
                        maxGuestX = Math.max(maxGuestX, guest.getSession().getBlack().getX());
                        long clockLead = guest.getSession().snapshot().whiteMillis()
                                - host.getSession().snapshot().whiteMillis();
                        maxGuestClockAhead = Math.max(maxGuestClockAhead, clockLead);
                        maxClockGap = Math.max(maxClockGap, Math.abs(clockLead));
                    }
                } else {
                    host.pulse();
                    guest.pulse();
                }
            }
            assertFalse(host.isDisconnected());
            assertFalse(guest.isDisconnected());
            assertTrue(initialFlightChecked);
            assertEquals(0L, maxGuestClockAhead, "delay=" + delayMillis + "ms");
            System.out.printf(java.util.Locale.ROOT,
                    "peer delay=%dms rtt=%dms maxClockGap=%dms maxReceiveCorrection=%.2fpx finalXGap=%.2fpx%n",
                    delayMillis, guest.getRttMillis(), maxClockGap, maxSingleCorrection[0],
                    Math.abs(host.getSession().getBlack().getX() - guest.getSession().getBlack().getX()));
            assertTrue(maxSingleCorrection[0] <= 12.0 + 1e-6,
                    "delay=" + delayMillis + "ms maxSingleCorrection=" + maxSingleCorrection[0]);
            assertTrue(maxGuestX <= 585.0 + 12.0,
                    "delay=" + delayMillis + "ms maxGuestX=" + maxGuestX);
            assertEquals(585.0, host.getSession().getBlack().getX(), 0.1);
            assertEquals(585.0, guest.getSession().getBlack().getX(), 0.1);
            assertEquals(delayMillis * 2L, guest.getRttMillis(), 20L);
            assertEquals(delayMillis, guest.getStateAgeMillis(), 20L);
            PeerMatch.ConnectionQuality expectedQuality = delayMillis == 0
                    ? PeerMatch.ConnectionQuality.GOOD
                    : delayMillis == 100
                    ? PeerMatch.ConnectionQuality.FAIR
                    : PeerMatch.ConnectionQuality.POOR;
            assertEquals(expectedQuality, guest.getConnectionQuality());
            if (expectedQuality == PeerMatch.ConnectionQuality.POOR) {
                assertTrue(guest.status().contains("Slow connection"));
                assertTrue(guest.connectionHealthLabel().startsWith("SLOW"));
            }
        }
    }

    @Test void fourSecondStateAgeKeepsReplicaClockCurrentWithoutGuestAdjudication() {
        AtomicLong now = new AtomicLong();
        long lagNanos = 4_000_000_000L;
        var wires = new java.util.ArrayList<DelayedWire>();
        PeerMatch host = new PeerMatch(true,
                text -> wires.add(new DelayedWire(now.get() + lagNanos, false, text)),
                now::get, new MatchSettings(6_000, 0));
        PeerMatch guest = new PeerMatch(false,
                text -> wires.add(new DelayedWire(now.get() + lagNanos, true, text)), now::get);
        host.open();
        guest.open();
        boolean clockAligned = false;
        boolean guestReachedZeroBeforeResult = false;
        for (int step = 0; step < 300; step++) {
            now.addAndGet(50_000_000L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(0.05f);
            guest.update(0.05f);
            if (host.isStarted() && guest.isStarted() && !clockAligned) {
                assertEquals(host.getSession().snapshot().whiteMillis(),
                        guest.getSession().snapshot().whiteMillis(), 50L);
                assertEquals(4_000L, guest.getStateAgeMillis(), 50L);
                clockAligned = true;
            }
            if (host.getSession().isGameOver() && guest.getSession().getResult() == null
                    && guest.getSession().snapshot().whiteMillis() == 0) {
                guestReachedZeroBeforeResult = true;
            }
        }

        assertTrue(clockAligned);
        assertTrue(guestReachedZeroBeforeResult);
        assertEquals(host.getSession().getResult(), guest.getSession().getResult());
        assertFalse(host.isDisconnected());
        assertFalse(guest.isDisconnected());
    }

    @Test void jitteredSnapshotsDoNotGiveClockTimeBackOrSnapGuestAcrossSquares() {
        AtomicLong now = new AtomicLong();
        var wires = new java.util.ArrayList<DelayedWire>();
        int[] outIndex = {0};
        long[] delaysMillis = {180, 240, 160, 260, 200, 220};
        PeerMatch host = new PeerMatch(true, text -> {
            long lag = delaysMillis[outIndex[0]++ % delaysMillis.length] * 1_000_000L;
            wires.add(new DelayedWire(now.get() + lag, false, text));
        }, now::get, MatchSettings.minutes(5, 0));
        PeerMatch guest = new PeerMatch(false, text -> {
            long lag = delaysMillis[outIndex[0]++ % delaysMillis.length] * 1_000_000L;
            wires.add(new DelayedWire(now.get() + lag, true, text));
        }, now::get);
        host.open();
        guest.open();
        double[] maxSingleCorrection = {0};
        long previousWhiteMillis = Long.MAX_VALUE;
        long maxClockGap = 0;
        int timer = 0;
        for (int n = 0; n < 420; n++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, maxSingleCorrection);
            if (host.isStarted() && guest.isStarted()) {
                timer++;
                if (timer == 20) {
                    guest.keyDown(Keys.D);
                    guest.keyDown(Keys.SPACE);
                    guest.keyUp(Keys.SPACE);
                }
                if (timer == 50) {
                    guest.keyUp(Keys.D);
                }
                host.update(1f / 60);
                guest.update(1f / 60);
                long currentWhiteMillis = guest.getSession().snapshot().whiteMillis();
                maxClockGap = Math.max(maxClockGap, Math.abs(currentWhiteMillis
                        - host.getSession().getClock().getRemainingMillis(Side.WHITE)));
                assertTrue(currentWhiteMillis <= previousWhiteMillis,
                        "Guest active clock backtracked from " + previousWhiteMillis + " to " + currentWhiteMillis);
                previousWhiteMillis = currentWhiteMillis;
            } else {
                host.pulse();
                guest.pulse();
            }
        }
        assertFalse(host.isDisconnected());
        assertFalse(guest.isDisconnected());
        assertTrue(maxSingleCorrection[0] <= 12.0 + 1e-6, "maxSingleCorrection=" + maxSingleCorrection[0]);
        assertEquals(host.getSession().getBlack().getX(), guest.getSession().getBlack().getX(), 1.0);
        System.out.printf(java.util.Locale.ROOT,
                "peer jitter maxClockGap=%dms maxReceiveCorrection=%.2fpx finalXGap=%.2fpx%n",
                maxClockGap, maxSingleCorrection[0],
                Math.abs(host.getSession().getBlack().getX() - guest.getSession().getBlack().getX()));
    }

    @Test void delayedGuestBoundaryDeliveryAndPromotionClockStayAuthoritative() {
        AtomicLong now = new AtomicLong();
        long lagNanos = 300_000_000L;
        var wires = new java.util.ArrayList<DelayedWire>();
        PeerMatch host = new PeerMatch(true,
                text -> wires.add(new DelayedWire(now.get() + lagNanos, false, text)),
                now::get, MatchSettings.minutes(1, 5));
        PeerMatch guest = new PeerMatch(false,
                text -> wires.add(new DelayedWire(now.get() + lagNanos, true, text)),
                now::get);
        host.open();
        guest.open();
        double[] maxSingleCorrection = {0};
        for (int n = 0; n < 60; n++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, maxSingleCorrection);
            if (host.isStarted() && guest.isStarted()) {
                host.update(1f / 60);
                guest.update(1f / 60);
            } else {
                host.pulse();
                guest.pulse();
            }
        }
        // Host completes White e2-e3 so Black (guest) has the move.
        host.getSession().getWhite().setY(625);
        host.keyDown(Keys.E);
        host.keyUp(Keys.E);
        host.getSession().getWhite().setY(525);
        host.keyDown(Keys.E);
        host.keyUp(Keys.E);
        for (int n = 0; n < 45; n++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, maxSingleCorrection);
            host.update(1f / 60);
            guest.update(1f / 60);
        }
        assertEquals(Side.BLACK, guest.getSession().getChess().getSideToMove());
        // Guest flaps down from the top boundary across the rank 8 / rank 7 border (Y=100, bird Y=75)
        // into e7, picks up the pawn, flies across the rank 7 / rank 6 border (Y=200, bird Y=175) into e6, and drops.
        guest.keyDown(Keys.SPACE);
        guest.keyUp(Keys.SPACE);
        boolean pickedUp = false;
        boolean dropped = false;
        for (int n = 0; n < 180; n++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, maxSingleCorrection);
            host.update(1f / 60);
            guest.update(1f / 60);
            double centerY = guest.getSession().getBlack().getY() + 25.0;
            if (!pickedUp && centerY >= 110 && centerY <= 190) {
                guest.keyDown(Keys.E);
                guest.keyUp(Keys.E);
                pickedUp = true;
                guest.keyDown(Keys.SPACE);
                guest.keyUp(Keys.SPACE);
            } else if (pickedUp && !dropped && centerY >= 210 && centerY <= 290) {
                guest.keyDown(Keys.E);
                guest.keyUp(Keys.E);
                dropped = true;
            }
        }
        assertTrue(pickedUp);
        assertTrue(dropped);
        assertTrue(maxSingleCorrection[0] <= 12.0 + 1e-6, "maxSingleCorrection=" + maxSingleCorrection[0]);
        assertEquals(2, host.getSession().getHistory().size());
        assertEquals("e6", host.getSession().getHistory().get(1).notation());
        assertEquals("e6", guest.getSession().getHistory().get(1).notation());
        assertEquals(Side.WHITE, guest.getSession().getChess().getSideToMove());
        assertTrue(Math.abs(guest.getSession().snapshot().blackMillis() - host.getSession().snapshot().blackMillis()) <= 20);
        assertTrue(Math.abs(guest.getSession().snapshot().whiteMillis() - host.getSession().snapshot().whiteMillis()) <= 20);
    }

    @Test void delayedGuestDoesNotSelfExpireBeforeAuthoritativeHostTimeoutArrives() {
        AtomicLong now = new AtomicLong();
        long lagNanos = 300_000_000L;
        var wires = new java.util.ArrayList<DelayedWire>();
        PeerMatch host = new PeerMatch(true,
                text -> wires.add(new DelayedWire(now.get() + lagNanos, false, text)),
                now::get, new MatchSettings(500, 0));
        PeerMatch guest = new PeerMatch(false,
                text -> wires.add(new DelayedWire(now.get() + lagNanos, true, text)),
                now::get);
        host.open();
        guest.open();
        boolean sawHostExpiredWhileGuestAwaitingResult = false;
        for (int n = 0; n < 120; n++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            if (host.isStarted() && guest.isStarted()) {
                host.update(1f / 60);
                guest.update(1f / 60);
                if (host.getSession().isGameOver() && !guest.getSession().isGameOver()) {
                    sawHostExpiredWhileGuestAwaitingResult = true;
                    assertEquals(0L, guest.getSession().snapshot().whiteMillis());
                }
            } else {
                host.pulse();
                guest.pulse();
            }
        }
        assertTrue(sawHostExpiredWhileGuestAwaitingResult);
        assertTrue(guest.getSession().isGameOver());
        assertEquals(host.getSession().getResult(), guest.getSession().getResult());
    }

    @Test void delayedPromotionChargesElapsedWaitAndAppliesIncrementWithoutClockLead() {
        AtomicLong now = new AtomicLong();
        long lagNanos = 300_000_000L;
        var wires = new java.util.ArrayList<DelayedWire>();
        String promotionFen = "k7/4P3/8/8/8/8/3p4/7K w - - 0 1";
        java.util.function.Supplier<GameSession> sessions = () -> {
            ChessGameModel model = new ChessGameModel();
            model.restorePosition(promotionFen);
            return new GameSession(model, MatchSettings.minutes(1, 5), now::get);
        };
        PeerMatch host = new PeerMatch(true,
                text -> wires.add(new DelayedWire(now.get() + lagNanos, false, text)),
                now::get, sessions);
        PeerMatch guest = new PeerMatch(false,
                text -> wires.add(new DelayedWire(now.get() + lagNanos, true, text)),
                now::get, sessions);
        host.open();
        guest.open();
        for (int n = 0; n < 45; n++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            if (host.isStarted() && guest.isStarted()) {
                host.update(1f / 60);
                guest.update(1f / 60);
            } else {
                host.pulse();
                guest.pulse();
            }
        }
        host.getSession().getWhite().setY(125);
        host.keyDown(Keys.E);
        host.keyUp(Keys.E);
        host.getSession().getWhite().setY(25);
        host.keyDown(Keys.E);
        host.keyUp(Keys.E);
        for (int n = 0; n < 60; n++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60);
            guest.update(1f / 60);
        }
        assertTrue(guest.getSession().getChess().hasPendingPromotion());
        assertTrue(Math.abs(guest.getSession().snapshot().whiteMillis() - host.getSession().snapshot().whiteMillis()) <= 20);
        host.keyDown(Keys.Q);
        host.keyUp(Keys.Q);
        for (int n = 0; n < 30; n++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60);
            guest.update(1f / 60);
        }
        assertFalse(guest.getSession().getChess().hasPendingPromotion());
        assertEquals(Piece.WHITE_QUEEN, guest.getSession().getBoardView().getBoard().getPiece(Square.E8));
        assertTrue(guest.getSession().snapshot().whiteMillis() > 60_000);
        assertEquals(host.getSession().snapshot().whiteMillis(), guest.getSession().snapshot().whiteMillis());
        assertTrue(Math.abs(guest.getSession().snapshot().blackMillis() - host.getSession().snapshot().blackMillis()) <= 20);
    }

    @Test void burstDeliveredGuestCommandsKeepTheirSpacingAcrossASquareBoundary() {
        Pair pair = new Pair();
        pair.press(pair.host, Keys.E);
        pair.host.getSession().getWhite().setY(425);
        pair.press(pair.host, Keys.E);
        assertEquals(Side.BLACK, pair.host.getSession().getChess().getSideToMove());
        // Bird centre (395, 150) is on d7, five pixels left of the e-file.
        var start = new com.example.flappychess.model.Birb.Motion(370, 125, 0, 0);
        pair.host.getSession().getBlack().restore(start);
        pair.guest.getSession().getBlack().restore(start);

        pair.guest.keyDown(Keys.D);
        for (int step = 0; step < 12; step++) {
            pair.time.addAndGet(16_666_667L);
            pair.host.update(1f / 60);
            pair.guest.update(1f / 60);
            pair.toGuest.clear();
        }
        // The guest saw its bird cross into e7 before picking up 200 ms after steering.
        assertEquals(Square.E7, birdSquare(pair.guest.getSession().getBlack()));
        pair.guest.keyDown(Keys.E);
        pair.guest.keyUp(Keys.E);
        // An ordered backlog releases steering and pickup to the host together.
        while (!pair.toHost.isEmpty()) pair.host.receive(pair.toHost.remove());
        pair.toGuest.clear();
        pair.advance(15);

        assertEquals(Side.BLACK, pair.host.getSession().getCarrier());
        assertEquals(Square.E7, pair.host.getSession().getBoardView().getHiddenPieceSquare());
        assertEquals(Square.E7, pair.guest.getSession().getBoardView().getHiddenPieceSquare());
    }

    @Test void scheduledGuestCommandsNeverRunBeforeArrivalOrBeyondTheBacklogBound() {
        Pair pair = new Pair();
        pair.advance(120);
        pair.guest.keyDown(Keys.D);
        pair.guest.keyUp(Keys.D);
        String press = pair.toHost.remove();
        JsonValue release = parse(pair.toHost.remove());
        long pressSentAt = parse(press).getLong("sentAt");
        long claimed = pressSentAt + 10_000_000_000L; // A guest claims a ten-second gap.
        release.get("sentAt").set(claimed, Long.toString(claimed));

        BirbController.InputState idle = pair.host.getSession().getControls(Side.BLACK).snapshotInput();
        assertFalse(idle.right());
        pair.host.receive(press);
        pair.host.receive(encode(release));
        assertTrue(pair.host.getSession().getControls(Side.BLACK).snapshotInput().right());
        for (int step = 0; step < 14; step++) {
            pair.time.addAndGet(16_666_667L);
            pair.host.pulse();
            assertTrue(pair.host.getSession().getControls(Side.BLACK).snapshotInput().right(), "step " + step);
        }
        pair.time.addAndGet(16_666_667L);
        pair.host.pulse();
        assertFalse(pair.host.getSession().getControls(Side.BLACK).snapshotInput().right());

        // Out-of-order guest timestamps cannot postpone a command either.
        pair.guest.keyDown(Keys.A);
        pair.guest.keyUp(Keys.A);
        String left = pair.toHost.remove();
        JsonValue leftRelease = parse(pair.toHost.remove());
        long earlier = parse(left).getLong("sentAt") - 1_000_000_000L;
        leftRelease.get("sentAt").set(earlier, Long.toString(earlier));
        pair.host.receive(left);
        assertTrue(pair.host.getSession().getControls(Side.BLACK).snapshotInput().left());
        pair.host.receive(encode(leftRelease));
        assertFalse(pair.host.getSession().getControls(Side.BLACK).snapshotInput().left());
        assertFalse(pair.host.isDisconnected());
    }

    @Test void scheduledInputOverflowResetsGuestInputWithoutHoldingADroppedRelease() {
        Pair pair = new Pair();
        pair.guest.keyDown(Keys.D);
        for (int step = 0; step < 12; step++) {
            pair.time.addAndGet(16_666_667L);
            pair.host.update(1f / 60);
            pair.guest.update(1f / 60);
            pair.toGuest.clear();
        }
        pair.guest.keyDown(Keys.E);
        pair.guest.keyUp(Keys.E);
        for (int input = 0; input < 30; input++) {
            pair.guest.keyDown(Keys.A);
            pair.guest.keyUp(Keys.A);
        }
        pair.guest.keyDown(Keys.SPACE);
        pair.guest.keyDown(Keys.A);
        pair.guest.keyUp(Keys.A);
        while (!pair.toHost.isEmpty()) pair.host.receive(pair.toHost.remove());

        pair.flush();
        assertNull(pair.host.getSession().getCarrier());
        assertEquals(new BirbController.InputState(false, false, false),
                pair.host.getSession().getControls(Side.BLACK).snapshotInput());
        assertEquals(new BirbController.InputState(false, false, false),
                pair.guest.getSession().getControls(Side.BLACK).snapshotInput());
        pair.advance(20);
        assertEquals(new BirbController.InputState(false, false, false),
                pair.host.getSession().getControls(Side.BLACK).snapshotInput());
        pair.guest.keyDown(Keys.A);
        pair.guest.keyUp(Keys.A);
        pair.flush();
        assertEquals(new BirbController.InputState(false, false, false),
                pair.host.getSession().getControls(Side.BLACK).snapshotInput());
        assertFalse(pair.host.isDisconnected());
        assertFalse(pair.guest.isDisconnected());
    }

    @Test void delayedCollisionAdoptsTheAgeProjectedAuthoritativeState() {
        AtomicLong now = new AtomicLong(10_000_000_000L);
        long lagNanos = 1_000_000_000L;
        var wires = new java.util.ArrayList<DelayedWire>();
        PeerMatch host = new PeerMatch(true,
                text -> wires.add(new DelayedWire(now.get() + lagNanos, false, text)), now::get);
        PeerMatch guest = new PeerMatch(false,
                text -> wires.add(new DelayedWire(now.get() + lagNanos, true, text)), now::get);
        host.open();
        guest.open();
        for (int step = 0; step < 360; step++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60);
            guest.update(1f / 60);
        }
        assertTrue(host.isStarted() && guest.isStarted());

        host.getSession().getWhite().restore(new com.example.flappychess.model.Birb.Motion(425, 625, 0, 0));
        host.keyDown(Keys.E);
        host.keyUp(Keys.E);
        assertEquals(Side.WHITE, host.getSession().getCarrier());
        host.getSession().getWhite().restore(new com.example.flappychess.model.Birb.Motion(425, 425, 0, 0));
        host.getSession().getBlack().restore(new com.example.flappychess.model.Birb.Motion(455, 425, -3.6, 0));
        int received = 0;
        boolean adopted = false;
        double projectedWhiteY = -1;
        for (int step = 0; step < 120 && received < 20; step++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60);
            if (!adopted && guest.getSession().getLastBump() != null) {
                adopted = true;
                // The collision happened a second ago; the guest adopts where it is now.
                assertEquals(0, guest.getSession().getHitStopSteps());
                assertEquals(0, guest.getSession().getWhite().getStunSteps());
                assertNull(guest.getSession().getDropReturn());
                assertEquals(host.getSession().getWhite().getX(), guest.getSession().getWhite().getX(), 4.0);
                assertEquals(host.getSession().getWhite().getY(), guest.getSession().getWhite().getY(), 4.0);
                projectedWhiteY = guest.getSession().getWhite().getY();
                assertEquals(host.getSession().getBlack().getX(), guest.getSession().getBlack().getX(), 4.0);
                assertEquals(host.getSession().getBlack().getY(), guest.getSession().getBlack().getY(), 4.0);
            }
            double beforeX = guest.getSession().getBlack().getX();
            guest.update(1f / 60);
            if (adopted) {
                received++;
                assertEquals(0, guest.getSession().getHitStopSteps(), "late hit-stop after " + received);
                assertNotEquals(beforeX, guest.getSession().getBlack().getX(), "frozen after " + received);
                assertTrue(guest.getSession().getWhite().getY() >= projectedWhiteY);
                assertEquals(host.getSession().getBlack().getX(), guest.getSession().getBlack().getX(), 4.0);
            }
        }
        assertTrue(adopted);
        assertEquals(1, host.getSession().getFeedback().events().stream()
                .filter(event -> event.kind() == GameFeedback.Kind.BUMP_DROP).count());
        assertFalse(guest.isDisconnected());
    }

    @Test void delayedRecoverySnapshotAdoptsTheAgeProjectedAuthoritativeState() {
        AtomicLong now = new AtomicLong(10_000_000_000L);
        long lagNanos = 1_000_000_000L;
        boolean[] dropToGuest = {false};
        var wires = new java.util.ArrayList<DelayedWire>();
        PeerMatch host = new PeerMatch(true, text -> {
            if (!dropToGuest[0]) wires.add(new DelayedWire(now.get() + lagNanos, false, text));
        }, now::get);
        PeerMatch guest = new PeerMatch(false,
                text -> wires.add(new DelayedWire(now.get() + lagNanos, true, text)), now::get);
        host.open();
        guest.open();
        for (int step = 0; step < 360; step++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60);
            guest.update(1f / 60);
        }
        // The guest stops hearing the host long enough to pause its own flight.
        dropToGuest[0] = true;
        for (int step = 0; step < 300; step++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60);
            guest.update(1f / 60);
        }
        assertTrue(guest.isInterrupted());
        assertFalse(host.isInterrupted());
        host.getSession().getWhite().restore(new com.example.flappychess.model.Birb.Motion(425, 425, 0, 0));
        host.getSession().getBlack().restore(new com.example.flappychess.model.Birb.Motion(455, 425, -3.6, 0));
        dropToGuest[0] = false;
        boolean recovered = false;
        for (int step = 0; step < 120 && !recovered; step++) {
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60);
            recovered = !guest.isInterrupted();
            if (!recovered) guest.update(1f / 60);
        }
        assertNotNull(guest.getSession().getLastBump());
        assertEquals(host.getSession().getWhite().getX(), guest.getSession().getWhite().getX(), 5.0);
        assertEquals(host.getSession().getWhite().getY(), guest.getSession().getWhite().getY(), 5.0);
        // The recovery snapshot is a second old; the guest resumes where its bird is now,
        // and later snapshots keep mapping onto that projected timeline.
        for (int step = 0; step < 90; step++) {
            assertEquals(host.getSession().getBlack().getX(), guest.getSession().getBlack().getX(), 5.0, "step " + step);
            assertEquals(host.getSession().getBlack().getY(), guest.getSession().getBlack().getY(), 5.0, "step " + step);
            now.addAndGet(16_666_667L);
            deliverDueWires(wires, now.get(), host, guest, null);
            host.update(1f / 60);
            guest.update(1f / 60);
        }
        assertFalse(guest.isDisconnected());
    }

    private static Square birdSquare(com.example.flappychess.model.Birb bird) {
        return com.example.flappychess.view.ChessBoardView.squareForPoint(bird.getX() + 25, bird.getY() + 25);
    }

    @Test void invalidTimingEchoInStatePacketDisconnectsGuest() {
        Pair pair = new Pair();
        pair.host.keyDown(Keys.D);
        JsonValue packet = parse(pair.toGuest.peek());
        packet.get("echoSentAt").set(1_000_000L, "1000000");
        pair.guest.receive(encode(packet));
        assertTrue(pair.guest.isDisconnected());
    }

    @Test void postgameShowsBothRematchChoicesFromEachPlayersView() {
        Pair pair = new Pair(new MatchSettings(1000, 0));
        assertNull(Postgame.of(pair.guest.getSession(), pair.guest.rematch()));
        pair.advance(61);
        Postgame host = Postgame.of(pair.host.getSession(), pair.host.rematch());
        Postgame guest = Postgame.of(pair.guest.getSession(), pair.guest.rematch());
        assertTrue(host.online());
        assertEquals("Black wins", host.result());
        assertEquals("White ran out of time", guest.reason());
        assertEquals("YOU 0-1 OPP", host.score(), "Scores are shown in the viewer's own order");
        assertEquals("YOU 1-0 OPP", guest.score());
        assertEquals("me 0-1 opponent", host.shareScore());
        assertEquals("me 1-0 opponent", guest.shareScore());
        assertEquals(Postgame.Choice.NONE, host.own());
        assertEquals("YOU: DECIDING", host.choiceLabel(true));
        assertEquals("OPPONENT: DECIDING", guest.choiceLabel(false));

        pair.host.requestRematch(true);
        pair.flush();
        host = Postgame.of(pair.host.getSession(), pair.host.rematch());
        guest = Postgame.of(pair.guest.getSession(), pair.guest.rematch());
        assertEquals(Postgame.Choice.SWAP, host.own());
        assertTrue(host.waiting());
        assertEquals("OPPONENT: SWAP COLORS", guest.choiceLabel(false), "The guest sees what the host chose");
        assertFalse(guest.waiting());
        assertEquals("Swap requested. Waiting for the other player...", pair.host.status());
        assertEquals("Your opponent wants a rematch with colors swapped. Press X to accept.", pair.guest.status());

        pair.press(pair.guest, Keys.R);
        host = Postgame.of(pair.host.getSession(), pair.host.rematch());
        guest = Postgame.of(pair.guest.getSession(), pair.guest.rematch());
        assertEquals("OPPONENT: PLAY AGAIN", host.choiceLabel(false), "The host sees the guest's different choice");
        assertEquals("YOU: PLAY AGAIN", guest.choiceLabel(true));
        assertTrue(host.waiting());
        assertTrue(guest.waiting());
        assertTrue(pair.host.getSession().isGameOver(), "Different choices never start a round");
        assertEquals("Rematch choices differ. R keeps colors; X swaps. Choose the same option.", pair.guest.status());

        pair.press(pair.guest, Keys.X);
        assertFalse(pair.host.getSession().isGameOver());
        assertEquals(2, pair.guest.getSession().getSeries().round());
        assertEquals(new PeerMatch.Rematch(false, false, false, false, false), pair.guest.rematch(),
                "A new round clears both choices");
        assertEquals(Side.WHITE, pair.guest.getOwnSide());
    }

    @Test void touchPeersSeeTheirRolesAndVotesOnEitherColor() {
        Pair pair = new Pair(Duration.ofSeconds(1), null);
        for (int round = 1; round <= 2; round++) {
            assertEquals("You are the room creator", pair.host.status(true));
            assertEquals("You are the room guest", pair.guest.status(true));
            assertTrue(pair.host.status().contains("A/D"));
            assertTrue(pair.guest.status().contains("E/Enter"));
            assertEquals(round == 1 ? Side.WHITE : Side.BLACK, pair.host.getOwnSide());
            pair.advance(61);
            pair.host.requestRematch(true);
            pair.flush();
            assertEquals("OPPONENT: SWAP COLORS", pair.guest.status(true));
            pair.guest.requestRematch(false);
            pair.flush();
            assertEquals("Rematch choices differ.", pair.host.status(true));
            assertEquals("Rematch choices differ.", pair.guest.status(true));
            pair.guest.requestRematch(true);
            pair.flush();
        }
        Pair delayed = new Pair();
        delayed.time.addAndGet(600_000_000L);
        assertTrue(delayed.guest.status(true).startsWith("Slow connection"));
        delayed.time.addAndGet(3_000_000_000L);
        delayed.guest.pulse();
        assertTrue(delayed.guest.status(true).contains("Host interrupted"));
        delayed.guest.disconnect("left");
        assertEquals("left", delayed.guest.status(true));
    }

    @Test void rematchStatusKeepsTheShippedWording() {
        Pair pair = new Pair(new MatchSettings(1000, 0));
        pair.advance(61);
        pair.press(pair.guest, Keys.R);
        assertEquals("Rematch requested. Waiting for the other player...", pair.guest.status());
        assertEquals("Your opponent wants a rematch. Press R to accept.", pair.host.status());
    }
}
