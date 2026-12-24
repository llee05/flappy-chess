package com.example.flappychess.web;

import com.example.flappychess.controller.BirdSkins;
import com.example.flappychess.controller.FlightSchool;
import com.example.flappychess.controller.FlightTargets;
import com.example.flappychess.controller.PeerMatch;
import com.example.flappychess.controller.ProgressRules;
import com.example.flappychess.controller.ProgressStore;
import com.example.flappychess.model.Achievement;
import com.example.flappychess.model.BirdSkin;
import com.example.flappychess.view.GameRenderer;
import com.example.flappychess.view.PixelSprites;
import com.github.bhlangonijr.chesslib.Side;
import org.teavm.jso.JSBody;

/** Progress and skin pass-through between the game and the lobby's progress.js. */
final class WebProgress {
    private static ProgressRules online;
    private static String equipped;
    private static boolean recordedOnline;

    private WebProgress() { }

    /** Drill targets, achievement ids and skin sprites for the lobby, so the rules stay in Java. */
    static void publishCatalog() {
        StringBuilder json = new StringBuilder("{\"drills\":[");
        boolean first = true;
        for (FlightSchool.Drill drill : FlightSchool.Drill.values()) {
            if (!FlightTargets.hasMedals(drill)) continue;
            if (!first) json.append(',');
            first = false;
            json.append("{\"id\":\"").append(drill.name()).append("\",\"silver\":").append(FlightTargets.silverMillis(drill))
                    .append(",\"gold\":").append(FlightTargets.goldMillis(drill))
                    .append(",\"single\":").append(FlightTargets.isSingleDrill(drill)).append('}');
        }
        json.append("],\"achievements\":[");
        for (Achievement achievement : Achievement.values()) {
            if (achievement.ordinal() > 0) json.append(',');
            json.append('"').append(achievement.name()).append('"');
        }
        json.append("],\"skins\":[");
        for (BirdSkin skin : BirdSkin.values()) {
            if (skin.ordinal() > 0) json.append(',');
            json.append("{\"id\":\"").append(skin.name()).append("\",\"unlockedBy\":")
                    .append(skin.unlockedBy() == null ? "null" : "\"" + skin.unlockedBy().name() + "\"").append(",\"pixels\":\"");
            for (int pixel : PixelSprites.birdPixels(Side.WHITE, 0, skin)) {
                String hex = Integer.toHexString(pixel);
                for (int i = hex.length(); i < 8; i++) json.append('0');
                json.append(hex);
            }
            json.append("\"}");
        }
        setCatalog(json.append("]}").toString());
    }

    /** The skin chosen in the lobby; the game draws it only if it is unlocked. */
    static String equippedSkin() {
        if (equipped == null) equipped = storedSkin();
        return equipped;
    }

    /** Online: records the finished match once and draws the equipped skin on this player's bird. */
    static void online(PeerMatch match, GameRenderer renderer) {
        if (online == null) online = new ProgressRules(ProgressStore.local());
        if (!recordedOnline && match.isStarted() && match.getSession().isGameOver()) {
            recordedOnline = true;
            online.recordOnlineMatch();
        }
        BirdSkins skins = BirdSkins.forOwnSide(online.resolveSkin(equippedSkin()), match.getOwnSide());
        renderer.setBirdSkins(skins.white(), skins.black());
    }

    @JSBody(params = "json", script = "if (window.FlappyProgress) window.FlappyProgress.setCatalog(json);")
    private static native void setCatalog(String json);

    @JSBody(script = "try { return window.FlappyProgress ? window.FlappyProgress.skin() : (localStorage.getItem('flappy-chess-skin') || ''); } catch (error) { return ''; }")
    private static native String storedSkin();
}
