package com.example.flappychess;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.InputMultiplexer;
import com.badlogic.gdx.math.Vector2;
import com.example.flappychess.controller.GameSession;
import com.example.flappychess.controller.ChessEngine;
import com.example.flappychess.controller.FlightSchool;
import com.example.flappychess.controller.MatchSetup;
import com.example.flappychess.controller.MatchSetupInput;
import com.example.flappychess.controller.LocalMatch;
import com.example.flappychess.controller.PostgameReview;
import com.example.flappychess.controller.BirdSkins;
import com.example.flappychess.controller.ProgressRules;
import com.example.flappychess.controller.ProgressStore;
import com.example.flappychess.model.BirdSkin;
import com.example.flappychess.model.MatchSettings;
import com.example.flappychess.model.SoloSettings;
import com.github.bhlangonijr.chesslib.Side;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import com.example.flappychess.view.GameRenderer;

public final class FlappyChessGame extends ApplicationAdapter {
    /** Where a finished Flight School lesson leads: a local match, the computer at an easy level, or a friend. */
    public enum NextStep { LOCAL, COMPUTER, FRIEND }
    /** The easy computer match offered after a lesson: the weakest chess level and the slowest flying. */
    public static final SoloSettings EASY_COMPUTER = new SoloSettings(Side.WHITE, SoloSettings.ChessLevel.EGG,
            SoloSettings.Level.EASY);

    private final boolean smokeTest;
    private final Runnable exitAction;
    private final boolean startInSchool;
    private GameSession session;
    private LocalMatch match;
    private FlightSchool school;
    private GameRenderer renderer;
    private int frames;
    private MatchSettings settings;
    private SoloSettings solo;
    private ChessEngine chessEngine;
    private MatchSetup setup;
    private final MatchSetupInput setupInput = new MatchSetupInput(() -> setup, this::startConfiguredMatch);
    private boolean waitingToStart;
    private final Function<String, String> pgnExporter;
    private Consumer<NextStep> lobbyRoute;
    private ProgressRules progress;
    private String equippedSkin;
    /** Desktop preferences shared with the sound setting; {@code skin.equipped} names the chosen skin. */
    private static final String DESKTOP_PREFERENCES = "flappy-chess-settings", DESKTOP_SKIN = "skin.equipped";
    private BirdSkin skin = BirdSkin.CLASSIC;

    public FlappyChessGame() { this(false); }
    public FlappyChessGame(boolean smokeTest) {
        this(smokeTest, () -> Gdx.app.exit());
        waitingToStart = !smokeTest;
    }
    public FlappyChessGame(boolean smokeTest, Runnable exitAction) {
        this(smokeTest, exitAction, false);
    }

    public FlappyChessGame(boolean smokeTest, Runnable exitAction, boolean startInSchool) {
        this(smokeTest, exitAction, startInSchool, MatchSettings.DEFAULT);
    }

    public FlappyChessGame(boolean smokeTest, Runnable exitAction, boolean startInSchool, MatchSettings settings) {
        this(smokeTest, exitAction, startInSchool, settings, FlappyChessGame::savePgn);
    }

    public FlappyChessGame(boolean smokeTest, Runnable exitAction, boolean startInSchool, MatchSettings settings,
            Function<String, String> pgnExporter) {
        this.smokeTest = smokeTest;
        this.exitAction = exitAction;
        this.startInSchool = startInSchool;
        this.settings = settings;
        this.pgnExporter = pgnExporter;
    }

    public FlappyChessGame(boolean smokeTest, Runnable exitAction, MatchSettings settings,
            SoloSettings solo, Function<String, String> pgnExporter) {
        this(smokeTest, exitAction, settings, solo, pgnExporter, null);
    }

    public FlappyChessGame(boolean smokeTest, Runnable exitAction, MatchSettings settings,
            SoloSettings solo, Function<String, String> pgnExporter, ChessEngine chessEngine) {
        this(smokeTest, exitAction, false, settings, pgnExporter);
        this.solo = solo;
        this.chessEngine = chessEngine;
    }

    @Override public void create() {
        renderer = new GameRenderer();
        renderer.setInviteAvailable(lobbyRoute != null);
        progress = new ProgressRules(ProgressStore.local());
        if (equippedSkin == null) equippedSkin = desktopSkin();
        skin = progress.resolveSkin(equippedSkin);
        restart(startInSchool);
        if (waitingToStart) {
            setup = new MatchSetup(settings, solo);
            setup.offerSkins(unlockedSkins(), skin);
        }
    }

