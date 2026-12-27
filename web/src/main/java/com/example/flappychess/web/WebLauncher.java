package com.example.flappychess.web;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.Preferences;
import com.example.flappychess.FlappyChessGame;
import com.example.flappychess.model.MatchSettings;
import com.example.flappychess.model.SoloSettings;
import com.example.flappychess.controller.GameSession;
import com.example.flappychess.controller.ChessEngine;
import com.example.flappychess.controller.FlightSchool;
import com.example.flappychess.controller.MatchSetup;
import com.example.flappychess.controller.MatchSeries;
import com.example.flappychess.content.GameContent;
import com.example.flappychess.controller.PeerMatch;
import com.example.flappychess.controller.Postgame;
import com.example.flappychess.controller.PostgameReview;
import com.example.flappychess.controller.ProgressStorage;
import com.example.flappychess.controller.StockfishEngine;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.Side;
import com.github.xpenatan.gdx.teavm.backends.web.WebApplication;
import com.github.xpenatan.gdx.teavm.backends.web.WebApplicationConfiguration;
import java.util.function.Supplier;
import org.teavm.jso.JSBody;
import org.teavm.jso.JSFunctor;
import org.teavm.jso.JSObject;
import org.teavm.jso.browser.Window;

public final class WebLauncher {
    @JSFunctor interface Pgn extends JSObject { String run(); }

    /** Read once the game's files are available; static initializers run before libGDX starts. */
    private static GameContent onboardingText;

    private static String onboardingText(String key) {
        if (onboardingText == null) onboardingText = new GameContent("onboarding");
        return onboardingText.get(key);
    }

    public static void main(String[] args) {
        ProgressStorage.install(new BrowserProgressStorage());
        WebProgress.publishCatalog();
        Window.current().getDocument().getElementById("play").addEventListener("click", event -> start(false));
        Window.current().getDocument().getElementById("tutorial").addEventListener("click", event -> start(true));
        Window.current().getDocument().getElementById("level-panel").addEventListener("flappy-solo-start", event -> start(false, true));
        Window.current().getDocument().getElementById("onboarding-moves").addEventListener("click", event -> startLesson(FlightSchool.Drill.MOVES));
        PeerNetwork.install(WebLauncher::startPeer, PeerMatch.protocolVersion());
        enablePlay();
    }

    private static void start(boolean tutorial) {
        start(tutorial, false);
    }

    /** Flight School lesson opened directly from the lobby, such as how chess pieces move. */
    private static FlightSchool.Drill pendingLesson;

    private static void startLesson(FlightSchool.Drill lesson) {
        pendingLesson = lesson;
        start(true);
    }

    /** A finished lesson's computer or friend match starts from the lobby's own controls after it reloads. */
    private static void routeFromSchool(FlappyChessGame.NextStep step) {
        requestLobbyStep(step.name());
        leaveGame();
    }

    @JSBody(params = "step", script = "if (window.FlappyOnboarding) window.FlappyOnboarding.request(step);")
    private static native void requestLobbyStep(String step);

