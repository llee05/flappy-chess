package com.example.flappychess.controller;

import com.badlogic.gdx.Input.Keys;
import com.example.flappychess.model.Birb;
import com.example.flappychess.model.SoloSettings;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static com.example.flappychess.controller.FlightSchool.Drill.*;
import static com.example.flappychess.controller.FlightSchool.Stage.*;
import static org.junit.jupiter.api.Assertions.*;

/** End-to-end drill exercises use real flight and legal delivery, without moving live birds. */
class FlightDrillsTest {
    private static final float STEP = 1f / 60;
    private FlightSchool school(FlightSchool.Drill drill, Side side) {
        FlightSchool school = new FlightSchool(() -> 0L);
        school.select(drill);
        if (side == Side.BLACK) school.flip();
        return school;
    }
    private void press(FlightSchool school, int key) { school.keyDown(key); school.keyUp(key); }
    private void steps(FlightSchool school, int count) { for (int i = 0; i < count; i++) school.update(STEP); }
    private Birb bird(FlightSchool school) {
        return school.getSide() == Side.WHITE ? school.getSession().getWhite() : school.getSession().getBlack();
    }
    private void fly(FlightSchool school, Square destination) {
        GameSession game = school.getSession();
        BirdPilot pilot = new BirdPilot(game, school.getSide(), SoloSettings.Level.HARD);
        for (int i = 0; i < 1200; i++) {
            if (pilot.flyTo(destination) && !bird(school).isStunned() && game.getHitStopSteps() == 0) {
                pilot.release();
                return;
            }
            school.update(STEP);
            assertFalse(school.isFinished(), () -> school.title() + ": " + school.instruction());
        }
        fail("Did not reach " + destination + ": " + bird(school).snapshot());
    }
    private void deliver(FlightSchool school, Square destination) {
        fly(school, destination);
        press(school, Keys.E); // Either keyboard layout owns the training bird, for both colors.
    }
    private void assertFrozen(FlightSchool school) {
        var white = school.getSession().getWhite().snapshot();
        var black = school.getSession().getBlack().snapshot();
        press(school, Keys.SPACE);
        steps(school, 60);
        assertEquals(white, school.getSession().getWhite().snapshot());
        assertEquals(black, school.getSession().getBlack().snapshot());
    }
    private void assertFreshRetry(FlightSchool school, FlightSchool.Stage expected) {
        GameSession previous = school.getSession();
        press(school, Keys.R);
        assertNotSame(previous, school.getSession());
        assertEquals(expected, school.getStage());
        assertTrue(school.getSession().getHistory().isEmpty());
        assertNull(school.getSession().getLastBump());
        assertEquals(0, bird(school).getDashCooldown());
        assertFalse(bird(school).isStunned());
        assertFalse(school.isFinished());
    }

    @ParameterizedTest @EnumSource(Side.class)
    void aPlayerCanFlyAllSixChessMovesAndRetryTheWholeLesson(Side side) {
        FlightSchool school = school(MOVES, side);
        Square[] destinations = side == Side.WHITE
                ? new Square[] {Square.E3, Square.F4, Square.E4, Square.D3, Square.D4, Square.D3}
                : new Square[] {Square.E6, Square.F5, Square.E5, Square.D6, Square.D5, Square.D6};
        for (int piece = 0; piece < destinations.length; piece++) {
            assertEquals(piece, school.getPieceLeg());
            fly(school, school.target());
            press(school, Keys.E);
            assertEquals(side, school.getSession().getCarrier());
            deliver(school, destinations[piece]);
        }
        assertTrue(school.offersMatchSteps());
        press(school, Keys.R);
        assertEquals(MOVE_PAWN, school.getStage());
        assertEquals(side, school.getSide());
        assertFalse(school.isScored());
    }

    @ParameterizedTest @EnumSource(Side.class)
    void dashRequiresTimingAtTheMarkedSquareAndRetriesImmediately(Side side) {
        FlightSchool school = school(FlightSchool.Drill.DASH, side);
        school.keyDown(Keys.D);
        steps(school, 30);
        press(school, Keys.S);
        steps(school, 12);
        assertTrue(school.isComplete());
        assertFrozen(school);
        assertFreshRetry(school, FlightSchool.Stage.DASH);
        school.keyDown(Keys.D);
        press(school, Keys.S); // Too early: the burst ends before the marked square.
        steps(school, 60);
        assertEquals(FAILED, school.getStage());
        assertFrozen(school);
        assertFreshRetry(school, FlightSchool.Stage.DASH);
        school.keyDown(Keys.D);
        steps(school, 60); // Ordinary travel cannot pass the timing exercise.
        assertEquals(FAILED, school.getStage());
    }

