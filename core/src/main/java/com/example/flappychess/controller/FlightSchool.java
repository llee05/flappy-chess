package com.example.flappychess.controller;

import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.Input.Keys;
import com.example.flappychess.content.FlightSchoolContent;
import com.example.flappychess.model.Birb;
import com.example.flappychess.model.ChessGameModel;
import com.example.flappychess.model.SoloSettings;
import com.example.flappychess.view.ChessBoardView;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import java.time.Duration;
import java.util.function.LongSupplier;

/** Untimed lessons and replayable drills driven by normal match input and physics. */
public final class FlightSchool extends InputAdapter {
    public enum Drill { DELIVERIES, DASH, WEIGHT, RECOVERY, DEFEND }
    public enum Stage {
        WHITE_FLY, WHITE_PICKUP, WHITE_DELIVER, BLACK_FLY, BLACK_PICKUP, BLACK_DELIVER,
        DASH, HEAVY_ROOK, HEAVY_QUEEN, TAKE_BUMP, RECOVER, EVADE, DELIVER, COMPLETE, FAILED
    }

    private final LongSupplier time;
    private final FlightSchoolContent content = new FlightSchoolContent();
    private GameSession session;
    private Drill drill = Drill.DELIVERIES;
    private Side side = Side.WHITE;
    private Stage stage;
    private BirdPilot retreat;
    private int attackSteps;
    private boolean bumped, retreating, dashOnStep;
    private String failure;

    public FlightSchool() { this(System::nanoTime); }
    FlightSchool(LongSupplier time) { this.time = time; retry(); }

    public void select(Drill drill) { this.drill = drill; retry(); }
    public void next() { select(Drill.values()[(drill.ordinal() + 1) % Drill.values().length]); }
    public void flip() {
        if (drill != Drill.DELIVERIES) { side = side.flip(); retry(); }
    }
    public void retry() { reset(false); }

    private void reset(boolean queen) {
        if (session != null) session.releaseInput();
        ChessGameModel model = new ChessGameModel();
        if (drill == Drill.DELIVERIES) {
            model.getBoard().loadFromFen("4k3/3p4/8/8/8/8/4P3/4K3 w - - 0 1");
            stage = Stage.WHITE_FLY;
        } else {
            String piece = drill == Drill.WEIGHT ? queen ? "Q" : "R" : "P";
            String row = "3" + (side == Side.WHITE ? piece : piece.toLowerCase(java.util.Locale.ROOT)) + "4";
            model.getBoard().loadFromFen(side == Side.WHITE
                    ? "7k/8/8/8/8/8/" + row + "/K7 w - - 0 1"
                    : "7k/" + row + "/8/8/8/8/8/K7 b - - 0 1");
            stage = switch (drill) {
                case DASH -> Stage.DASH;
                case WEIGHT -> queen ? Stage.HEAVY_QUEEN : Stage.HEAVY_ROOK;
                case RECOVERY -> Stage.TAKE_BUMP;
                case DEFEND -> Stage.EVADE;
                default -> throw new IllegalStateException();
            };
        }
        session = new GameSession(model, Duration.ofMinutes(5), time, false);
        attackSteps = 0;
        bumped = false;
        dashOnStep = false;
        retreating = false;
        failure = null;
        retreat = null;
        if (drill == Drill.DELIVERIES) {
            session.getWhite().restore(new Birb.Motion(125, 625, 0, 0));
            session.getBlack().restore(new Birb.Motion(625, 125, 0, 0));
        } else {
            // Scenario placement happens only on entry/retry; live flight always uses session input.
            bird().restore(new Birb.Motion(drill == Drill.DASH ? 125 : 325,
                    mirrorY(drill == Drill.DASH ? 725 : 625), 0, 0));
            opponent().restore(new Birb.Motion(drill == Drill.RECOVERY ? 380 : 525,
                    mirrorY(drill == Drill.RECOVERY ? 625 : drill == Drill.DEFEND ? 575 : 125), 0, 0));
            retreat = new BirdPilot(session, side.flip(), SoloSettings.Level.HARD);
            if (drill == Drill.RECOVERY || drill == Drill.DEFEND) pulse(side, GameAction.CARRY);
        }
    }

