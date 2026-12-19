package dev.buildingmod.macro.reconnect;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.buildingmod.macro.config.ConfigPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** Per-server lobby rules in config/macrorecorder/reconnect.json. */
public final class ReconnectConfig {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/reconnect");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final class FileData {
        int version = 1;
        List<ServerRule> servers = new ArrayList<>();
    }

    private static List<ServerRule> servers = new ArrayList<>();

    private ReconnectConfig() {}

    static Path file() {
        return ConfigPaths.root().resolve("reconnect.json");
    }

    public static List<ServerRule> servers() { return servers; }

    /** The enabled rule for this address, or null. */
    public static ServerRule find(String address) {
        for (ServerRule r : servers) if (r.enabled && ReconnectLogic.sameServer(r.address, address)) return r;
        return null;
    }

    static void load() {
        Path f = file();
        if (!Files.exists(f)) return;
        try {
            FileData d = fromJson(Files.readString(f, StandardCharsets.UTF_8));
            servers = d.servers;
        } catch (Exception e) {
            LOG.warn("Could not read {}", f, e);
        }
    }

    static boolean save() {
        Path f = file();
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, toJson(servers), StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            LOG.warn("Could not save {}", f, e);
            return false;
        }
    }

    static String toJson(List<ServerRule> list) {
        FileData d = new FileData();
        d.servers = new ArrayList<>(list);
        return GSON.toJson(d);
    }

    static FileData fromJson(String json) {
        FileData d = GSON.fromJson(json, FileData.class);
        if (d == null) d = new FileData();
        if (d.servers == null) d.servers = new ArrayList<>();
        d.servers.removeIf(r -> r == null);
        for (ServerRule r : d.servers) r.sanitize();
        return d;
    }

    /** For tests. */
    static List<ServerRule> parse(String json) { return fromJson(json).servers; }
}
