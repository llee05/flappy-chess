package com.example.flappychess.controller;

import com.badlogic.gdx.Input.Keys;
import com.example.flappychess.model.Birb;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static com.example.flappychess.controller.FlightSchool.Stage.*;
import static org.junit.jupiter.api.Assertions.*;

class FlightSchoolTest {
    private void press(FlightSchool school, int key) { school.keyDown(key); school.keyUp(key); }
    private void over(Birb bird, Square square) {
        bird.restore(new Birb.Motion(square.getFile().ordinal() * 100 + 25,
                (7 - square.getRank().ordinal()) * 100 + 25, 0, 0));
    }

    @Test void lessonNeverChargesTimeAndUsesBothGravityDirections() {
        AtomicLong time = new AtomicLong();
        FlightSchool school = new FlightSchool(time::get);
        time.set(Duration.ofHours(1).toNanos());
        press(school, Keys.SPACE);
        press(school, Keys.UP);
        school.update(1f / 60);
        assertTrue(school.getSession().getWhite().getVelocityY() < 0);
        assertTrue(school.getSession().getBlack().getVelocityY() > 0);
        assertFalse(school.getSession().isTimed());
        assertFalse(school.getSession().isGameOver());
        assertEquals(300, school.getSession().getClock().getRemainingSeconds(Side.WHITE));
    }

    @Test void bothDeliveriesCompleteTheLessonAndFreezeItsBirds() {
        FlightSchool school = new FlightSchool(() -> 0L);
        GameSession game = school.getSession();
        assertEquals(WHITE_FLY, school.getStage());
        over(game.getWhite(), Square.E2);
        school.update(0);
        assertEquals(WHITE_PICKUP, school.getStage());
        press(school, Keys.E);
        assertEquals(WHITE_DELIVER, school.getStage());
        over(game.getWhite(), Square.E4);
        press(school, Keys.E);
        assertEquals(BLACK_FLY, school.getStage());
        assertEquals(Piece.WHITE_PAWN, game.getBoardView().getBoard().getPiece(Square.E4));
        over(game.getBlack(), Square.D7);
        school.update(0);
        assertEquals(BLACK_PICKUP, school.getStage());
        press(school, Keys.ENTER);
        assertEquals(BLACK_DELIVER, school.getStage());
        over(game.getBlack(), Square.D6);
        press(school, Keys.ENTER);
        assertTrue(school.isComplete());
        assertEquals(2, game.getHistory().size());
        Birb.Motion stopped = game.getBlack().snapshot();
        press(school, Keys.UP);
        school.update(1);
        assertEquals(stopped, game.getBlack().snapshot());
    }

    @Test void passingThePawnWithoutPickingItUpRestoresFlightGuidanceForEitherPlayer() {
        FlightSchool school = new FlightSchool(() -> 0L);
        GameSession game = school.getSession();
        for (Side side : Side.values()) {
            boolean white = side == Side.WHITE;
            Square origin = white ? Square.E2 : Square.D7;
            Square destination = white ? Square.E3 : Square.D6;
            Birb bird = white ? game.getWhite() : game.getBlack();
            int pick = white ? Keys.E : Keys.ENTER;
            over(bird, origin);
            school.update(0);
            assertEquals(white ? WHITE_PICKUP : BLACK_PICKUP, school.getStage());
            over(bird, destination);
            school.update(0);
            assertEquals(white ? WHITE_FLY : BLACK_FLY, school.getStage());
            assertEquals(origin, school.target());
            press(school, pick);
            assertNull(game.getCarrier());
            over(bird, origin);
            press(school, pick);
            over(bird, destination);
            press(school, pick);
        }
        assertTrue(school.isComplete());
    }