    private static void start(boolean tutorial, boolean solo) {
        showLoading();
        FlappyChessGame game = solo
                ? new FlappyChessGame(false, WebLauncher::leaveGame, selectedSettings(), selectedSolo(),
                        WebLauncher::exportPgn, stockfish())
                : new FlappyChessGame(false, WebLauncher::leaveGame, tutorial, selectedSettings(), WebLauncher::exportPgn);
        game.setEquippedSkin(WebProgress.equippedSkin());
        launch(new ApplicationAdapter() {
            private final LocalHistory history = new LocalHistory();

            @Override public void create() {
                game.create();
                if (tutorial) {
                    game.setLobbyRoute(WebLauncher::routeFromSchool);
                    FlightSchool.Drill lesson = pendingLesson;
                    pendingLesson = null;
                    if (lesson != null) game.getFlightSchool().select(lesson);
                }
                game.setSoundEnabled(soundEnabled());
                MobileControls.install(game::releaseInput);
                bindResult(game::getReview);
                catchGameKeys();
                describeTimeControl(game.getSession().getSettings().label());
                ready(tutorial);
            }
            @Override public void render() {
                MobileControls.resizeCanvas();
                game.setBoardOnly(MobileControls.isMobile());
                game.setReducedMotion(prefersReducedMotion());
                game.render();
                var school = game.getFlightSchool();
                describeLesson(school == null ? "" : school.getStage().name(),
                        school == null ? "" : school.title() + ". " + school.instruction() + (school.isFinished() ? " " + school.scoreSummary() : "")
                                + (school != null && school.offersMatchSteps() ? " " + onboardingText("next.summary") : ""));
                describeRun(school == null ? "" : school.scoreSummary());
                describeFeedback(game.feedbackMessage(), game.isSoundEnabled());
                describeTimeControl(game.getSession().getSettings().label());
                describeSetup(game.getMatchSetup());
                history.describe(game.getSession(), game.getReview());
                describeSeries(game.getSession());
                describeSolo(game.getSession());
                describeResult(school == null ? game.getSession() : null, game.getReview(), null);
                MobileControls.present(game.getSession(), school, game.getMatchSetup(), "");
            }
            @Override public void resize(int width, int height) { game.resize(width, height); }
            @Override public void pause() { game.pause(); }
            @Override public void resume() { game.resume(); }
            @Override public void dispose() { game.dispose(); }
        });
    }

    private static void startPeer(boolean host, boolean quickMatch) {
        launch(new PeerGame(host, host && !quickMatch ? selectedSettings() : MatchSettings.DEFAULT));
    }

    static MatchSettings selectedSettings() { return MatchSettings.minutes(selectedMinutes(), selectedIncrement()); }

    private static ChessEngine stockfish() {
        try {
            return new StockfishEngine(new BrowserStockfishProcess(assetBaseUrl()
                    + "stockfish/stockfish-19-lite-single.js"));
        } catch (RuntimeException failure) {
            return (fen, level) -> new ChessEngine.Request() {
                @Override public ChessEngine.State state() { return ChessEngine.State.FAILED; }
                @Override public String move() { return null; }
                @Override public String failure() { return "Stockfish worker could not start"; }
            };
        }
    }

    private static SoloSettings selectedSolo() {
        return new SoloSettings(Side.valueOf(soloChoice("side")), SoloSettings.ChessLevel.valueOf(soloChoice("chess")),
                SoloSettings.Level.valueOf(soloChoice("flight")));
    }

    @JSBody(params = "name", script = "return window.FlappySettings.solo()[name];")
    private static native String soloChoice(String name);

    private static void describeSolo(GameSession game) {
        var solo = game.getSoloSettings();
        soloSummary(solo != null, solo == null ? "" : game.getSeries().sideFor(false).name(),
                solo == null ? "" : solo.chess().name(), solo == null ? "" : solo.flight().name(), game.getAiPhase(),
                game.getCarrier() == null ? "" : game.getCarrier().name());
    }

    @JSBody(params = {"enabled", "side", "chess", "flight", "phase", "carrier"}, script = "const el = document.getElementById('solo-summary'); el.dataset.side = side; el.dataset.chess = chess; el.dataset.flight = flight; el.dataset.phase = phase; el.dataset.carrier = carrier; const note = document.getElementById('solo-fallback-note'); if (!enabled) { delete el.dataset.fallback; if (note) note.hidden = true; } else if (phase.startsWith('FALLBACK')) { el.dataset.fallback = 'true'; if (note) note.hidden = false; } if (enabled) document.body.dataset.mode = 'solo'; const fallback = el.dataset.fallback === 'true'; const text = enabled ? 'Computer plays ' + side + '. Chess ' + chess + ', flying ' + flight + '. ' + phase + (fallback ? ' (Backup AI)' : '') + '. Either keyboard layout controls your bird.' : ''; if (el.textContent !== text) el.textContent = text;")
    private static native void soloSummary(boolean enabled, String side, String chess, String flight, String phase, String carrier);

