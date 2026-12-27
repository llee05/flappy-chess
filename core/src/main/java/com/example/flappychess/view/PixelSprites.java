package com.example.flappychess.view;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.utils.Disposable;
import com.example.flappychess.model.BirdSkin;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Side;

/** Nearest-filtered piece and bird sprite atlases. */
public final class PixelSprites implements Disposable {
    /** Bird sprites are drawn in a square cell of this many pixels. */
    public static final int BIRD_SIZE = 16;
    private static final Color OUTLINE = Color.valueOf("202538");
    private static final Color[] GOLD_BIRD = colors("b77345", "efb95b", "ffe5a1", "d99045");
    private static final Color[] BLUE_BIRD = colors("416788", "78c4d0", "c6f0e7", "579eae");
    private static final Color BEAK = Color.valueOf("e99658");
    /**
     * Accessory colors, all from the lobby palette or the existing sprites. None of them is a bird
     * highlight color, which browser checks use to find each bird.
     */
    private static final String ACCESSORY_KEYS = "oirgyclmnb";
    private static final Color[] ACCESSORY_COLORS = colors(
            "202538", // o: sprite outline
            "60372f", // i: lobby ink
            "aa4540", // r: lobby crimson
            "e6a84f", // g: lobby gold
            "efb95b", // y: gold bird body
            "fff1ce", // c: lobby cream
            "426884", // l: lobby slate
            "add2b2", // m: mint button
            "739488", // n: dark board edge
            "78c4d0"); // b: blue bird body
    private static final int FRAMES = 3, CELL = 18;
    private final Texture pieceAtlas;
    private final Texture birdAtlas;
    final TextureRegion solidPixel;
    private final TextureRegion[][] pieces = new TextureRegion[2][6];
    private final TextureRegion[][][] birds = new TextureRegion[BirdSkin.values().length][2][FRAMES];

    PixelSprites() {
        pieceAtlas = new Texture(Gdx.files.internal("images/pieces.png"));
        pieceAtlas.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);