    private void restart(boolean tutorial) {
        if (session != null) session.releaseInput();
        school = tutorial ? new FlightSchool() : null;
        if (school != null) school.setListener(new FlightSchool.Listener() {
            @Override public void finished(FlightSchool.Result result) {
                progress.finished(result);
                skin = progress.resolveSkin(equippedSkin);
            }
            @Override public String note(FlightSchool.Drill drill, com.github.bhlangonijr.chesslib.Side side) {
                return progress.note(drill, side);
            }
        });
        match = tutorial ? null : new LocalMatch(settings, solo, chessEngine);
        session = tutorial ? school.getSession() : match.getSession();
        installInput();
    }

    private void rematch(boolean swap) {
        match.nextRound(swap);
        session = match.getSession();
        installInput();
    }

    private void installInput() {
        Gdx.input.setInputProcessor(new InputMultiplexer(new InputAdapter() {
            @Override public boolean keyDown(int key) {
                if (key == Keys.ESCAPE) { exitAction.run(); return true; }
                if (key == Keys.M) { renderer.toggleSound(); return true; }
                if (setupInput.keyDown(key)) return true;
                if (school != null) { schoolKey(key); return true; }
                if ((key == Keys.R || key == Keys.X) && session.isGameOver()) { rematch(key == Keys.X); return true; }
                return false;
            }
            @Override public boolean keyUp(int key) { return setupInput.keyUp(key); }
            @Override public boolean touchDown(int x, int y, int pointer, int button) {
                Vector2 point = renderer.unproject(x, y);
                if (setup != null) {
                    if (point.y >= 500 && point.y <= 544) {
                        if (point.x >= 580 && point.x < 800) { setup.focus(MatchSetup.Option.OPPONENT); setup.toggleOpponent(); }
                        if (point.x >= 800 && point.x <= 1020) { setup.focus(MatchSetup.Option.COLOR); setup.changeColor(); }
                    }
                    if (point.y >= 196 && point.y <= 236) {
                        if (point.x >= 580 && point.x < 800) { setup.focus(MatchSetup.Option.CHESS); setup.changeChess(); }
                        if (point.x >= 800 && point.x <= 1020) { setup.focus(MatchSetup.Option.FLIGHT); setup.changeFlight(); }
                    }
                    if (point.x >= 580 && point.x <= 1020) {
                        if (point.y >= 430 && point.y <= 480) { setup.focus(MatchSetup.Option.TIME); setup.changeTime(1); }
                        if (point.y >= 354 && point.y <= 404) { setup.focus(MatchSetup.Option.INCREMENT); setup.changeIncrement(1); }
                    }
                    if (point.x >= 580 && point.x <= 1020 && point.y >= 140 && point.y <= 180) {
                        setup.focus(MatchSetup.Option.SKIN);
                        setup.changeSkin(1);
                    }
                    if (point.x >= 650 && point.x <= 950 && point.y >= 260 && point.y <= 320) startConfiguredMatch();
                    return true;
                }
                if (school != null) {
                    int key = renderer.schoolKeyAt(point);
                    if (key != Keys.UNKNOWN) { schoolKey(key); return true; }
                }
                if (!session.isGameOver() && session.getChess().hasPendingPromotion()) {
                    int key = GameRenderer.promotionKeyAt(point);
                    if (key != Keys.UNKNOWN) {
                        match.keyDown(key);
                        match.keyUp(key);
                        return true;
                    }
                }
                if (school == null && renderer.isSwapAt(session, point)) { rematch(true); return true; }
                if ((session.isGameOver() || school != null && school.isComplete()) && renderer.isPlayAgainAt(point)) {
                    if (school != null) restart(false); else rematch(false);
                    return true;
                }
                return false;
            }
        }, school == null ? match : school));
    }

    /** Keyboard and pointer share one path, so every next step is reachable with either. */
    private void schoolKey(int key) {
        if (school.isComplete() && key == Keys.ENTER) restart(false);
        else if (school.offersMatchSteps() && key == Keys.C) nextStep(NextStep.COMPUTER);
        else if (school.offersMatchSteps() && key == Keys.I && lobbyRoute != null) nextStep(NextStep.FRIEND);
        else school.keyDown(key);
        if (school != null) session = school.getSession();
    }

