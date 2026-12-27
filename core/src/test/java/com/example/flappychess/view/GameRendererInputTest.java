package com.example.flappychess.view;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.math.Vector2;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameRendererInputTest {
    @Test void clockLabelsReuseUnchangedSecondsAndRefreshOnTicksIncrementsAndRematches() {
        var white = new GameRenderer.ClockLabel();
        var black = new GameRenderer.ClockLabel();
        String waiting = black.at(300);
        assertEquals("05:00", waiting);
        String minute = white.at(60);
        assertEquals("01:00", minute);
        assertSame(minute, white.at(60));
        assertEquals("00:59", white.at(59));
        assertEquals("01:04", white.at(64));
        assertSame(waiting, black.at(300));
        assertEquals("00:00", white.at(0));
        assertEquals("05:00", white.at(300));
        assertEquals("101:01", black.at(6061));
    }

    @Test void promotionCardsMapToTheSameKeysAsKeyboardPromotion() {
        assertEquals(Keys.Q, GameRenderer.promotionKeyAt(new Vector2(632, 337)));
        assertEquals(Keys.R, GameRenderer.promotionKeyAt(new Vector2(744, 337)));
        assertEquals(Keys.B, GameRenderer.promotionKeyAt(new Vector2(856, 337)));
        assertEquals(Keys.N, GameRenderer.promotionKeyAt(new Vector2(968, 337)));
        assertEquals(Keys.UNKNOWN, GameRenderer.promotionKeyAt(new Vector2(800, 430)));
        assertEquals(Keys.UNKNOWN, GameRenderer.promotionKeyAt(new Vector2(800, 270)));
    }

    @Test void promotionCardEdgesAreClickableAndTheGuttersAreEmpty() {
        int[] keys = {Keys.Q, Keys.R, Keys.B, Keys.N};
        for (int i = 0; i < keys.length; i++) {
            int left = 584 + 112 * i;
            assertEquals(keys[i], GameRenderer.promotionKeyAt(new Vector2(left, 278)));
            assertEquals(keys[i], GameRenderer.promotionKeyAt(new Vector2(left + 96, 396)));
            assertEquals(Keys.UNKNOWN, GameRenderer.promotionKeyAt(new Vector2(left + 104, 337)));
        }
    }

    @Test void cargoFoldsInsideBothGravityEdgesAndHangsInFlight() {
        Vector2 center = new Vector2();
        for (Side side : Side.values()) {
            boolean white = side == Side.WHITE;
            for (int birdX : new int[] {470, 848, 1138}) {
                float wallY = white ? 108 : 692;
                for (float lift : new float[] {0, white ? -18 : 18}) {
                    for (int clearance = 0; clearance <= 584; clearance += 2) {
                        float y = wallY + (white ? clearance : -clearance);
                        GameRenderer.placeCargo(center, birdX, y, side, Square.E2, lift);
                        // The complete 25×25 cargo cell is 44.5×39 logical pixels at its drawn scale.
                        assertTrue(center.x - 22.25f >= 448 && center.x + 22.25f <= 1160);
                        assertTrue(center.y - 19.5f >= 88 && center.y + 19.5f <= 712);
                        assertTrue(center.dst(birdX, y) >= 28, "Keep the cargo clear of the grounded or cornered bird");
                        assertEquals(0, center.x % 2);
                        assertEquals(0, center.y % 2);
                        if (clearance == 0) assertTrue(white ? center.y >= y + 40 : center.y <= y - 40);
                        if (clearance >= 100) assertTrue(white ? center.y <= y - 40 : center.y >= y + 40);
                    }
                }
            }
        }
    }

    @Test void aNewBestMedalAndSkinLeaveRoomAboveTheRetryAndNextDrillButtons() {
        float spacing = GameRenderer.overlaySummarySpacing(9);
        float finalTop = Math.round((GameRenderer.OVERLAY_SUMMARY_TOP - 8 * spacing) / 2) * 2;
        assertTrue(finalTop - 14 >= 390 + 12, "Leave a six-raster-pixel gap above the button border");
        assertTrue(spacing >= 20, "The nine summary lines must also be distinct");
        assertEquals(26, GameRenderer.overlaySummarySpacing(6));
    }

    @Test void scoredSummaryLinesStayInsideTheSidePanelAboveTheBirdPortrait() {
        // The panel fill spans y 496..710 and the bird portrait's sprite reaches up to y 512;
        // a line's glyphs reach 14 logical pixels below its top.
        assertEquals(512, GameRenderer.PANEL_PORTRAIT_TOP);
        for (int lines = 1; lines <= 12; lines++) {
            float spacing = GameRenderer.panelLineSpacing(lines);
            float lastBottom = GameRenderer.PANEL_SUMMARY_TOP - spacing * (lines - 1) - 14;
            assertTrue(lastBottom >= 512 + 4, lines + " lines end at " + lastBottom);
            assertTrue(GameRenderer.PANEL_SUMMARY_TOP <= 710 - 8, "The first line stays inside the panel");
            assertTrue(spacing <= 26, lines + " lines keep at most the usual spacing");
        }
        assertEquals(26, GameRenderer.panelLineSpacing(7), "Short summaries keep the usual spacing");
        // Nine lines (new best, new medal and new skin) tighten but stay readable: glyphs never touch.
        assertTrue(GameRenderer.panelLineSpacing(9) >= 21, Float.toString(GameRenderer.panelLineSpacing(9)));
    }
}
