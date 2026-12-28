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

/** Lessons and optionally scored drills driven by normal match input and physics. */
public final class FlightSchool extends InputAdapter {
    /** Stored by name in personal-best and progress records: append new lessons, never rename. */
    public enum Drill { DELIVERIES, DASH, WEIGHT, RECOVERY, DEFEND, COURSE, MOVES }
    public enum Stage {
        WHITE_FLY, WHITE_PICKUP, WHITE_DELIVER, BLACK_FLY, BLACK_PICKUP, BLACK_DELIVER,
        DASH, HEAVY_ROOK, HEAVY_QUEEN, TAKE_BUMP, RECOVER, EVADE, DELIVER, COMPLETE, FAILED,
        MOVE_PAWN, MOVE_KNIGHT, MOVE_BISHOP, MOVE_ROOK, MOVE_QUEEN, MOVE_KING
    }

    /** A finished lesson, drill or whole course; intermediate course legs are not reported. */
    public record Result(Drill drill, Side side, boolean scored, boolean completed, long elapsedMillis,
            int cleanDeliveries, int missedDrops, int avoidableBumps, boolean newBest, long bestMillis) {
        public boolean clean() { return missedDrops == 0 && avoidableBumps == 0; }
    }

    /** Receives each finished attempt, and may add a line to the scored result summary. */
    public interface Listener {
        Listener NONE = result -> { };
        void finished(Result result);
        default String note(Drill drill, Side side) { return ""; }
    }

    private static final Drill[] COURSE = {Drill.DASH, Drill.WEIGHT, Drill.RECOVERY, Drill.DEFEND};
    /** One legal move per piece type; each starts from White's view and is mirrored for Black. */
    private static final Stage[] PIECES = {Stage.MOVE_PAWN, Stage.MOVE_KNIGHT, Stage.MOVE_BISHOP,
            Stage.MOVE_ROOK, Stage.MOVE_QUEEN, Stage.MOVE_KING};
    private static final String[] PIECE_BOARDS = {
            "7k/7p/8/8/8/3p4/4P3/K7", "7k/7p/8/8/8/3N4/8/K7", "7k/7p/8/8/8/3B4/8/K7",
            "7k/7p/8/8/8/8/3R4/K7", "7k/7p/8/8/8/3Q4/8/K7", "7k/7p/8/8/8/8/3K4/8"};
    private static final Square[] PIECE_ORIGINS = {Square.E2, Square.D3, Square.D3, Square.D2, Square.D3, Square.D2};
    private Listener listener = Listener.NONE;
    private boolean reported;
    private final LongSupplier time;
    private final FlightBests bests;
    private FlightRun run;
    private boolean scored, newBest;
    private int courseLeg, pieceLeg, eventSequence;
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
    FlightSchool(LongSupplier time) { this(time, FlightBests.local()); }
    FlightSchool(LongSupplier time, FlightBests bests) {
        this.time = time;
        this.bests = bests;
        retry();
    }

    private Drill exercise() { return drill == Drill.COURSE ? COURSE[courseLeg] : drill; }
    public boolean canScore() { return drill != Drill.DELIVERIES && drill != Drill.MOVES; }
    /** Finished unscored lessons lead on to a real match: local, the computer, or a friend. */
    public boolean offersMatchSteps() { return isComplete() && !canScore(); }
    public void setListener(Listener listener) { this.listener = listener == null ? Listener.NONE : listener; }
    public boolean isScored() { return canScore() && scored; }
    public void toggleScoring() {
        if (canScore()) { scored = !scored; retry(); }
    }

    public void select(Drill drill) { this.drill = drill; retry(); }
    public void next() { select(Drill.values()[(drill.ordinal() + 1) % Drill.values().length]); }
    public void flip() {
        if (drill != Drill.DELIVERIES) { side = side.flip(); retry(); }
    }
    public void retry() {
        courseLeg = 0;
        pieceLeg = 0;
        newBest = false;
        reported = false;
        run = isScored() ? new FlightRun(time) : null;
        reset(false);
    }