    /**
     * Leaves a finished lesson for a real match. With a lobby route (the browser), the computer and friend
     * matches start from the lobby's own launch paths; without one, the computer match starts here.
     */
    public void nextStep(NextStep step) {
        if (step == NextStep.LOCAL) { restart(false); return; }
        if (lobbyRoute != null) {
            if (session != null) session.releaseInput();
            lobbyRoute.accept(step);
        } else if (step == NextStep.COMPUTER) {
            solo = EASY_COMPUTER;
            restart(false);
        }
    }

    /** Lets finished lessons hand computer and friend matches back to the browser lobby. */
    public void setLobbyRoute(Consumer<NextStep> route) {
        lobbyRoute = route;
        if (renderer != null) renderer.setInviteAvailable(route != null);
    }

    @Override public void render() {
        if (!waitingToStart) {
            if (school == null) match.update(Gdx.graphics.getDeltaTime());
            else { school.update(Gdx.graphics.getDeltaTime()); session = school.getSession(); }
        }
        BirdSkins skins = BirdSkins.forLocal(skin, session, school);
        renderer.setBirdSkins(skins.white(), skins.black());
        renderer.render(session, school, setup);
        if (smokeTest && ++frames == 30) {
            Gdx.app.log("SmokeTest", "Rendered 30 frames with board, birds, font, and HUD.");
            Gdx.app.exit();
        }
    }

    @Override public void resize(int width, int height) { renderer.resize(width, height); }
    public FlightSchool getFlightSchool() { return school; }
    /** Device-local medals and achievements; available after {@link #create()}. */
    public ProgressRules getProgress() { return progress; }
    /** The equipped skin name chosen in the lobby; call before {@link #create()}. Locked or unknown skins draw as classic. */
    public void setEquippedSkin(String name) {
        equippedSkin = name == null ? "" : name;
        if (progress != null) skin = progress.resolveSkin(equippedSkin);
    }
    private static String desktopSkin() {
        try {
            return Gdx.app.getPreferences(DESKTOP_PREFERENCES).getString(DESKTOP_SKIN, "");
        } catch (RuntimeException unavailable) {
            return ""; // Preferences are optional; the classic bird is the default.
        }
    }
    private List<BirdSkin> unlockedSkins() {
        List<BirdSkin> unlocked = new ArrayList<>();
        for (BirdSkin option : BirdSkin.values()) if (progress.store().isUnlocked(option)) unlocked.add(option);
        return unlocked;
    }
    private static void saveDesktopSkin(String name) {
        try {
            Gdx.app.getPreferences(DESKTOP_PREFERENCES).putString(DESKTOP_SKIN, name).flush();
        } catch (RuntimeException unavailable) {
            // The choice still applies to this session when preferences cannot be written.
        }
    }
    public GameSession getSession() { return session; }
    public MatchSetup getMatchSetup() { return setup; }
    private void startConfiguredMatch() {
        settings = setup.settings();
        solo = setup.soloSettings();
        if (setup.skin() != skin) {
            setEquippedSkin(setup.skin().name());
            saveDesktopSkin(equippedSkin);
        }
        setup = null;
        waitingToStart = false;
        restart(false);
    }
    public boolean isSoundEnabled() { return renderer.isSoundEnabled(); }
    public void setSoundEnabled(boolean enabled) { renderer.setSoundEnabled(enabled); }
    public String feedbackMessage() { return renderer.feedbackMessage(); }
    public PostgameReview getReview() { return renderer.getReview(); }
    public void setBoardOnly(boolean boardOnly) { renderer.setBoardOnly(boardOnly); }
    public void setReducedMotion(boolean reducedMotion) { renderer.setReducedMotion(reducedMotion); }
    private static String savePgn(String pgn) {
        String path = "exports/flappy-chess-" + System.currentTimeMillis() + ".pgn";
        Gdx.files.local(path).writeString(pgn, false, "UTF-8");
        Gdx.app.log("PGN", "Saved " + Gdx.files.local(path).file().getAbsolutePath());
        return "Saved PGN in exports.";
    }
    @Override public void pause() { releaseInput(); }
    public void releaseInput() {
        if (school != null) school.releaseInput();
        else if (match != null) match.releaseInput();
        else if (session != null) session.releaseInput();
    }
    @Override public void dispose() {
        if (renderer != null) renderer.dispose();
        if (chessEngine != null) chessEngine.close();
    }
}