    @JSBody(script = "return window.FlappySettings.read().minutes;")
    private static native int selectedMinutes();

    @JSBody(script = "return window.FlappySettings.read().increment;")
    private static native int selectedIncrement();

    @JSBody(params = "label", script = "document.body.dataset.timeControl = label;")
    static native void describeTimeControl(String label);

    private static void describeSetup(MatchSetup setup) {
        setupSummary(setup == null ? "" : setup.settings().label(), setup == null ? "" :
                "New match setup: " + setup.settings().label() + ". Opponent " + setup.opponentLabel()
                        + ", solo color " + setup.colorLabel() + ", chess " + setup.chessLabel() + ", flying " + setup.flightLabel()
                        + ". Up/Down or Tab selects an option; Left/Right or Space changes it; Enter starts a new match.");
    }

    @JSBody(params = {"label", "text"}, script = "document.body.dataset.setup = label; const summary = document.getElementById('setup-summary'); if (summary.textContent !== text) summary.textContent = text;")
    private static native void setupSummary(String label, String text);

    static String exportPgn(String pgn) { downloadPgn(pgn); return new GameContent("lobby").get("share.result.saved"); }

    /** Lets the browser's Save PGN controls export the finished game through the same download interop. */
    static void bindResult(Supplier<PostgameReview> reviews) {
        bindPgn(() -> {
            var record = reviews.get().getRecord();
            return record == null ? "" : exportPgn(record.pgn());
        });
    }

    @JSBody(params = "pgn", script = "if (window.FlappySocial) window.FlappySocial.bind(pgn);")
    private static native void bindPgn(Pgn pgn);

    /** Publishes the finished round to the browser's result sharing and touch result dialog. */
    static void describeResult(GameSession game, PostgameReview review, PeerMatch.Rematch rematch) {
        Postgame post = game == null || !game.isGameOver() ? null
                : rematch == null ? Postgame.of(game) : Postgame.of(game, rematch);
        if (post == null) {
            resultSummary(false, false, "", 0, "", "", 0, "", "", "", false, "", "", "", "");
            return;
        }
        resultSummary(true, review.isActive(), post.players().name(), post.round(), post.result(), post.reason(),
                post.moves(), post.score(), post.shareScore(), post.line(), post.online(), post.own().name(), post.other().name(),
                post.online() ? post.choiceLabel(true) : "", post.online() ? post.choiceLabel(false) : "");
    }

    @JSBody(params = {"ended", "review", "mode", "round", "outcome", "reason", "moves", "score", "shareScore", "line", "online",
            "own", "other", "ownLabel", "otherLabel"},
            script = "if (window.FlappySocial) window.FlappySocial.describe({ended: ended, review: review, mode: mode, round: round, outcome: outcome, reason: reason, moves: moves, score: score, shareScore: shareScore, line: line, online: online, own: own, other: other, ownLabel: ownLabel, otherLabel: otherLabel});")
    private static native void resultSummary(boolean ended, boolean review, String mode, int round, String outcome,
            String reason, int moves, String score, String shareScore, String line, boolean online, String own, String other,
            String ownLabel, String otherLabel);

    private static MatchSeries.State displayedSeries;

    static void describeSeries(GameSession game) {
        var series = game.getSeries();
        if (series.equals(displayedSeries)) return;
        displayedSeries = series;
        seriesSummary(series.round(), series.firstHalfPoints(), series.secondHalfPoints(), series.firstWhite(),
                "Round " + series.round() + ". " + series.score() + ". " + series.nameFor(Side.WHITE)
                        + " is White; " + series.nameFor(Side.BLACK) + " is Black. "
                        + (series.players() == com.example.flappychess.controller.MatchSeries.Players.LOCAL
                        ? "Player 1 uses A/D, Space, S, E; Player 2 uses Left/Right, Up, Down, Enter. "
                        : "Either keyboard layout controls your own bird. ")
                        + "After the result, R keeps colors; X swaps colors.");
    }

