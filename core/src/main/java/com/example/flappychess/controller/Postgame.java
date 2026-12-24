package com.example.flappychess.controller;

import com.example.flappychess.content.GameContent;

/**
 * What a finished round presents: result, reason, move count, series score and, online, both
 * rematch choices. Portable, so the desktop panel, browser controls and tests read the same values.
 */
public record Postgame(MatchSeries.Players players, int round, String result, String reason, int moves,
        String score, String shareScore, Choice own, Choice other) {
    /** A player's rematch decision; local and solo rounds restart at once, so they never wait. */
    public enum Choice { NONE, AGAIN, SWAP }

    private static GameContent text;

    /** The finished local or solo round, or {@code null} while the round is still playing. */
    public static Postgame of(GameSession game) {
        if (!game.isGameOver()) return null;
        MatchSeries.State series = game.getSeries();
        String shareScore = series.players() == MatchSeries.Players.SOLO ? shareScore(series, true) : series.score();
        return new Postgame(series.players(), series.round(), game.getResult(), game.getReason(),
                fullMoves(game), series.score(), shareScore, Choice.NONE, Choice.NONE);
    }

    /** The finished online round seen by one peer, with the score in that player's own order. */
    public static Postgame of(GameSession game, PeerMatch.Rematch rematch) {
        if (!game.isGameOver()) return null;
        MatchSeries.State series = game.getSeries();
        String score = text().get("postgame.you") + " " + MatchSeries.State.points(series.halfPointsFor(rematch.host()))
                + "-" + MatchSeries.State.points(series.halfPointsFor(!rematch.host())) + " " + text().get("postgame.opponent");
        return new Postgame(series.players(), series.round(), game.getResult(), game.getReason(), fullMoves(game),
                score, shareScore(series, rematch.host()), choice(rematch.ownRequested(), rematch.ownSwap()),
                choice(rematch.otherRequested(), rematch.otherSwap()));
    }

    /** Shared text is read by someone else, so it names the sharer as "me" rather than "you". */
    private static String shareScore(MatchSeries.State series, boolean sharerFirst) {
        return text().format("share.score." + series.players().name(),
                "own", MatchSeries.State.points(series.halfPointsFor(sharerFirst)),
                "other", MatchSeries.State.points(series.halfPointsFor(!sharerFirst)));
    }

    /** Chess move numbers: a move is one turn by each side, so three plies count as two moves. */
    static int fullMoves(GameSession game) { return (game.getHistory().size() + 1) / 2; }

    private static Choice choice(boolean requested, boolean swap) {
        return !requested ? Choice.NONE : swap ? Choice.SWAP : Choice.AGAIN;
    }

    public boolean online() { return players == MatchSeries.Players.ONLINE; }
    public String heading() { return text().format("overlay.round", "round", round); }
    public String movesLabel() { return text().format("postgame.moves", "moves", moves); }
    public String scoreLabel() { return text().format("postgame.score", "score", score); }
    /** One sentence for live regions and the touch result dialog. */
    public String line() { return text().format("postgame.line", "moves", moves, "score", score); }
    public String choiceLabel(boolean mine) {
        return text().format(mine ? "postgame.choice.own" : "postgame.choice.other",
                "choice", text().get("postgame.choice." + (mine ? own : other).name()));
    }
    /** Whether this online player has chosen and is waiting for a matching choice. */
    public boolean waiting() { return own != Choice.NONE && own != other; }

    static GameContent text() {
        if (text == null) text = new GameContent("match");
        return text;
    }
}
