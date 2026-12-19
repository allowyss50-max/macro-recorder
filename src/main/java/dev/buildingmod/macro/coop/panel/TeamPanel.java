package dev.buildingmod.macro.coop.panel;

import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.modules.Executor;
import dev.buildingmod.macro.api.v4.BuildRun;
import dev.buildingmod.macro.api.v4.RunListener;
import dev.buildingmod.macro.coop.net.CoopListener;
import dev.buildingmod.macro.coop.net.CoopNet;
import dev.buildingmod.macro.coop.net.CoopNode;
import dev.buildingmod.macro.ui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * X7 game glue: once a second this window sends its own {@link TeamStatus} to the other co-op windows
 * and keeps the last status each of them sent. The "☻ Team" screen only reads {@link #self()} and
 * {@link #others()}.
 */
public final class TeamPanel implements RunListener {
    /** A member whose last status is older than this is shown as "no news". */
    public static final long STALE_MS = 5_000;
    private static final int SEND_EVERY_TICKS = 20;

    public record Received(TeamStatus status, long receivedAt) {}

    private final Map<String, Received> others = new ConcurrentHashMap<>();
    private volatile TeamStatus self;
    private CoopNode attached;
    private int ticks;
    private volatile boolean sendNow;

    // what the executor is running (from RunListener)
    private volatile String program = "";
    private volatile int placed;
    private volatile String lastStop = "";

    // ---- RunListener ----

    @Override
    public void started(Minecraft mc, MacroProgram p, BuildRun run, Start how) {
        if (how != Start.FIX_PASS) placed = 0;
        program = p == null || p.name() == null ? "" : p.name();
        lastStop = "";
        sendNow = true;
    }

    @Override
    public void blockPlaced(Minecraft mc, BlockPos pos, String blockId) {
        placed++;
    }

    @Override
    public void stopped(Minecraft mc, String reason) {
        lastStop = reason == null || reason.isBlank() ? "Stopped" : reason;
        sendNow = true;
    }

    @Override
    public void finished(Minecraft mc, dev.buildingmod.macro.api.v4.BuildReport report) {
        lastStop = "";
        sendNow = true;
    }

    // ---- tick ----

    public void tick(Minecraft mc) {
        CoopNode node = CoopNet.node();
        if (node != attached) attach(node);
        if (++ticks % SEND_EVERY_TICKS != 0 && !sendNow) return;
        sendNow = false;
        TeamStatus s = build(mc);
        self = s;
        if (s != null && node != null && node.isActive()) node.broadcast(TeamStatus.TYPE, s.toJson());
        prune(node);
    }

    private void attach(CoopNode node) {
        attached = node;
        others.clear();
        if (node == null) return;
        node.on(TeamStatus.TYPE, (from, body) -> {
            if (from == null || from.equals(node.selfName())) return;
            others.put(from, new Received(TeamStatus.fromJson(from, body), System.currentTimeMillis()));
        });
        node.addListener(new CoopListener() {
            @Override
            public void memberJoined(String player) {
                sendNow = true; // the new window sees us at once
            }

            @Override
            public void memberLeft(String player) {
                others.remove(player);
            }
        });
    }

    private void prune(CoopNode node) {
        if (node == null || !node.isActive()) {
            others.clear();
            return;
        }
        List<String> members = node.members();
        others.keySet().removeIf(p -> !members.contains(p));
    }

    // ---- reading (screen) ----

    public TeamStatus self() {
        return self;
    }

    /** Other windows in member order (leader first). Members that sent nothing yet are left out. */
    public List<Received> others() {
        CoopNode node = CoopNet.node();
        List<Received> out = new ArrayList<>();
        if (node == null) return out;
        for (String m : node.members()) {
            Received r = others.get(m);
            if (r != null) out.add(r);
        }
        return out;
    }

    /** Members that are connected but have not sent a status yet (older mod version, just joined). */
    public List<String> silentMembers() {
        CoopNode node = CoopNet.node();
        List<String> out = new ArrayList<>();
        if (node == null) return out;
        for (String m : node.members()) {
            if (!m.equals(node.selfName()) && !others.containsKey(m)) out.add(m);
        }
        return out;
    }

    // ---- own status ----

    TeamStatus build(Minecraft mc) {
        LocalPlayer p = mc.player;
        String name = mc.getUser() == null ? "?" : mc.getUser().getName();
        if (p == null || mc.level == null) {
            return new TeamStatus(name, TeamStatus.State.OFFLINE, "Not in a world", -1, placed, 0, 20, 0, 0, 0, 0, "",
                    "", 0, Map.of(), System.currentTimeMillis());
        }
        TeamStatus.State state;
        String activity;
        double progress = -1;
        Executor ex = Services.executor;
        if (MacroServices.capture != null && MacroServices.capture.isRecording()) {
            state = TeamStatus.State.RECORDING;
            activity = "Recording";
        } else if (ex != null && ex.isRunning()) {
            progress = ex.progress();
            String what = program.isEmpty() ? "Building" : "Building \"" + program + "\"";
            if (ex.isPaused()) {
                state = TeamStatus.State.PAUSED;
                activity = "Paused (" + what + ")";
            } else if (Services.safety != null && Services.safety.isHandling()) {
                state = TeamStatus.State.BUILDING;
                activity = "Staying safe (eating or getting out)";
            } else {
                state = TeamStatus.State.BUILDING;
                activity = what;
            }
        } else if (MacroServices.playback != null && MacroServices.playback.isPlaying()) {
            state = TeamStatus.State.PLAYING;
            activity = "Playing a recording";
        } else if (!lastStop.isEmpty()) {
            state = TeamStatus.State.STOPPED;
            activity = "Stopped: " + lastStop;
        } else {
            state = TeamStatus.State.IDLE;
            activity = "Waiting (nothing to do)";
        }

        Inventory inv = p.getInventory();
        List<Map.Entry<String, Integer>> stacks = new ArrayList<>();
        int free = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) free++;
            else stacks.add(new AbstractMap.SimpleEntry<>(Ui.itemId(s), s.getCount()));
        }
        Map<String, Integer> items = new LinkedHashMap<>(TeamStatus.summarize(stacks, TeamStatus.MAX_ITEMS));
        BlockPos b = p.blockPosition();
        return new TeamStatus(name, state, activity, progress, placed, p.getHealth(), p.getMaxHealth(),
                p.getFoodData().getFoodLevel(), b.getX(), b.getY(), b.getZ(),
                mc.level.dimension().identifier().toString(), Ui.heldItemId(), free, items, System.currentTimeMillis());
    }
}
