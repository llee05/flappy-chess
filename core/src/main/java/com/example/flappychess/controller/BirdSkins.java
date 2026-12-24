package com.example.flappychess.controller;

import com.example.flappychess.model.BirdSkin;
import com.github.bhlangonijr.chesslib.Side;

/**
 * Which skin each bird is drawn with. Only the bird controlled on this device wears the equipped
 * skin; the other bird is always {@link BirdSkin#CLASSIC}. Presentation only: nothing here reaches
 * physics, input, timing or the network.
 */
public record BirdSkins(BirdSkin white, BirdSkin black) {
    public static final BirdSkins CLASSIC = new BirdSkins(BirdSkin.CLASSIC, BirdSkin.CLASSIC);

    public BirdSkins {
        if (white == null) white = BirdSkin.CLASSIC;
        if (black == null) black = BirdSkin.CLASSIC;
    }

    /** The equipped skin on {@code own}, classic on the other bird. */
    public static BirdSkins forOwnSide(BirdSkin equipped, Side own) {
        return own == Side.WHITE ? new BirdSkins(equipped, BirdSkin.CLASSIC) : new BirdSkins(BirdSkin.CLASSIC, equipped);
    }

    /**
     * Local play: Player 1's bird, which is also the human's bird in solo play. Flight School: the
     * drill's bird, or White (Player 1's layout) in the two-bird pawn lesson.
     */
    public static BirdSkins forLocal(BirdSkin equipped, GameSession session, FlightSchool school) {
        if (school != null) {
            return forOwnSide(equipped, school.getDrill() == FlightSchool.Drill.DELIVERIES ? Side.WHITE : school.getSide());
        }
        return forOwnSide(equipped, session.getSeries().sideFor(true));
    }

    public BirdSkin of(Side side) { return side == Side.WHITE ? white : black; }
}