    private void reset(boolean queen) {
        if (session != null) session.releaseInput();
        ChessGameModel model = new ChessGameModel();
        if (exercise() == Drill.DELIVERIES) {
            model.getBoard().loadFromFen("4k3/3p4/8/8/8/8/4P3/4K3 w - - 0 1");
            stage = Stage.WHITE_FLY;
        } else if (exercise() == Drill.MOVES) {
            String board = PIECE_BOARDS[pieceLeg];
            model.getBoard().loadFromFen(side == Side.WHITE ? board + " w - - 0 1" : mirror(board) + " b - - 0 1");
            stage = PIECES[pieceLeg];
        } else {
            String piece = exercise() == Drill.WEIGHT ? queen ? "Q" : "R" : "P";
            String row = "3" + (side == Side.WHITE ? piece : piece.toLowerCase(java.util.Locale.ROOT)) + "4";
            model.getBoard().loadFromFen(side == Side.WHITE
                    ? "7k/8/8/8/8/8/" + row + "/K7 w - - 0 1"
                    : "7k/" + row + "/8/8/8/8/8/K7 b - - 0 1");
            stage = switch (exercise()) {
                case DASH -> Stage.DASH;
                case WEIGHT -> queen ? Stage.HEAVY_QUEEN : Stage.HEAVY_ROOK;
                case RECOVERY -> Stage.TAKE_BUMP;
                case DEFEND -> Stage.EVADE;
                default -> throw new IllegalStateException();
            };
        }
        session = new GameSession(model, Duration.ofMinutes(5), time, false);
        eventSequence = 0;
        attackSteps = 0;
        bumped = false;
        dashOnStep = false;
        retreating = false;
        failure = null;
        retreat = null;
        if (exercise() == Drill.DELIVERIES) {
            session.getWhite().restore(new Birb.Motion(125, 625, 0, 0));
            session.getBlack().restore(new Birb.Motion(625, 125, 0, 0));
        } else if (exercise() == Drill.MOVES) {
            // Start one file left of the piece; the rival bird only clears the way to its corner.
            Square origin = origin();
            bird().restore(new Birb.Motion((origin.getFile().ordinal() - 1) * 100 + 25,
                    (7 - origin.getRank().ordinal()) * 100 + 25, 0, 0));
            opponent().restore(new Birb.Motion(525, mirrorY(125), 0, 0));
            retreat = new BirdPilot(session, side.flip(), SoloSettings.Level.HARD);
        } else {
            // Scenario placement happens only on entry/retry; live flight always uses session input.
            bird().restore(new Birb.Motion(exercise() == Drill.DASH ? 125 : 325,
                    mirrorY(exercise() == Drill.DASH ? 725 : 625), 0, 0));
            opponent().restore(new Birb.Motion(exercise() == Drill.RECOVERY ? 380 : 525,
                    mirrorY(exercise() == Drill.RECOVERY ? 625 : exercise() == Drill.DEFEND ? 575 : 125), 0, 0));
            retreat = new BirdPilot(session, side.flip(), SoloSettings.Level.HARD);
            if (exercise() == Drill.RECOVERY || exercise() == Drill.DEFEND) pulse(side, GameAction.CARRY);
        }
    }