    @ParameterizedTest @EnumSource(Side.class)
    void heavyDrillLegallyDeliversBothRookAndQueenWithRealWeight(Side side) {
        FlightSchool school = school(WEIGHT, side);
        Square target = side == Side.WHITE ? Square.F2 : Square.F7;
        for (Birb.Weight weight : new Birb.Weight[] {Birb.Weight.ROOK, Birb.Weight.QUEEN}) {
            assertEquals(weight == Birb.Weight.ROOK ? HEAVY_ROOK : HEAVY_QUEEN, school.getStage());
            if (weight == Birb.Weight.QUEEN) {
                String queen = school.text("weight.queen.instruction").replace("{origin}", side == Side.WHITE ? "D2" : "D7")
                        .replace("{target}", target.name());
                assertEquals(queen, school.instruction());
                assertEquals(queen, school.touchInstruction());
            }
            press(school, Keys.E);
            assertEquals(weight, bird(school).getWeight());
            deliver(school, target);
        }
        assertTrue(school.isComplete());
        assertEquals(Birb.Weight.NONE, bird(school).getWeight());
        assertEquals(target, school.getSession().getHistory().get(0).to());
        assertFrozen(school);
        assertFreshRetry(school, HEAVY_ROOK);
    }

    @ParameterizedTest @EnumSource(Side.class)
    void recoveryRequiresRealBumpDropStunAndLegalRedelivery(Side side) {
        FlightSchool school = school(RECOVERY, side);
        GameSession game = school.getSession();
        assertEquals(side, game.getCarrier());
        steps(school, 2);
        assertEquals(RECOVER, school.getStage());
        assertTrue(game.getLastBump().dropped());
        assertTrue(bird(school).isStunned());
        assertNull(game.getCarrier());
        assertEquals(Birb.Weight.NONE, bird(school).getWeight());
        press(school, Keys.E);
        assertNull(game.getCarrier());
        fly(school, side == Side.WHITE ? Square.D2 : Square.D7);
        press(school, Keys.E);
        assertEquals(side, game.getCarrier());
        deliver(school, side == Side.WHITE ? Square.D3 : Square.D6);
        assertTrue(school.isComplete());
        assertEquals(1, game.getHistory().size());
        assertFrozen(school);
        assertFreshRetry(school, TAKE_BUMP);
        assertEquals(side, school.getSession().getCarrier());
    }

    @ParameterizedTest @EnumSource(Side.class)
    void emptyBumpAfterCancellingCargoCannotCountAsRecovery(Side side) {
        FlightSchool school = school(RECOVERY, side);
        GameSession game = school.getSession();
        String instruction = school.instruction();
        String touchInstruction = school.touchInstruction();
        press(school, Keys.E);
        assertNull(game.getCarrier());
        steps(school, 2);
        assertNotNull(game.getLastBump());
        assertFalse(game.getLastBump().dropped());
        assertFalse(bird(school).isStunned());
        assertEquals(TAKE_BUMP, school.getStage());
        assertEquals(instruction, school.instruction());
        assertEquals(touchInstruction, school.touchInstruction());
        fly(school, side == Side.WHITE ? Square.D2 : Square.D7);
        press(school, Keys.E);
        assertEquals(side, game.getCarrier());
        deliver(school, side == Side.WHITE ? Square.D3 : Square.D6);
        assertFalse(game.getLastBump().dropped());
        assertEquals(1, game.getHistory().size());
        assertEquals(FAILED, school.getStage());
        assertFrozen(school);
        assertFreshRetry(school, TAKE_BUMP);
        assertEquals(side, school.getSession().getCarrier());
    }

    @ParameterizedTest @EnumSource(Side.class)
    void defendFailsOnRamButCanEvadeAndDeliverAfterItPasses(Side side) {
        FlightSchool school = school(DEFEND, side);
        steps(school, 60);
        assertEquals(FAILED, school.getStage());
        assertNotNull(school.getSession().getLastBump());
        assertFrozen(school);
        assertFreshRetry(school, EVADE);
        press(school, Keys.SPACE);
        steps(school, 60);
        assertEquals(DELIVER, school.getStage());
        assertNull(school.getSession().getLastBump());
        assertEquals(side, school.getSession().getCarrier());
        deliver(school, side == Side.WHITE ? Square.D3 : Square.D6);
        assertTrue(school.isComplete());
        assertFrozen(school);
        assertFreshRetry(school, EVADE);
    }