    @JSBody(params = {"round", "first", "second", "firstWhite", "text"}, script = "const el = document.getElementById('series-summary'); el.dataset.round = String(round); el.dataset.firstPoints = String(first / 2); el.dataset.secondPoints = String(second / 2); el.dataset.firstWhite = String(firstWhite); if (el.textContent !== text) el.textContent = text;")
    private static native void seriesSummary(int round, int first, int second, boolean firstWhite, String text);

    @JSBody(params = "pgn", script = "const url = URL.createObjectURL(new Blob([pgn], {type: 'application/x-chess-pgn;charset=utf-8'})); const link = document.createElement('a'); link.href = url; link.download = 'flappy-chess.pgn'; document.body.appendChild(link); link.click(); link.remove(); setTimeout(() => URL.revokeObjectURL(url), 1000);")
    private static native void downloadPgn(String pgn);

    /** Local history is append-only within a session. Replicas can replace their history at the same ply. */
    static final class LocalHistory {
        private GameSession session;
        private int moves, ply;
        private boolean ended, reviewing;

        void describe(GameSession game, PostgameReview review) {
            int count = game.getHistory().size();
            if (session == game && moves == count && ended == game.isGameOver()
                    && reviewing == review.isActive() && ply == review.getPly()) return;
            session = game;
            moves = count;
            ended = game.isGameOver();
            reviewing = review.isActive();
            ply = review.getPly();
            describeHistory(game, review);
        }
    }

    static void describeHistory(GameSession game, PostgameReview review) {
        var moves = game.getHistory();
        int ply = review.isActive() ? review.getPly() : moves.size();
        var last = ply == 0 ? null : moves.get(ply - 1);
        int whiteCaptures = 0, blackCaptures = 0;
        for (int i = 0; i < ply; i++) {
            var move = moves.get(i);
            if (move.captured() == Piece.NONE) continue;
            if (move.side() == Side.WHITE) whiteCaptures++; else blackCaptures++;
        }
        StringBuilder notation = new StringBuilder();
        for (int i = Math.max(0, (ply + 1) / 2 - 10) * 2; i < ply; i++) {
            if (i % 2 == 0) notation.append(i / 2 + 1).append(". ");
            notation.append(moves.get(i).notation()).append(' ');
        }
        historySummary(game.isGameOver(), review.isActive(), ply, moves.size(), whiteCaptures, blackCaptures,
                last == null ? "" : last.coordinate(), notation.toString().trim(),
                review.isActive() ? review.getView().getBoard().getFen() : game.getBoardView().getBoard().getFen());
    }

    @JSBody(params = {"ended", "review", "ply", "count", "whiteCaptures", "blackCaptures", "last", "notation", "fen"}, script = "const summary = document.getElementById('history-summary'); summary.dataset.ended = String(ended); summary.dataset.review = String(review); summary.dataset.ply = String(ply); summary.dataset.moves = String(count); summary.dataset.whiteCaptured = String(whiteCaptures); summary.dataset.blackCaptured = String(blackCaptures); summary.dataset.last = last; summary.dataset.notation = notation; summary.dataset.fen = fen; const text = review ? 'Reviewing position ' + ply + ' of ' + count + '. White captured ' + whiteCaptures + ' pieces; Black captured ' + blackCaptures + '. Left and Right step through moves; Home and End jump; ' : ended ? 'Game finished. R plays again; X swaps colors. Escape or Lobby leaves the match.' : ''; if (summary.textContent !== text) summary.textContent = text;")
    private static native void historySummary(boolean ended, boolean review, int ply, int count, int whiteCaptures, int blackCaptures, String last, String notation, String fen);