        // One row per skin and side, one column per wing frame.
        Pixmap pixels = new Pixmap(64, 512, Pixmap.Format.RGBA8888);
        Color color = new Color();
        for (BirdSkin skin : BirdSkin.values()) {
            for (int side = 0; side < 2; side++) {
                int row = skin.ordinal() * 2 + side;
                for (int frame = 0; frame < FRAMES; frame++) {
                    int[] bird = birdPixels(side == 0 ? Side.WHITE : Side.BLACK, frame, skin);
                    for (int y = 0; y < BIRD_SIZE; y++) {
                        for (int x = 0; x < BIRD_SIZE; x++) {
                            if (bird[y * BIRD_SIZE + x] == 0) continue;
                            Color.rgba8888ToColor(color, bird[y * BIRD_SIZE + x]);
                            pixels.setColor(color);
                            pixels.drawPixel(frame * CELL + x, row * CELL + y);
                        }
                    }
                }
            }
        }
        // Reserve one texel outside the sprite cells for pixel-aligned details in the same batch.
        pixels.drawPixel(63, 511, Color.rgba8888(Color.WHITE));
        birdAtlas = new Texture(pixels);
        solidPixel = new TextureRegion(birdAtlas, 63, 511, 1, 1);
        pixels.dispose();
        birdAtlas.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        for (int side = 0; side < 2; side++) {
            for (int piece = 0; piece < 6; piece++) {
                pieces[side][piece] = new TextureRegion(pieceAtlas, piece * 160, side * 160, 160, 160);
            }
        }
        for (BirdSkin skin : BirdSkin.values()) {
            for (int side = 0; side < 2; side++) {
                for (int frame = 0; frame < FRAMES; frame++) {
                    birds[skin.ordinal()][side][frame] = new TextureRegion(birdAtlas, frame * CELL,
                            (skin.ordinal() * 2 + side) * CELL, BIRD_SIZE, BIRD_SIZE);
                }
            }
        }
    }

    /** Resting or reduced-motion birds fold their wings. Stun keeps its own silhouette. */
    static int flightFrame(float time, boolean ended, boolean stunned, boolean still) {
        if (ended) return 1;
        if (stunned) return 2;
        if (still) return 1;
        int beat = (int) (time * 7) % 4;
        return beat == 3 ? 1 : beat;
    }

    private static Color[] colors(String... hex) {
        Color[] result = new Color[hex.length];
        for (int i = 0; i < hex.length; i++) result[i] = Color.valueOf(hex[i]);
        return result;
    }

    /** A 16x16 RGBA8888 image of one bird frame, row by row from the top; 0 is transparent. */
    public static int[] birdPixels(Side side, int frame, BirdSkin skin) {
        int[] pixels = new int[BIRD_SIZE * BIRD_SIZE];
        Color[] palette = side == Side.WHITE ? GOLD_BIRD : BLUE_BIRD;
        mask(pixels, "...xxx.../.xxxxxxx./xxxxxxxxx/xxxxxxxxx/xxxxxxxxx/.xxxxxxx./..xxxxx..", 4, 5, palette);
        mask(pixels, "xx./xxx/.xx", 1, 9, palette);
        String wing = switch (frame) {
            case 0 -> "xx.../xxx../xxxx./.xxxx/..xxx";
            case 1 -> "xxxxx/xxxxx/.xxx.";
            default -> "..xxx/.xxxx/xxxx./xxx../xx...";
        };
        mask(pixels, wing, 3, frame == 0 ? 2 : frame == 1 ? 7 : 8, palette);
        fill(pixels, 10, 6, 3, 3, palette[2]);
        fill(pixels, 12, 7, 1, 2, OUTLINE);
        fill(pixels, 13, 9, 3, 2, BEAK);
        fill(pixels, 8, 13, 1, 1, palette[0]);
        fill(pixels, 11, 13, 1, 1, palette[0]);
        String[] accessory = accessory(skin);
        for (int y = 0; y < accessory.length; y++) {
            for (int x = 0; x < accessory[y].length(); x++) {
                int key = ACCESSORY_KEYS.indexOf(accessory[y].charAt(x));
                if (key >= 0) pixels[y * BIRD_SIZE + x] = Color.rgba8888(ACCESSORY_COLORS[key]);
            }
        }
        return pixels;
    }

    /**
     * Accessory pixels over the 16x16 bird cell, facing right: '.' keeps the bird pixel and each
     * letter names an accessory color. Accessories sit on the head, neck or chest, so the wing
     * frames never hide them.
     */
    static String[] accessory(BirdSkin skin) {
        return switch (skin) {
            case CLASSIC -> new String[0];
            case SCARF -> new String[] {
                    "", "", "", "", "", "", "", "", "", "",
                    "........oooo",
                    ".......orrrro",
                    "......orrioo",
                    "......oro",
                    "......oio",
                    ".......o"};
            case GOGGLES -> new String[] {
                    "", "", "", "", "",
                    ".........ooooo",
                    ".........obbbo",
                    ".....llllobcbo",
                    ".........obbbo",
                    ".........oooo"};
            case FEATHER -> new String[] {
                    ".........oo",
                    "........orro",
                    "........orgo",
                    ".........ogo",
                    ".........oyo"};
            case CAP -> new String[] {
                    "",
                    "......ooooooooo",
                    ".....olllllllllo",
                    "......oooolllog",
                    "........olllo.g",
                    "........ooooo"};
            case LAUREL -> new String[] {
                    "", "",
                    ".....om.....mo",
                    ".....onm...mno",
                    "......onnnnno",
                    ".......ooooo"};
            case CROWN -> new String[] {
                    "",
                    ".......o.o.o",
                    "......ogogogo",
                    "......oggrggo",
                    "......ogggggo",
                    "......ooooooo"};
            case BOWTIE -> new String[] {
                    "", "", "", "", "", "", "", "", "", "",
                    "......orr.rro",
                    "......orrirro",
                    "......orr.rro"};
        };
    }

    private static void mask(int[] pixels, String pattern, int x, int y, Color[] palette) {
        String[] rows = pattern.split("/");
        for (int row = 0; row < rows.length; row++) {
            for (int col = 0; col < rows[row].length(); col++) {
                if (filled(rows, col, row)) fill(pixels, x + col - 1, y + row - 1, 3, 3, OUTLINE);
            }
        }
        for (int row = 0; row < rows.length; row++) {
            for (int col = 0; col < rows[row].length(); col++) {
                if (!filled(rows, col, row)) continue;
                Color shade = !filled(rows, col + 1, row) || !filled(rows, col, row + 1)
                        ? palette[0] : !filled(rows, col - 1, row) || !filled(rows, col, row - 1)
                        ? palette[2] : palette[1];
                fill(pixels, x + col, y + row, 1, 1, shade);
            }
        }
    }

    private static void fill(int[] pixels, int x, int y, int width, int height, Color color) {
        int rgba = Color.rgba8888(color);
        for (int row = Math.max(0, y); row < Math.min(BIRD_SIZE, y + height); row++) {
            for (int col = Math.max(0, x); col < Math.min(BIRD_SIZE, x + width); col++) pixels[row * BIRD_SIZE + col] = rgba;
        }
    }

    private static boolean filled(String[] rows, int x, int y) {
        return y >= 0 && y < rows.length && x >= 0 && x < rows[y].length() && rows[y].charAt(x) == 'x';
    }

    TextureRegion piece(Side side, PieceType type) {
        int index = switch (type) {
            case KING -> 0;
            case QUEEN -> 1;
            case ROOK -> 2;
            case BISHOP -> 3;
            case KNIGHT -> 4;
            case PAWN -> 5;
            default -> throw new IllegalArgumentException("No sprite for " + type);
        };
        return pieces[side == Side.WHITE ? 0 : 1][index];
    }

    TextureRegion bird(Side side, int frame) { return bird(side, frame, BirdSkin.CLASSIC); }
    TextureRegion bird(Side side, int frame, BirdSkin skin) {
        return birds[skin.ordinal()][side == Side.WHITE ? 0 : 1][frame];
    }
    @Override public void dispose() {
        pieceAtlas.dispose();
        birdAtlas.dispose();
    }
}
