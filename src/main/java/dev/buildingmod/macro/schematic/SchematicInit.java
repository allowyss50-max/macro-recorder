package dev.buildingmod.macro.schematic;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.v3.V3Services;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

/** V1 entry: Litematica importer in V3Services, and the K key that opens the schematic picker. */
public final class SchematicInit {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/schematic");
    static final LitematicImporter IMPORTER = new LitematicImporter();
    private static KeyMapping openKey;

    private SchematicInit() {}

    /** config/macrorecorder/schematics/ (drop .litematic files here). */
    static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("macrorecorder").resolve("schematics");
    }

    public static void init() {
        V3Services.schematics = IMPORTER;
        try {
            Files.createDirectories(dir());
        } catch (Exception e) {
            LOG.warn("Could not create {}", dir(), e);
        }
        KeyMapping.Category category =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("macrorecorder", "schematic"));
        openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.macrorecorder.schematic",
                InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));
        dev.buildingmod.macro.SafeTick.end("schematic", SchematicInit::onEndTick);
    }

    private static void onEndTick(Minecraft mc) {
        while (openKey.consumeClick()) {
            if (mc.gui.screen() == null) openScreen(mc);
        }
    }

    /** Opens the schematic picker (also called by reflection from the settings screen). */
    public static void openScreen(Minecraft mc) {
        if (mc.player != null) mc.gui.setScreen(new SchematicScreen());
    }
}