    private double mirrorY(double y) { return side == Side.WHITE ? y : 750 - y; }
    private Birb bird() { return side == Side.WHITE ? session.getWhite() : session.getBlack(); }
    private Birb opponent() { return side == Side.WHITE ? session.getBlack() : session.getWhite(); }
    private Square origin() { return side == Side.WHITE ? Square.D2 : Square.D7; }
    private Square destination() {
        if (drill == Drill.DASH) return side == Side.WHITE ? Square.D1 : Square.D8;
        if (drill == Drill.WEIGHT) return side == Side.WHITE ? Square.F2 : Square.F7;
        return side == Side.WHITE ? Square.D3 : Square.D6;
    }
    private static Square square(Birb bird) { return ChessBoardView.squareForPoint(bird.getX() + 25, bird.getY() + 25); }
    private void pulse(Side side, GameAction action) {
        session.command(side, action, true);
        session.command(side, action, false);
    }

    public void update(float delta) {
        if (isFinished()) return;
        if (drill == Drill.DELIVERIES) {
            session.update(delta);
            advanceLesson();
        } else {
            // Check outcomes at each physics boundary, including inside catch-up frames.
            session.update(delta, this::beforeStep, () -> { advanceDrill(); return !isFinished(); });
            advanceDrill();
        }
    }

    private void beforeStep() {
        advanceDrill();
        if (isFinished()) return;
        dashOnStep = bird().isDashing();
        if ((drill == Drill.RECOVERY && !bumped || drill == Drill.DEFEND && attackSteps < 60)) {
            session.command(side.flip(), GameAction.LEFT, true);
            if (attackSteps == 0) {
                pulse(side.flip(), GameAction.DASH);
                if (drill == Drill.DEFEND) pulse(side.flip(), GameAction.FLAP);
            }
            attackSteps++;
        } else {
            if (!retreating) { session.releaseInput(side.flip()); retreating = true; }
            retreat.flyTo(side == Side.WHITE ? Square.H8 : Square.H1);
        }
    }

    @Override public boolean keyDown(int key) {
        if (key == Keys.TAB) { next(); return true; }
        if (key == Keys.R) { retry(); return true; }
        if (key == Keys.F) { flip(); return true; }
        if (key >= Keys.NUM_1 && key <= Keys.NUM_5) { select(Drill.values()[key - Keys.NUM_1]); return true; }
        if (isFinished()) return true;
        if (drill == Drill.DELIVERIES) {
            advanceLesson();
            if (session.getCarrier() == null && (key == Keys.E || key == Keys.ENTER)) {
                Birb bird = key == Keys.E ? session.getWhite() : session.getBlack();
                if (square(bird) != (key == Keys.E ? Square.E2 : Square.D7)) return true;
            }
            session.keyDown(key);
            advanceLesson();
        } else {
            GameAction action = GameAction.forKey(key);
            if (action != null && !action.isPromotion()) session.command(side, action, true);
            advanceDrill();
        }
        return true;
    }

    @Override public boolean keyUp(int key) {
        if (drill == Drill.DELIVERIES) return session.keyUp(key);
        GameAction action = GameAction.forKey(key);
        if (action != null && !action.isPromotion()) session.command(side, action, false);
        return true;
    }

    private void advanceDrill() {
        if (isFinished()) return;
        if (session.getLastBump() != null) {
            bumped |= session.getLastBump().dropped();
            if (drill == Drill.DEFEND) { fail("reason.bump"); return; }
            if (drill == Drill.RECOVERY && bumped) stage = Stage.RECOVER;
        }
        if (drill == Drill.DASH) {
            if (square(bird()) == destination()) {
                if (bird().isDashing() || dashOnStep) finish(); else fail("reason.dash");
            } else if (bird().getX() + 25 >= 400) fail("reason.dash");
        } else if (!session.getHistory().isEmpty()) {
            var move = session.getHistory().get(0);
            if (move.from() != origin() || move.to() != destination()) fail("reason.destination");
            else if (drill == Drill.RECOVERY && !bumped) fail("reason.recovery");
            else if (drill == Drill.DEFEND && attackSteps < 60) fail("reason.early");
            else if (stage == Stage.HEAVY_ROOK) reset(true);
            else finish();
        } else if (drill == Drill.DEFEND) {
            if (session.getCarrier() != side) fail("reason.cargo");
            else if (attackSteps >= 60) stage = Stage.DELIVER;
        }
    }

