package dev.buildingmod.macro.coop.background;

import org.junit.jupiter.api.Test;

import static dev.buildingmod.macro.coop.background.BackgroundRun.Hold.Step.*;
import static org.junit.jupiter.api.Assertions.*;

class BackgroundRunTest {
    @Test void holdsDuringARunAndGivesThePlayersOptionBack() {
        BackgroundRun.Hold h = new BackgroundRun.Hold();
        assertEquals(IDLE, h.update(false, true));
        assertEquals(BEGIN, h.update(true, true));      // run starts: remember "pause on lost focus = on"
        assertTrue(h.holding());
        assertEquals(KEEP, h.update(true, false));      // the option is off while it runs
        assertEquals(KEEP, h.update(true, true));       // F3+P mid-run does not change what is restored
        assertEquals(END, h.update(false, false));
        assertTrue(h.saved(), "the player's own setting comes back");
        assertFalse(h.holding());
        assertEquals(IDLE, h.update(false, true));
    }

    @Test void playerWhoTurnedItOffKeepsItOff() {
        BackgroundRun.Hold h = new BackgroundRun.Hold();
        assertEquals(BEGIN, h.update(true, false));
        assertEquals(END, h.update(false, false));
        assertFalse(h.saved());
    }

    @Test void aNewRunRemembersAgain() {
        BackgroundRun.Hold h = new BackgroundRun.Hold();
        h.update(true, true);
        h.update(false, false);
        assertEquals(BEGIN, h.update(true, false));
        assertEquals(END, h.update(false, false));
        assertFalse(h.saved());
    }

    @Test void appNapOnlyOnMac() {
        assertTrue(MacAppNap.isMac("Mac OS X"));
        assertFalse(MacAppNap.isMac("Windows 11"));
        assertFalse(MacAppNap.isMac("Linux"));
        MacAppNap.begin();   // off macOS: nothing happens, nothing throws
        if (!MacAppNap.isMac(System.getProperty("os.name", ""))) assertFalse(MacAppNap.active());
        MacAppNap.end();
        assertFalse(MacAppNap.active());
    }
}
