package com.example.flappychess.view;

import com.example.flappychess.controller.ChessController;
import com.github.bhlangonijr.chesslib.Square;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChessBoardViewTest {
    @Test void mapsBirdCoordinatesWithWhiteAtBottom() {
        assertEquals(Square.A8, ChessBoardView.squareForPoint(0, 0));
        assertEquals(Square.H1, ChessBoardView.squareForPoint(799.9, 799.9));
        assertEquals(Square.E2, ChessBoardView.squareForPoint(450, 650));
        assertEquals(Square.E7, ChessBoardView.squareForPoint(450, 150));
    }

    @Test void legalEnPassantGetsCaptureCornersAlongsideQuietPawnDiamonds() {
        ChessBoardView view = new ChessBoardView();
        ChessController chess = new ChessController(view);
        for (Square[] move : List.of(new Square[] {Square.E2, Square.E4}, new Square[] {Square.A7, Square.A6},
                new Square[] {Square.E4, Square.E5}, new Square[] {Square.D7, Square.D5})) {
            chess.toggleCarryAt(move[0]);
            chess.toggleCarryAt(move[1]);
        }
        chess.toggleCarryAt(Square.E5);
        assertTrue(view.getLegalTargets().containsAll(List.of(Square.D6, Square.E6)));
        assertTrue(view.isCaptureTarget(Square.D6));
        assertFalse(view.isCaptureTarget(Square.E6));
    }

    @Test void rejectsOutsideBoardAndNonFiniteCoordinates() {
        assertEquals(Square.NONE, ChessBoardView.squareForPoint(-0.1, 0));
        assertEquals(Square.NONE, ChessBoardView.squareForPoint(0, 800));
        assertEquals(Square.NONE, ChessBoardView.squareForPoint(800, 0));
        assertEquals(Square.NONE, ChessBoardView.squareForPoint(Double.NaN, 0));
        assertEquals(Square.NONE, ChessBoardView.squareForPoint(0, Double.POSITIVE_INFINITY));
    }
}