    private double mirrorY(double y) { return side == Side.WHITE ? y : 750 - y; }
    private Birb bird() { return side == Side.WHITE ? session.getWhite() : session.getBlack(); }
    private Birb opponent() { return side == Side.WHITE ? session.getBlack() : session.getWhite(); }
    private Square origin() {
        if (exercise() == Drill.MOVES) {
            Square white = PIECE_ORIGINS[pieceLeg];
            return side == Side.WHITE ? white : Square.squareAt((7 - white.getRank().ordinal()) * 8 + white.getFile().ordinal());
        }
        return side == Side.WHITE ? Square.D2 : Square.D7;
    }
    /** Black's lesson board: ranks reversed and colors swapped, so the same lesson reads from Black's side. */
    static String mirror(String placement) {
        String[] ranks = placement.split("/");
        StringBuilder out = new StringBuilder();
        for (int i = ranks.length - 1; i >= 0; i--) {
            for (char c : ranks[i].toCharArray()) {
                out.append(Character.isUpperCase(c) ? Character.toLowerCase(c) : Character.toUpperCase(c));
            }
            if (i > 0) out.append('/');
        }
        return out.toString();
    }
    private Square destination() {
        if (exercise() == Drill.DASH) return side == Side.WHITE ? Square.D1 : Square.D8;
        if (exercise() == Drill.WEIGHT) return side == Side.WHITE ? Square.F2 : Square.F7;
        return side == Side.WHITE ? Square.D3 : Square.D6;
    }
    private static Square square(Birb bird) { return ChessBoardView.squareForPoint(bird.getX() + 25, bird.getY() + 25); }
    private void pulse(Side side, GameAction action) {
        session.command(side, action, true);
        session.command(side, action, false);
    }

    public void update(float delta) {
        if (isFinished()) return;
        if (exercise() == Drill.DELIVERIES) {
            session.update(delta);
            advanceLesson();
        } else {
            // Check outcomes at each physics boundary, including inside catch-up frames.
            GameSession stepping = session;
            session.update(delta, this::beforeStep, () -> {
                advanceDrill();
                return session == stepping && !isFinished();
            });
            advanceDrill();
        }
    }

