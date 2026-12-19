package dev.buildingmod.macro.ui;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.config.ConfigPaths;
import dev.buildingmod.macro.config.ShareFile;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** X8 helpers shared by My recordings and the Import screen: author name, open folder, dropped files. */
public final class SharedFiles {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");

    private SharedFiles() {}

    public record Result(boolean ok, String message) {}

    /** The player's name, written into shared files as "by ...". */
    public static String author() {
        try {
            return Minecraft.getInstance().getUser().getName();
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * Opens the folder in Explorer / Finder. Uses the game's own helper (Util.getPlatform().openPath),
     * looked up by name so a package move in a future Minecraft version can't break the build.
     */
    public static boolean openFolder(Path dir) {
        try {
            Files.createDirectories(dir);
        } catch (Exception e) {
            return false;
        }
        for (String cls : new String[] {"net.minecraft.util.Util", "net.minecraft.Util"}) {
            try {
                Object platform = Class.forName(cls).getMethod("getPlatform").invoke(null);
                for (Method m : platform.getClass().getMethods()) {
                    if (m.getName().equals("openPath") && m.getParameterCount() == 1
                            && m.getParameterTypes()[0] == Path.class) {
                        m.invoke(platform, dir);
                        return true;
                    }
                }
                for (Method m : platform.getClass().getMethods()) {
                    if (m.getName().equals("openFile") && m.getParameterCount() == 1
                            && m.getParameterTypes()[0] == File.class) {
                        m.invoke(platform, dir.toFile());
                        return true;
                    }
                }
            } catch (ClassNotFoundException e) {
                // try the next name
            } catch (Exception e) {
                LOG.warn("Could not open {}", dir, e);
                return false;
            }
        }
        LOG.warn("No way to open folders found; folder is {}", dir);
        return false;
    }

    /** Files dragged onto the window: copy each recording into shared/ and add it to My recordings. */
    public static Result importDropped(List<Path> files) {
        if (Services.library == null) return new Result(false, "The recordings list did not load. Restart the game.");
        List<String> added = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (Path f : files) {
            String fn = f.getFileName().toString();
            String lower = fn.toLowerCase();
            if (!lower.endsWith(ShareFile.EXT) && !lower.endsWith(".json")) {
                failed.add(fn + " (not a recording file)");
                continue;
            }
            try {
                MacroProgram p = Services.library.importFrom(f);
                added.add(p.name());
                Path keep = ConfigPaths.shared().resolve(fn);
                if (!Files.exists(keep)) {
                    Files.createDirectories(keep.getParent());
                    Files.copy(f, keep, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Exception e) {
                failed.add(String.valueOf(e.getMessage()));
            }
        }
        if (added.isEmpty() && failed.isEmpty()) return new Result(false, "Nothing was dropped.");
        StringBuilder sb = new StringBuilder();
        if (!added.isEmpty()) sb.append("Added: ").append(String.join(", ", added)).append(". ");
        if (!failed.isEmpty()) sb.append("Could not add: ").append(String.join(", ", failed)).append('.');
        return new Result(failed.isEmpty(), sb.toString().trim());
    }
}
