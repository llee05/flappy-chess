package com.example.flappychess.view;

import com.badlogic.gdx.graphics.Color;
import com.example.flappychess.model.BirdSkin;
import com.github.bhlangonijr.chesslib.Side;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Bird skins are small accessories inside the existing sprite cell that keep each side's colors. */
class PixelSpritesTest {
    private static final int WHITE_HIGHLIGHT = Color.rgba8888(Color.valueOf("ffe5a1"));
    private static final int BLACK_HIGHLIGHT = Color.rgba8888(Color.valueOf("c6f0e7"));

    @Test void accessoriesStayInsideTheCellAndNeverUseTheHighlightColorsBrowserChecksFind() {
        assertEquals(0, PixelSprites.accessory(BirdSkin.CLASSIC).length);
        for (BirdSkin skin : BirdSkin.values()) {
            String[] rows = PixelSprites.accessory(skin);
            assertTrue(rows.length <= PixelSprites.BIRD_SIZE, skin.name());
            for (String row : rows) assertTrue(row.length() <= PixelSprites.BIRD_SIZE, skin.name());
            for (Side side : Side.values()) {
                int highlight = side == Side.WHITE ? WHITE_HIGHLIGHT : BLACK_HIGHLIGHT;
                for (int frame = 0; frame < 3; frame++) {
                    int[] classic = PixelSprites.birdPixels(side, frame, BirdSkin.CLASSIC);
                    int[] dressed = PixelSprites.birdPixels(side, frame, skin);
                    assertEquals(PixelSprites.BIRD_SIZE * PixelSprites.BIRD_SIZE, dressed.length);
                    int changed = 0, kept = 0, highlights = 0;
                    for (int i = 0; i < dressed.length; i++) {
                        if (classic[i] == highlight) highlights++;
                        if (dressed[i] == highlight) kept++;
                        if (dressed[i] == classic[i]) continue;
                        changed++;
                        int y = i / PixelSprites.BIRD_SIZE, x = i % PixelSprites.BIRD_SIZE;
                        assertTrue(y < rows.length && x < rows[y].length() && rows[y].charAt(x) != '.',
                                skin + " changed a pixel outside its accessory at " + x + "," + y);
                        assertNotEquals(WHITE_HIGHLIGHT, dressed[i], skin.name());
                        assertNotEquals(BLACK_HIGHLIGHT, dressed[i], skin.name());
                    }
                    assertEquals(skin == BirdSkin.CLASSIC, changed == 0, skin + " " + side + " " + frame);
                    // The side's own colors still dominate, so each bird stays recognizable and findable.
                    assertTrue(kept * 3 >= highlights, skin + " " + side + " " + frame + ": " + kept + "/" + highlights);
                    assertTrue(changed <= 40, skin + " is an accessory, not a new bird: " + changed);
                }
            }
        }
    }

    @Test void wingCycleAndStillPosesUseExistingFramesForEverySkin() {
        int[] beats = {0, 1, 2, 1};
        for (int tick = 0; tick < 8; tick++) {
            float time = (tick + 0.5f) / 7;
            int expected = beats[tick % beats.length];
            int frame = PixelSprites.flightFrame(time, false, false, false);
            assertEquals(expected, frame);
            assertEquals(1, PixelSprites.flightFrame(time, false, false, true));
            assertEquals(2, PixelSprites.flightFrame(time, false, true, true));
            assertEquals(1, PixelSprites.flightFrame(time, true, true, false));
            for (BirdSkin skin : BirdSkin.values()) {
                for (Side side : Side.values()) {
                    assertEquals(256, PixelSprites.birdPixels(side, frame, skin).length);
                }
            }
        }
    }

    @Test void theClassicBirdKeepsItsShape() {
        int[] white = PixelSprites.birdPixels(Side.WHITE, 0, BirdSkin.CLASSIC);
        int[] black = PixelSprites.birdPixels(Side.BLACK, 0, BirdSkin.CLASSIC);
        int filled = 0;
        for (int i = 0; i < white.length; i++) {
            assertEquals(white[i] == 0, black[i] == 0); // Same silhouette, different side colors.
            if (white[i] != 0) filled++;
        }
        assertTrue(filled > 100 && filled < 220, Integer.toString(filled));
        assertEquals(Color.rgba8888(Color.valueOf("e99658")), white[9 * 16 + 14]); // The beak.
    }
}
