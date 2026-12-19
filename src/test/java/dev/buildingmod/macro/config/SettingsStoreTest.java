package dev.buildingmod.macro.config;

import dev.buildingmod.macro.api.Settings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SettingsStoreTest {
    @TempDir
    Path tmp;

    @Test
    void roundTripAndBadValuesKeepDefaults() throws Exception {
        Path f = tmp.resolve("settings.json");
        int oldReps = Settings.repetitions;
        boolean oldEat = Settings.autoEat;
        try {
            Settings.repetitions = 7;
            Settings.autoEat = false;
            Settings.balanceScoreboardHint = "Money";
            SettingsStore.save(f);
            Settings.repetitions = 1;
            Settings.autoEat = true;
            Settings.balanceScoreboardHint = "";
            SettingsStore.load(f);
            assertEquals(7, Settings.repetitions);
            assertFalse(Settings.autoEat);
            assertEquals("Money", Settings.balanceScoreboardHint);

            Files.writeString(f, "{\"repetitions\":\"lots\",\"autoEat\":\"maybe\",\"unknownKey\":5}");
            SettingsStore.load(f);
            assertEquals(7, Settings.repetitions);
            assertFalse(Settings.autoEat);
        } finally {
            Settings.repetitions = oldReps;
            Settings.autoEat = oldEat;
            Settings.balanceScoreboardHint = "";
        }
    }

    @Test
    void everySettingsFieldIsEditable() {
        assertTrue(SettingsStore.fields().size() >= 11);
    }

    @Test
    void checkRejectsBadValuesWithoutChangingAnything() throws Exception {
        java.lang.reflect.Field eatAt = Settings.class.getField("autoEatAtFood");
        java.lang.reflect.Field eat = Settings.class.getField("autoEat");
        int old = Settings.autoEatAtFood;
        assertThrows(NumberFormatException.class, () -> SettingsStore.check(eatAt, "abc"));
        assertThrows(IllegalArgumentException.class, () -> SettingsStore.check(eat, "maybe"));
        SettingsStore.check(eatAt, " 14 ");
        SettingsStore.check(eat, "FALSE");
        assertEquals(old, Settings.autoEatAtFood);
    }
}
