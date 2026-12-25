package com.example.flappychess.view;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.math.Vector2;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameRendererInputTest {
    @Test void promotionCardsMapToTheSameKeysAsKeyboardPromotion() {
        assertEquals(Keys.Q, GameRenderer.promotionKeyAt(new Vector2(632, 337)));
        assertEquals(Keys.R, GameRenderer.promotionKeyAt(new Vector2(744, 337)));
        assertEquals(Keys.B, GameRenderer.promotionKeyAt(new Vector2(856, 337)));
        assertEquals(Keys.N, GameRenderer.promotionKeyAt(new Vector2(968, 337)));
        assertEquals(Keys.UNKNOWN, GameRenderer.promotionKeyAt(new Vector2(800, 430)));
        assertEquals(Keys.UNKNOWN, GameRenderer.promotionKeyAt(new Vector2(800, 270)));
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
