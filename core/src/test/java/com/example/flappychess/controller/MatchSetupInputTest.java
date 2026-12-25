package com.example.flappychess.controller;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.InputMultiplexer;
import com.example.flappychess.model.BirdSkin;
import com.example.flappychess.model.MatchSettings;
import com.example.flappychess.model.SoloSettings;
import com.github.bhlangonijr.chesslib.Side;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MatchSetupInputTest {
    @Test void setupConsumesFlightKeysAndEnterStartsWithTheSelectedSettings() {
        AtomicReference<MatchSetup> setup = new AtomicReference<>(new MatchSetup(MatchSettings.DEFAULT));
        AtomicInteger starts = new AtomicInteger();
        MatchSetup chosen = setup.get();
        LocalMatch match = new LocalMatch(MatchSettings.UNTIMED);
        MatchSetupInput input = new MatchSetupInput(setup::get, () -> { starts.incrementAndGet(); setup.set(null); });
        InputMultiplexer routing = new InputMultiplexer(input, match);
        assertTrue(routing.keyDown(Keys.S));
        routing.keyUp(Keys.S);
        assertFalse(match.getSession().getWhite().isDashing());
        routing.keyDown(Keys.RIGHT); // Local friend -> computer.
        assertNotNull(chosen.soloSettings());
        routing.keyDown(Keys.DOWN); // Color.
        routing.keyDown(Keys.DOWN); // Time.
        assertEquals(MatchSetup.Option.TIME, chosen.focus());
        routing.keyDown(Keys.RIGHT);
        assertEquals(MatchSettings.minutes(10, 0), chosen.settings());
        routing.keyDown(Keys.LEFT);
        assertEquals(MatchSettings.DEFAULT, chosen.settings());
        routing.keyDown(Keys.ENTER);
        routing.keyUp(Keys.ENTER);
        assertEquals(1, starts.get());
        assertNull(setup.get());
        routing.keyDown(Keys.S);
        assertTrue(match.getSession().getWhite().isDashing(), "S remains Dash after setup closes");
        assertEquals(1, starts.get());
    }

    @Test void tabWrapsFocusAndSpaceChangesChoicesOrStarts() {
        MatchSetup setup = new MatchSetup(MatchSettings.DEFAULT);
        AtomicInteger starts = new AtomicInteger();
        MatchSetupInput input = new MatchSetupInput(() -> setup, starts::incrementAndGet);
        input.keyDown(Keys.SPACE);
        assertNotNull(setup.soloSettings());
        for (int i = 0; i < MatchSetup.Option.values().length; i++) input.keyDown(Keys.TAB);
        assertEquals(MatchSetup.Option.OPPONENT, setup.focus());
        input.keyDown(Keys.UP);
        assertEquals(MatchSetup.Option.START, setup.focus());
        input.keyDown(Keys.SPACE);
        assertEquals(1, starts.get());
        setup.focus(MatchSetup.Option.CHESS);
        String chess = setup.chessLabel();
        input.keyDown(Keys.LEFT);
        input.keyDown(Keys.RIGHT);
        assertEquals(chess, setup.chessLabel());
        setup.focus(MatchSetup.Option.FLIGHT);
        String flight = setup.flightLabel();
        input.keyDown(Keys.LEFT);
        input.keyDown(Keys.RIGHT);
        assertEquals(flight, setup.flightLabel());
    }

    @Test void skinRowOffersTheClassicBirdAndUnlockedSkinsOnly() {
        MatchSetup setup = new MatchSetup(MatchSettings.DEFAULT);
        MatchSetupInput input = new MatchSetupInput(() -> setup, () -> { });
        assertEquals(BirdSkin.CLASSIC, setup.skin(), "Without progress only the classic bird is offered");
        assertEquals(1, setup.skinCount());
        setup.focus(MatchSetup.Option.SKIN);
        input.keyDown(Keys.RIGHT);
        assertEquals(BirdSkin.CLASSIC, setup.skin());

        // Locked skins and the classic bird's own entry are never duplicated or offered.
        setup.offerSkins(List.of(BirdSkin.BOWTIE, BirdSkin.SCARF, BirdSkin.CLASSIC), BirdSkin.SCARF);
        assertEquals(3, setup.skinCount());
        assertEquals(BirdSkin.SCARF, setup.skin(), "The equipped skin is selected first");
        input.keyDown(Keys.RIGHT);
        assertEquals(BirdSkin.BOWTIE, setup.skin());
        input.keyDown(Keys.RIGHT);
        assertEquals(BirdSkin.CLASSIC, setup.skin(), "Right wraps to the classic bird");
        input.keyDown(Keys.LEFT);
        assertEquals(BirdSkin.BOWTIE, setup.skin());
        input.keyDown(Keys.SPACE);
        assertEquals(BirdSkin.CLASSIC, setup.skin(), "Space changes the focused skin like the other options");
        setup.offerSkins(List.of(), BirdSkin.CROWN);
        assertEquals(BirdSkin.CLASSIC, setup.skin(), "A locked equipped skin falls back to the classic bird");
        assertEquals(MatchSettings.DEFAULT, setup.settings(), "The skin never changes the match settings");
    }

    @Test void skinDressesPlayerOnesBirdOrTheHumansBirdAgainstTheComputer() {
        MatchSetup setup = new MatchSetup(MatchSettings.DEFAULT);
        assertEquals(Side.WHITE, setup.skinSide());
        setup.toggleOpponent();
        setup.changeColor();
        assertEquals(SoloSettings.DEFAULT.humanSide().flip(), setup.soloSettings().humanSide());
        assertEquals(setup.soloSettings().humanSide(), setup.skinSide());
        setup.toggleOpponent();
        assertEquals(Side.WHITE, setup.skinSide(), "Local play dresses Player 1's bird, White in round one");
    }
}