    private void beforeStep() {
        advanceDrill();
        if (isFinished()) return;
        dashOnStep = bird().isDashing();
        if ((exercise() == Drill.RECOVERY && !bumped || exercise() == Drill.DEFEND && attackSteps < 60)) {
            session.command(side.flip(), GameAction.LEFT, true);
            if (attackSteps == 0) {
                pulse(side.flip(), GameAction.DASH);
                if (exercise() == Drill.DEFEND) pulse(side.flip(), GameAction.FLAP);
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
        if (key == Keys.T) { toggleScoring(); return true; }
        if (key >= Keys.NUM_1 && key < Keys.NUM_1 + Drill.values().length) { select(Drill.values()[key - Keys.NUM_1]); return true; }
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
            // Like the pawn lesson, the moves lesson only lets the bird pick up the highlighted piece.
            if (drill == Drill.MOVES && action == GameAction.CARRY && session.getCarrier() == null
                    && square(bird()) != origin()) return true;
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
        scoreEvents();
        if (session.getLastBump() != null) {
            bumped |= session.getLastBump().dropped();
            if (exercise() == Drill.DEFEND) { fail("reason.bump"); return; }
            if (exercise() == Drill.RECOVERY && bumped) stage = Stage.RECOVER;
        }
        if (exercise() == Drill.MOVES) {
            if (session.getHistory().isEmpty()) return;
            if (pieceLeg + 1 < PIECES.length) { pieceLeg++; reset(false); } else finish();
        } else if (exercise() == Drill.DASH) {
            if (square(bird()) == destination()) {
                if (bird().isDashing() || dashOnStep) finish(); else fail("reason.dash");
            } else if (bird().getX() + 25 >= 400) fail("reason.dash");
        } else if (!session.getHistory().isEmpty()) {
            var move = session.getHistory().get(0);
            if (move.from() != origin() || move.to() != destination()) {
                if (run != null) run.miss();
                fail("reason.destination");
            } else if (exercise() == Drill.RECOVERY && !bumped) fail("reason.recovery");
            else if (exercise() == Drill.DEFEND && attackSteps < 60) fail("reason.early");
            else {
                if (run != null) run.deliver();
                if (stage == Stage.HEAVY_ROOK) reset(true); else finish();
            }
        } else if (exercise() == Drill.DEFEND) {
            if (session.getCarrier() != side) fail("reason.cargo");
            else if (attackSteps >= 60) stage = Stage.DELIVER;
        }
    }

    private void scoreEvents() {
        for (var event : session.getFeedback().events()) {
            if (event.sequence() <= eventSequence) continue;
            eventSequence = event.sequence();
            if (run == null) continue;
            switch (event.kind()) {
                case ILLEGAL_DROP -> run.miss();
                case BUMP, BUMP_DROP -> {
                    // Only the first cargo-dropping ram required by recovery is scripted.
                    if (!(exercise() == Drill.RECOVERY && stage == Stage.TAKE_BUMP
                            && event.kind() == GameFeedback.Kind.BUMP_DROP)) run.bump();
                }
                default -> { }
            }
        }
    }

    private void fail(String key) {
        failure = key;
        stage = Stage.FAILED;
        if (run != null) run.stop();
        session.releaseInput();
        report();
    }
    private void finish() {
        session.releaseInput();
        if (drill == Drill.COURSE && courseLeg + 1 < COURSE.length) {
            courseLeg++;
            reset(false);
            return;
        }
        stage = Stage.COMPLETE;
        if (run != null) {
            run.stop();
            newBest = bests.record(drill, side, run.elapsedMillis());
        }
        report();
    }

    private void report() {
        if (reported) return;
        reported = true;
        listener.finished(new Result(drill, side, run != null, isComplete(), getElapsedMillis(), getCleanDeliveries(),
                getMissedDrops(), getAvoidableBumps(), newBest, canScore() ? getBestMillis() : -1));
    }

    private void advanceLesson() {
        if (session.getHistory().size() == 2) { finish(); return; }
        boolean black = !session.getHistory().isEmpty();
        Side active = black ? Side.BLACK : Side.WHITE;
        Birb bird = black ? session.getBlack() : session.getWhite();
        if (session.getCarrier() == active) stage = black ? Stage.BLACK_DELIVER : Stage.WHITE_DELIVER;
        else if (square(bird) == (black ? Square.D7 : Square.E2)) stage = black ? Stage.BLACK_PICKUP : Stage.WHITE_PICKUP;
        else stage = black ? Stage.BLACK_FLY : Stage.WHITE_FLY;
    }

    public String text(String key) { return content.get(key); }
    public String title() {
        if (drill == Drill.DELIVERIES) return text("lesson." + stage.name() + ".title");
        if (drill == Drill.MOVES) {
            if (isComplete()) return text("moves.COMPLETE.title");
            return text("moves.title").replace("{leg}", Integer.toString(pieceLeg + 1))
                    .replace("{total}", Integer.toString(PIECES.length)) + " " + text("moves." + piece() + ".title")
                    + " / " + text(side == Side.WHITE ? "side.white" : "side.black");
        }
        if (isFinished()) return text(isComplete() ? "result.success" : "result.failed");
        String title = text(switch (exercise()) {
            case DASH -> "dash.title";
            case WEIGHT -> stage == Stage.HEAVY_ROOK ? "weight.rook.title" : "weight.queen.title";
            case RECOVERY -> "recovery.title";
            case DEFEND -> "defend.title";
            default -> throw new IllegalStateException();
        }) + " / " + text(side == Side.WHITE ? "side.white" : "side.black");
        return drill == Drill.COURSE ? text("course.title").replace("{leg}", Integer.toString(courseLeg + 1))
                .replace("{total}", Integer.toString(COURSE.length)) + " " + title : title;
    }
    public String instruction() { return instruction(false); }
    public String touchInstruction() { return instruction(true); }
    private String instruction(boolean touch) {
        if (drill == Drill.DELIVERIES) return text("lesson." + stage.name() + (touch ? ".touchInstruction" : ".instruction"));
        if (drill == Drill.MOVES) {
            if (isComplete()) return text("moves.COMPLETE.instruction");
            String action = session.getCarrier() == side ? "moves.drop" : "moves.pickup";
            return text("moves." + piece() + ".rule") + " " + text(action + (touch ? ".touch" : ""))
                    .replace("{origin}", origin().name());
        }
        String key = isComplete() ? touch ? "result.touchHint" : "result.hint" : failure != null ? failure : switch (exercise()) {
            case DASH -> "dash.instruction";
            case WEIGHT -> stage == Stage.HEAVY_ROOK ? "weight.rook.instruction" : "weight.queen.instruction";
            case RECOVERY -> bumped ? "recovery.deliver" : "recovery.instruction";
            case DEFEND -> stage == Stage.DELIVER ? "defend.deliver" : "defend.instruction";
            default -> throw new IllegalStateException();
        };
        String compare = stage == Stage.HEAVY_ROOK ? " " + text("weight.compare") : "";
        return text(key).replace("{origin}", origin().name()).replace("{target}", destination().name()) + compare;
    }
    public String controls(boolean touch) {
        return text(touch ? "controls.touch" : side == Side.WHITE ? "controls.white" : "controls.black");
    }
    public Square target() {
        if (isFinished()) return Square.NONE;
        // Carrying in the moves lesson, the board's legal-target diamonds are the targets.
        if (drill == Drill.MOVES) return session.getCarrier() == null ? origin() : Square.NONE;
        if (drill != Drill.DELIVERIES) {
            if (session.getCarrier() == null && exercise() != Drill.DASH) return origin();
            // A delivery during the required ram or evasion would fail this drill.
            return stage == Stage.TAKE_BUMP || stage == Stage.EVADE ? Square.NONE : destination();
        }
        return switch (stage) {
            case WHITE_FLY, WHITE_PICKUP -> Square.E2;
            case BLACK_FLY, BLACK_PICKUP -> Square.D7;
            default -> Square.NONE;
        };
    }

    public String scoringAction(boolean touch) {
        if (!canScore()) return "";
        return text((isScored() ? "nav.practice" : "nav.scored") + (touch ? "" : ".key"));
    }
    public String scoreSummary() { return scoreSummary(false); }
    public String scoreSummary(boolean touch) {
        if (!canScore()) return "";
        if (run == null) return text(touch ? "score.practice.touch" : "score.practice");
        String best = getBestMillis() < 0 ? text("score.noBest") : seconds(getBestMillis());
        return text("score.summary").replace("{time}", seconds(run.elapsedMillis()))
                .replace("{clean}", Integer.toString(run.cleanDeliveries()))
                .replace("{missed}", Integer.toString(run.missedDrops()))
                .replace("{bumps}", Integer.toString(run.avoidableBumps()))
                .replace("{best}", best) + (newBest ? "\n" + text("score.newBest") : "") + progressNote();
    }
    private String progressNote() {
        String note = isFinished() ? listener.note(drill, side) : "";
        return note == null || note.isEmpty() ? "" : "\n" + note;
    }
    private String seconds(long millis) {
        return text("score.seconds").replace("{seconds}", Long.toString(millis / 1000))
                .replace("{hundredths}", (millis % 1000 < 100 ? "0" : "") + millis % 1000 / 10);
    }
    public long getElapsedMillis() { return run == null ? 0 : run.elapsedMillis(); }
    public int getCleanDeliveries() { return run == null ? 0 : run.cleanDeliveries(); }
    public int getMissedDrops() { return run == null ? 0 : run.missedDrops(); }
    public int getAvoidableBumps() { return run == null ? 0 : run.avoidableBumps(); }
    public long getBestMillis() { return bests.get(drill, side); }
    public boolean isNewBest() { return newBest; }
    public int getCourseLeg() { return courseLeg; }
    /** Zero-based piece of the moves lesson: pawn, knight, bishop, rook, queen, then king. */
    public int getPieceLeg() { return pieceLeg; }
    private String piece() { return PIECES[pieceLeg].name().substring("MOVE_".length()); }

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