    private void fail(String key) { failure = key; stage = Stage.FAILED; session.releaseInput(); }
    private void finish() { stage = Stage.COMPLETE; session.releaseInput(); }

    private void advanceLesson() {
        if (session.getHistory().size() == 2) { finish(); return; }
        boolean black = !session.getHistory().isEmpty();
        Side active = black ? Side.BLACK : Side.WHITE;
        Birb bird = black ? session.getBlack() : session.getWhite();
        if (black && stage.ordinal() < Stage.BLACK_FLY.ordinal()) stage = Stage.BLACK_FLY;
        if (session.getCarrier() == active) stage = black ? Stage.BLACK_DELIVER : Stage.WHITE_DELIVER;
        else if (square(bird) == (black ? Square.D7 : Square.E2)
                || stage == Stage.WHITE_DELIVER || stage == Stage.BLACK_DELIVER) {
            stage = black ? Stage.BLACK_PICKUP : Stage.WHITE_PICKUP;
        }
    }

    public String text(String key) { return content.get(key); }
    public String title() {
        if (drill == Drill.DELIVERIES) return text("lesson." + stage.name() + ".title");
        if (isFinished()) return text(isComplete() ? "result.success" : "result.failed");
        return text(switch (drill) {
            case DASH -> "dash.title";
            case WEIGHT -> stage == Stage.HEAVY_ROOK ? "weight.rook.title" : "weight.queen.title";
            case RECOVERY -> "recovery.title";
            case DEFEND -> "defend.title";
            default -> throw new IllegalStateException();
        }) + " / " + text(side == Side.WHITE ? "side.white" : "side.black");
    }
    public String instruction() { return instruction(false); }
    public String touchInstruction() { return instruction(true); }
    private String instruction(boolean touch) {
        if (drill == Drill.DELIVERIES) return text("lesson." + stage.name() + (touch ? ".touchInstruction" : ".instruction"));
        String key = isComplete() ? touch ? "result.touchHint" : "result.hint" : failure != null ? failure : switch (drill) {
            case DASH -> "dash.instruction";
            case WEIGHT -> stage == Stage.HEAVY_ROOK ? "weight.rook.instruction" : "weight.queen.instruction";
            case RECOVERY -> bumped ? "recovery.deliver" : "recovery.instruction";
            case DEFEND -> stage == Stage.DELIVER ? "defend.deliver" : "defend.instruction";
            default -> throw new IllegalStateException();
        };
        return text(key).replace("{origin}", origin().name()).replace("{target}", destination().name());
    }
    public String controls(boolean touch) {
        return text(touch ? "controls.touch" : side == Side.WHITE ? "controls.white" : "controls.black");
    }
    public Square target() {
        if (isFinished()) return Square.NONE;
        if (drill != Drill.DELIVERIES) return session.getCarrier() == null && drill != Drill.DASH ? origin() : destination();
        return switch (stage) {
            case WHITE_FLY, WHITE_PICKUP -> Square.E2;
            case BLACK_FLY, BLACK_PICKUP -> Square.D7;
            default -> Square.NONE;
        };
    }

    public void releaseInput() {
        session.releaseInput();
        if (retreat != null) retreat.release();
    }

    public GameSession getSession() { return session; }
    public Stage getStage() { return stage; }
    public Drill getDrill() { return drill; }
    public Side getSide() { return side; }
    public boolean isComplete() { return stage == Stage.COMPLETE; }
    public boolean isFinished() { return isComplete() || stage == Stage.FAILED; }
}
