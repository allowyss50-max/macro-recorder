package dev.buildingmod.macro.homes;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Records one home teleport the way Alex does it by hand:
 * press the key -> 3 second countdown -> type the command (e.g. /homes), click the button in the menu
 * -> the mod notices the teleport, waits for the player to land, and saves the home at the block the
 * player stands on. Press the key again to cancel. Gives up after 90 seconds without a teleport.
 */
public final class HomeRecorder {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");
    private static final int COUNTDOWN_TICKS = 60;
    private static final int TIMEOUT_TICKS = 90 * 20;
    private static final int LAND_TICKS = 20;
    private static final double TELEPORT_JUMP = 8.0;

    private enum State { IDLE, COUNTDOWN, ARMED, LANDING }

    private final HomeStore store;
    private State state = State.IDLE;
    private String name;
    private int timer;
    private int ticksSinceStep;
    private int settleTicks;
    private final List<TeleportStep> steps = new ArrayList<>();
    private final List<Double> mousePath = new ArrayList<>();
    private double lastX, lastY, lastZ;
    private String lastDim = "";
    /** 26.2+ moved the screen off Minecraft, so track it from the screen events. */
    private Screen openScreen;

    public HomeRecorder(HomeStore store) {
        this.store = store;
    }

    public boolean isActive() { return state != State.IDLE; }

    /** Start recording a home. name may be null/blank: then it comes from "/home NAME" or becomes home_N. */
    public void start(Minecraft mc, String name) {
        this.name = name == null || name.isBlank() ? null : name.trim();
        steps.clear();
        mousePath.clear();
        timer = COUNTDOWN_TICKS;
        state = State.COUNTDOWN;
        say(mc, "⌂ Saving a home: get ready… 3");
    }

    public void cancel(Minecraft mc, String why) {
        if (state == State.IDLE) return;
        state = State.IDLE;
        steps.clear();
        mousePath.clear();
        say(mc, "■ Home not saved" + (why.isEmpty() ? " (you cancelled it)." : ": " + why + "."));
    }

    // ---- events (wired in HomesInit) ----

    public void onCommand(String command) {
        if (state != State.ARMED) return;
        steps.add(TeleportStep.command(command, ticksSinceStep));
        ticksSinceStep = 0;
        if (name == null) {
            String[] parts = command.trim().split("\\s+");
            if (parts.length >= 2 && parts[0].toLowerCase().matches("home|h|homes|warp")) name = parts[1];
        }
    }

    public void onScreenOpened(Screen screen) { openScreen = screen; }

    public void onScreenRemoved(Screen screen) { if (openScreen == screen) openScreen = null; }

    public void onMouseClick(Minecraft mc, Screen screen, MouseButtonEvent event) {
        if (state != State.ARMED) return;
        int slot = -1;
        String item = "";
        if (screen instanceof AbstractContainerScreen<?> acs) {
            Slot s = hoveredSlot(acs);
            if (s != null) {
                slot = s.index;
                ItemStack st = s.getItem();
                if (!st.isEmpty()) item = BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
            }
        }
        double fx = screen.width > 0 ? event.x() / screen.width : 0;
        double fy = screen.height > 0 ? event.y() / screen.height : 0;
        double[] path = new double[mousePath.size()];
        for (int i = 0; i < path.length; i++) path[i] = mousePath.get(i);
        mousePath.clear();
        steps.add(TeleportStep.guiClick(screen.getTitle().getString(), slot, event.button(), "PICKUP", item,
                fx, fy, path, ticksSinceStep));
        ticksSinceStep = 0;
    }

    public void tick(Minecraft mc) {
        if (state == State.IDLE) return;
        LocalPlayer p = mc.player;
        if (p == null) {
            cancel(mc, "you left the world");
            return;
        }
        switch (state) {
            case COUNTDOWN -> {
                timer--;
                if (timer > 0 && timer % 20 == 0) say(mc, "⌂ Saving a home: get ready… " + (timer / 20));
                if (timer <= 0) {
                    state = State.ARMED;
                    timer = TIMEOUT_TICKS;
                    ticksSinceStep = 0;
                    remember(mc, p);
                    say(mc, "● GO! Teleport to your home now, like you always do (command or menu).");
                }
            }
            case ARMED -> {
                ticksSinceStep++;
                sampleMouse(mc);
                String dim = HomeRoutePlanner.currentDimension(mc);
                double dx = p.getX() - lastX, dy = p.getY() - lastY, dz = p.getZ() - lastZ;
                boolean jumped = Math.sqrt(dx * dx + dy * dy + dz * dz) > TELEPORT_JUMP || !dim.equals(lastDim);
                remember(mc, p);
                if (jumped) {
                    if (steps.isEmpty()) {
                        cancel(mc, "you were teleported before you typed a command or clicked a menu");
                        return;
                    }
                    settleTicks = ticksSinceStep;
                    state = State.LANDING;
                    timer = LAND_TICKS;
                    say(mc, "✔ Teleport seen! Stand still for a moment…");
                } else if (--timer <= 0) {
                    cancel(mc, "no teleport happened within 90 seconds");
                }
            }
            case LANDING -> {
                if (--timer <= 0) finish(mc, p);
            }
            default -> {}
        }
    }

    private void finish(Minecraft mc, LocalPlayer p) {
        BlockPos at = p.blockPosition();
        String n = name != null ? name : store.nextDefaultName();
        Home home = new Home(n, HomeRoutePlanner.currentDimension(mc), at.getX(), at.getY(), at.getZ(),
                steps, settleTicks + 20, System.currentTimeMillis());
        state = State.IDLE;
        steps.clear();
        try {
            store.put(home);
            say(mc, "✔ Saved home \"" + n + "\" at " + at.getX() + " " + at.getY() + " " + at.getZ() + ".");
        } catch (Exception e) {
            LOG.error("Could not save home {}", n, e);
            say(mc, "⚠ Could not save home \"" + n + "\": " + e.getMessage());
        }
    }

    private void remember(Minecraft mc, LocalPlayer p) {
        lastX = p.getX();
        lastY = p.getY();
        lastZ = p.getZ();
        lastDim = HomeRoutePlanner.currentDimension(mc);
    }

    private void sampleMouse(Minecraft mc) {
        if (openScreen == null) return;
        int w = mc.getWindow().getScreenWidth(), h = mc.getWindow().getScreenHeight();
        if (w <= 0 || h <= 0) return;
        if (mousePath.size() >= 2 * 400) return; // ~20 s of path is plenty
        mousePath.add(mc.mouseHandler.xpos() / w);
        mousePath.add(mc.mouseHandler.ypos() / h);
    }

    private static void say(Minecraft mc, String text) {
        if (mc.player != null) dev.buildingmod.macro.ui.Notice.show(text, 70);
    }

    // 26.x is not obfuscated, so the field keeps its Mojang name at runtime too.
    private static Field hoveredField;
    private static boolean hoveredLookupFailed;

    private static Slot hoveredSlot(AbstractContainerScreen<?> screen) {
        if (hoveredLookupFailed) return null;
        try {
            if (hoveredField == null) {
                hoveredField = AbstractContainerScreen.class.getDeclaredField("hoveredSlot");
                hoveredField.setAccessible(true);
            }
            return (Slot) hoveredField.get(screen);
        } catch (ReflectiveOperationException | RuntimeException e) {
            hoveredLookupFailed = true;
            LOG.warn("Cannot read the hovered slot; home clicks will replay by mouse position only", e);
            return null;
        }
    }
}