    @Test void invalidDropsAndCancellationRemainRecoverable() {
        FlightSchool school = new FlightSchool(() -> 0L);
        GameSession game = school.getSession();
        over(game.getWhite(), Square.E2);
        press(school, Keys.E);
        over(game.getWhite(), Square.F4);
        press(school, Keys.E);
        assertEquals(WHITE_DELIVER, school.getStage());
        assertEquals(Side.WHITE, game.getCarrier());
        over(game.getWhite(), Square.E2);
        press(school, Keys.E);
        assertEquals(WHITE_PICKUP, school.getStage());
        assertNull(game.getCarrier());
        press(school, Keys.E);
        over(game.getWhite(), Square.E3);
        press(school, Keys.E);
        assertEquals(BLACK_FLY, school.getStage());
    }

    @Test void bumpDuringDeliveryReturnsPawnAndAllowsRecovery() {
        FlightSchool school = new FlightSchool(() -> 0L);
        GameSession game = school.getSession();
        over(game.getWhite(), Square.E2);
        school.update(0);
        press(school, Keys.E);
        assertEquals(WHITE_DELIVER, school.getStage());

        over(game.getWhite(), Square.E3);
        game.getBlack().restore(new Birb.Motion(455, 525, -3.6, 0));
        school.update(1f / 60);

        assertNull(game.getCarrier());
        assertEquals(Piece.WHITE_PAWN, game.getBoardView().getBoard().getPiece(Square.E2));
        assertEquals(WHITE_FLY, school.getStage(), "After a bump away from E2, first guide the bird back");
        assertEquals(Square.E2, school.target());

        for (int i = 0; i < GameSession.CARRY_HIT_STOP_STEPS; i++) school.update(1f / 60);
        over(game.getWhite(), Square.E2);
        press(school, Keys.E);
        assertEquals(WHITE_DELIVER, school.getStage());
        over(game.getWhite(), Square.E4);
        press(school, Keys.E);
        assertEquals(BLACK_FLY, school.getStage());
    }

    private Birb trainee(FlightSchool school) {
        return school.getSide() == Side.WHITE ? school.getSession().getWhite() : school.getSession().getBlack();
    }

    @ParameterizedTest @EnumSource(Side.class)
    void movesLessonTeachesOneLegalMovePerPieceFromEitherSide(Side side) {
        FlightSchool school = new FlightSchool(() -> 0L);
        school.select(FlightSchool.Drill.MOVES);
        if (side == Side.BLACK) school.flip();
        assertFalse(school.canScore());
        assertFalse(school.isScored());
        FlightSchool.Stage[] pieces = {MOVE_PAWN, MOVE_KNIGHT, MOVE_BISHOP, MOVE_ROOK, MOVE_QUEEN, MOVE_KING};
        com.github.bhlangonijr.chesslib.PieceType[] types = com.github.bhlangonijr.chesslib.PieceType.values();
        for (int leg = 0; leg < pieces.length; leg++) {
            GameSession game = school.getSession();
            assertEquals(pieces[leg], school.getStage());
            assertEquals(leg, school.getPieceLeg());
            assertEquals(side, game.getChess().getSideToMove());
            assertFalse(game.isTimed());
            assertTrue(school.title().contains((leg + 1) + "/6"), school.title());
            Square origin = school.target();
            Piece piece = game.getBoardView().getBoard().getPiece(origin);
            assertEquals(Piece.make(side, types[leg]), piece, "lesson piece for " + pieces[leg]);
            assertTrue(school.instruction().contains(origin.name()), school.instruction());

            // Only the highlighted piece can be picked up, as in the pawn lesson.
            Square king = side == Side.WHITE ? Square.A1 : Square.A8;
            if (pieces[leg] != MOVE_KING) {
                over(trainee(school), king);
                press(school, Keys.E);
                assertNull(game.getCarrier());
            }
            over(trainee(school), origin);
            press(school, side == Side.WHITE ? Keys.E : Keys.ENTER);
            assertEquals(side, game.getCarrier());
            assertEquals(Square.NONE, school.target(), "carrying shows the board's legal diamonds instead");
            List<Square> legal = new ArrayList<>(game.getBoardView().getLegalTargets());
            assertFalse(legal.isEmpty());
            assertEquals(game.getBoardView().getBoard().legalMoves().stream().filter(move -> move.getFrom() == origin)
                    .map(move -> move.getTo()).collect(java.util.stream.Collectors.toSet()),
                    new java.util.HashSet<>(legal), "diamonds come from chesslib");

            // An illegal square keeps the piece carried; a legal one completes the move.
            Square illegal = side == Side.WHITE ? Square.H4 : Square.H5;
            assertFalse(legal.contains(illegal));
            over(trainee(school), illegal);
            press(school, Keys.E);
            assertEquals(side, game.getCarrier());
            assertTrue(game.getHistory().isEmpty());
            over(trainee(school), legal.get(0));
            press(school, Keys.E);
            if (leg + 1 < pieces.length) {
                assertNotSame(game, school.getSession(), "each piece starts on a fresh board");
                assertFalse(school.isFinished());
            }
        }
        assertTrue(school.isComplete());
        assertTrue(school.offersMatchSteps());
        assertEquals(school.text("moves.COMPLETE.title"), school.title());
        assertEquals(Square.NONE, school.target());
    }

