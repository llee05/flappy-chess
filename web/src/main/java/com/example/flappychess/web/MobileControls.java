package com.example.flappychess.web;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input.Keys;
import com.example.flappychess.content.GameContent;
import com.example.flappychess.controller.FlightSchool;
import com.example.flappychess.controller.GameSession;
import com.example.flappychess.controller.MatchSetup;
import com.github.bhlangonijr.chesslib.Side;
import org.teavm.jso.JSBody;
import org.teavm.jso.JSFunctor;
import org.teavm.jso.JSObject;

/** Touch intent follows the same input processor and ownership rules as keyboard play. */
final class MobileControls {
    @JSFunctor interface Key extends JSObject { void run(String key, boolean down); }
    @JSFunctor interface Release extends JSObject { void run(); }

    private static GameContent text;

    static void install(Runnable release) {
        bind((name, down) -> {
            int key = switch (name) {
                case "A" -> Keys.A; case "D" -> Keys.D; case "SPACE" -> Keys.SPACE;
                case "LEFT" -> Keys.LEFT; case "RIGHT" -> Keys.RIGHT; case "UP" -> Keys.UP;
                case "ENTER" -> Keys.ENTER;
                case "E" -> Keys.E;
                case "S" -> Keys.S; case "DOWN" -> Keys.DOWN;
                case "Q" -> Keys.Q; case "R" -> Keys.R; case "B" -> Keys.B; case "N" -> Keys.N;
                case "T" -> Keys.T; case "X" -> Keys.X; case "F" -> Keys.F; case "TAB" -> Keys.TAB;
                case "ESCAPE" -> Keys.ESCAPE; case "M" -> Keys.M;
                case "C" -> Keys.C; case "I" -> Keys.I; // Flight School next steps: computer, invite.
                default -> Keys.UNKNOWN;
            };
            if (key == Keys.UNKNOWN || Gdx.input.getInputProcessor() == null) return;
            if (down) Gdx.input.getInputProcessor().keyDown(key);
            else Gdx.input.getInputProcessor().keyUp(key);
        }, release::run);
    }

    @JSBody(params = {"key", "release"}, script = "window.FlappyMobile.bind(key, release);")
    private static native void bind(Key key, Release release);

    @JSBody(script = "return document.body.classList.contains('mobile');")
    static native boolean isMobile();

    @JSBody(script = "return Math.max(1, Math.round(document.getElementById('canvas').getBoundingClientRect().width));")
    static native int width();

    @JSBody(script = "return Math.max(1, Math.round(document.getElementById('canvas').getBoundingClientRect().height));")
    static native int height();

    static void resizeCanvas() {
        int width = width(), height = height();
        if (width != Gdx.graphics.getWidth() || height != Gdx.graphics.getHeight()) {
            Gdx.graphics.setWindowedMode(width, height);
        }
    }

    static void present(GameSession game, FlightSchool school, MatchSetup setup, String ownSide) {
        if (school != null && school.getDrill() != FlightSchool.Drill.DELIVERIES) ownSide = school.getSide().name();
        show(game.getChess().getSideToMove().name(), clock(game, Side.WHITE), clock(game, Side.BLACK),
                game.getCarrier() == null ? "" : game.getCarrier().name(), game.getChess().hasPendingPromotion(),
                game.getResult(), game.getReason(), ownSide, game.getSoloSettings() != null,
                school != null, school != null && school.isComplete(), school == null ? "" : school.title(),
                school == null ? "" : school.touchInstruction(), school != null && school.isFinished(),
                school == null ? "" : school.text("nav.next"), school == null ? "" : school.text("nav.retry"),
                school == null || school.getDrill() == FlightSchool.Drill.DELIVERIES ? "" : school.text("nav.flip"),
                school == null ? "" : school.scoringAction(true), school == null ? "" : school.scoreSummary(true),
                school == null || !school.canScore() ? "" : school.text("score.rules"),
                school == null ? "" : school.text("score.help"));
        showMatchSteps(school != null && school.offersMatchSteps());
    }

    /** Finished lessons add the computer and friend next steps to the completion dialog. */
    @JSBody(params = "show", script = "document.querySelectorAll('#mobile-complete [data-next-step]').forEach(function (button) { if (button.hidden === show) button.hidden = !show; });")
    private static native void showMatchSteps(boolean show);

    private static String clock(GameSession game, Side side) {
        if (!game.isTimed()) {
            if (text == null) text = new GameContent("mobile");
            return text.get("clock.untimed");
        }
        long seconds = game.getClock().getRemainingSeconds(side);
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    @JSBody(params = {"turn", "white", "black", "carrier", "promotion", "result", "reason", "ownSide", "solo", "tutorial", "complete", "title", "instruction", "finished", "next", "retry", "flip", "scoring", "score", "rules", "rulesLabel"},
            script = "window.FlappyMobile.present({turn: turn, white: white, black: black, carrier: carrier, promotion: promotion, result: result, reason: reason, ownSide: ownSide, solo: solo, tutorial: tutorial, complete: complete, title: title, instruction: instruction, finished: finished, next: next, retry: retry, flip: flip, scoring: scoring, score: score, rules: rules, rulesLabel: rulesLabel});")
    private static native void show(String turn, String white, String black, String carrier, boolean promotion,
            String result, String reason, String ownSide, boolean solo, boolean tutorial, boolean complete,
            String title, String instruction, boolean finished, String next, String retry, String flip, String scoring, String score, String rules, String rulesLabel);
}