    @ParameterizedTest @EnumSource(Side.class)
    void cancellingCargoAndWrongLegalDeliveriesCannotCompleteDrills(Side side) {
        FlightSchool school = school(DEFEND, side);
        press(school, Keys.E);
        assertEquals(FAILED, school.getStage());
        assertFreshRetry(school, EVADE);

        school.select(WEIGHT);
        press(school, Keys.E);
        deliver(school, side == Side.WHITE ? Square.E2 : Square.E7);
        assertEquals(FAILED, school.getStage());
        assertEquals(1, school.getSession().getHistory().size());
        assertFreshRetry(school, HEAVY_ROOK);

        // An illegal chess drop keeps the cargo and remains recoverable.
        press(school, Keys.E);
        fly(school, side == Side.WHITE ? Square.E3 : Square.E6);
        press(school, Keys.E);
        assertEquals(HEAVY_ROOK, school.getStage());
        assertEquals(side, school.getSession().getCarrier());
        assertTrue(school.getSession().getHistory().isEmpty());
    }

    @Test void crossingOnTheLastDashStepCountsAndCatchUpStopsAtTheOutcome() {
        FlightSchool school = school(FlightSchool.Drill.DASH, Side.WHITE);
        school.keyDown(Keys.D);
        steps(school, 28);
        press(school, Keys.S);
        school.update(.25f);
        assertTrue(school.isComplete());
        assertEquals(0, bird(school).getDashSteps());
        assertTrue(bird(school).getX() >= 275 && bird(school).getX() < 283);
        assertFrozen(school);
    }

    @Test void scriptedRamAndFailureAreIndependentOfRenderRate() {
        for (float delta : new float[] {1f / 30, 1f / 60, 1f / 144, .25f}) {
            FlightSchool school = school(DEFEND, Side.WHITE);
            for (int i = 0; i < Math.ceil(2 / delta); i++) school.update(delta);
            assertEquals(FAILED, school.getStage());
            assertNotNull(school.getSession().getLastBump());
            assertTrue(school.getSession().getWhite().isStunned());
            assertFrozen(school);
        }
    }

    @Test void entrySelectionRetryAndGravitySwitchAreUntimedAndReleaseHeldInput() {
        AtomicLong time = new AtomicLong();
        FlightSchool school = new FlightSchool(time::get);
        for (FlightSchool.Drill drill : FlightSchool.Drill.values()) {
            school.select(drill);
            assertEquals(drill, school.getDrill());
            assertFalse(school.title().isBlank());
            assertFalse(school.instruction().isBlank());
            assertFalse(school.touchInstruction().isBlank());
            time.addAndGet(Duration.ofHours(1).toNanos());
            school.update(0);
            assertFalse(school.getSession().isTimed());
            assertFalse(school.getSession().isGameOver());
            school.keyDown(Keys.D);
            press(school, Keys.R);
            assertEquals(0, bird(school).getVelocityX());
            press(school, Keys.F);
            assertEquals(drill == DELIVERIES ? Side.WHITE : Side.BLACK, school.getSide());
            press(school, Keys.F);
        }
        press(school, Keys.NUM_2);
        assertEquals(FlightSchool.Drill.DASH, school.getDrill());
        press(school, Keys.TAB);
        assertEquals(WEIGHT, school.getDrill());
    }

    @Test void drillOutcomesAndPositionsAreIndependentOfRenderRate() {
        for (float delta : new float[] {1f / 30, 1f / 60, 1f / 144, .25f}) {
            FlightSchool school = school(FlightSchool.Drill.DASH, Side.WHITE);
            school.keyDown(Keys.D);
            for (int i = 0; i < Math.round(.5f / delta); i++) school.update(delta);
            press(school, Keys.S);
            for (int i = 0; i < Math.ceil(.5f / delta); i++) school.update(delta);
            assertTrue(school.isComplete(), "render delta=" + delta);
            assertTrue(bird(school).isDashing());
            assertTrue(bird(school).getX() >= 275 && bird(school).getX() < 283);
        }
    }

    @ParameterizedTest @EnumSource(Side.class)
    void movesLessonIsFlownWithNormalPhysicsForEveryPiece(Side side) {
        FlightSchool school = school(MOVES, side);
        for (int leg = 0; leg < 6; leg++) {
            assertEquals(leg, school.getPieceLeg());
            Square origin = school.target();
            deliver(school, origin);
            assertEquals(side, school.getSession().getCarrier(), "picked up the " + school.getStage());
            // The nearest legal square, reached by real flaps and steering through the session.
            Square target = school.getSession().getBoardView().getLegalTargets().stream()
                    .min(java.util.Comparator.comparingInt(square -> Math.abs(square.getFile().ordinal() - origin.getFile().ordinal())
                            + Math.abs(square.getRank().ordinal() - origin.getRank().ordinal())))
                    .orElseThrow();
            GameSession before = school.getSession();
            fly(school, target);
            press(school, Keys.ENTER);
            if (leg < 5) assertNotSame(before, school.getSession(), school.title());
        }
        assertTrue(school.isComplete());
        assertFalse(school.getSession().isTimed());
        assertFrozen(school);
        assertFreshRetry(school, MOVE_PAWN);
    }
}