    private static void launch(ApplicationAdapter game) {
        WebApplicationConfiguration config = new WebApplicationConfiguration("canvas");
        // Size from the canvas element so phone HUD and touch pads have their own space.
        config.width = MobileControls.width();
        config.height = MobileControls.height();
        config.useGL30 = false;
        config.antialiasing = false;
        config.storagePrefix = "flappy-chess";
        // The backend's default provider retains a room hash, breaking script/asset URLs.
        config.baseUrlProvider = WebLauncher::assetBaseUrl;
        new WebApplication(game, config) {
            private Preferences settings;

            @Override public Preferences getPreferences(String name) {
                if (!BrowserPreferences.NAME.equals(name)) return super.getPreferences(name);
                if (settings == null) settings = BrowserPreferences.open();
                return settings;
            }
        };
    }

    static void catchGameKeys() {
        for (int key : new int[] {Keys.S, Keys.DOWN, Keys.SPACE, Keys.UP, Keys.LEFT, Keys.RIGHT, Keys.ENTER}) {
            Gdx.input.setCatchKey(key, true);
        }
    }

    @JSBody(script = "return new URL('.', document.baseURI).href;")
    private static native String assetBaseUrl();

    @JSBody(script = "document.getElementById('play').disabled = false; document.getElementById('tutorial').disabled = false; document.getElementById('solo').disabled = false; const firstVisit = !window.FlappyOnboarding || window.FlappyOnboarding.firstVisit(); document.getElementById('status').textContent = firstVisit ? window.FlappyText.get('lobby', 'status.ready.new') : window.FlappyText.get('lobby', 'status.ready.returning');")
    private static native void enablePlay();

    @JSBody(script = "document.getElementById('play').disabled = true; document.getElementById('tutorial').disabled = true; document.getElementById('solo').disabled = true; document.getElementById('matchmake').disabled = true; document.getElementById('host').disabled = true; document.getElementById('join').disabled = true; document.getElementById('status').textContent = window.FlappyText.get('lobby', 'status.starting');")
    private static native void showLoading();

    @JSBody(params = "tutorial", script = "document.getElementById('welcome').hidden = true; document.getElementById('canvas').focus(); document.body.dataset.game = 'ready'; document.body.dataset.mode = tutorial ? 'tutorial' : 'local'; const note = document.getElementById('solo-fallback-note'); if (note) note.hidden = true; const solo = document.getElementById('solo-summary'); if (solo) delete solo.dataset.fallback;")
    private static native void ready(boolean tutorial);

    @JSBody(params = {"stage", "text"}, script = "const summary = document.getElementById('lesson-summary'); summary.dataset.stage = stage; if (summary.textContent !== text) summary.textContent = text; document.body.dataset.mode = stage ? 'tutorial' : 'local';")
    private static native void describeLesson(String stage, String text);

    @JSBody(params = "text", script = "const summary = document.getElementById('flight-run-summary'); if (summary.textContent !== text) summary.textContent = text;")
    private static native void describeRun(String text);

    @JSBody(params = {"text", "sound"}, script = "const summary = document.getElementById('action-feedback'); if (summary.textContent !== text) summary.textContent = text; document.body.dataset.sound = sound ? 'on' : 'off'; if (window.FlappySound) window.FlappySound.sync(sound);")
    static native void describeFeedback(String text, boolean sound);

    @JSBody(script = "return !window.FlappySound || window.FlappySound.enabled();")
    static native boolean soundEnabled();

    @JSBody(script = "const note = document.getElementById('solo-fallback-note'); if (note) note.hidden = true; const solo = document.getElementById('solo-summary'); if (solo) delete solo.dataset.fallback; window.FlappyNetwork.leave();")
    static native void leaveGame();

    @JSBody(script = "return Boolean(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches);")
    static native boolean prefersReducedMotion();
}