    @Test void movesLessonRetriesFromThePawnAndReportsAnUnscoredResult() {
        List<FlightSchool.Result> results = new ArrayList<>();
        FlightSchool school = new FlightSchool(() -> 0L);
        school.setListener(results::add);
        school.select(FlightSchool.Drill.MOVES);
        over(trainee(school), school.target());
        press(school, Keys.E);
        over(trainee(school), Square.E4);
        press(school, Keys.E);
        assertEquals(MOVE_KNIGHT, school.getStage());
        press(school, Keys.R);
        assertEquals(MOVE_PAWN, school.getStage());
        assertTrue(school.getSession().getHistory().isEmpty());
        for (int leg = 0; leg < 6; leg++) {
            over(trainee(school), school.target());
            press(school, Keys.E);
            over(trainee(school), school.getSession().getBoardView().getLegalTargets().get(0));
            press(school, Keys.E);
        }
        assertTrue(school.isComplete());
        assertEquals(1, results.size());
        FlightSchool.Result result = results.get(0);
        assertEquals(FlightSchool.Drill.MOVES, result.drill());
        assertTrue(result.completed());
        assertFalse(result.scored());
        assertEquals(-1, result.bestMillis());
        press(school, Keys.T);
        assertFalse(school.isScored(), "the moves lesson never scores");
    }

    @Test void blackLessonBoardsMirrorWhitesRanksAndColors() {
        assertEquals("k7/8/3q4/8/8/8/7P/7K", FlightSchool.mirror("7k/7p/8/8/8/3Q4/8/K7"));
    }

    @Test void finishedLessonsOfferMatchStepsButScoredDrillsDoNot() {
        FlightSchool school = new FlightSchool(() -> 0L);
        assertFalse(school.offersMatchSteps());
        GameSession game = school.getSession();
        over(game.getWhite(), Square.E2);
        press(school, Keys.E);
        over(game.getWhite(), Square.E4);
        press(school, Keys.E);
        over(game.getBlack(), Square.D7);
        press(school, Keys.ENTER);
        over(game.getBlack(), Square.D5);
        press(school, Keys.ENTER);
        assertTrue(school.isComplete());
        assertTrue(school.offersMatchSteps());
        press(school, Keys.NUM_2);
        assertFalse(school.offersMatchSteps());
        press(school, Keys.NUM_7);
        assertEquals(FlightSchool.Drill.MOVES, school.getDrill());
    }

    @Test void heavyCargoComparesPawnAndQueenHandlingWithoutChangingTheDrillText() {
        FlightSchool school = new FlightSchool(() -> 0L);
        school.select(FlightSchool.Drill.WEIGHT);
        String compare = school.text("weight.compare");
        assertTrue(school.instruction().startsWith("Deliver the rook from D2 to F2. Then try a queen."));
        assertTrue(school.instruction().endsWith(" " + compare));
        assertTrue(school.touchInstruction().endsWith(" " + compare));
        assertTrue(compare.contains("Pawn") && compare.contains("Queen"), compare);
    }
}
