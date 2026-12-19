package dev.buildingmod.macro.config;

import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Records where an item comes from. The settings screen closes, a 3 s countdown shows over the
 * hotbar slot, then:
 * CHEST: the first container the player opens while looking at a block is saved; done when it closes.
 * SHOP: every command and every click in a container GUI is saved; done when a GUI closes and the
 * player has more of the item than before (quantity = the difference), or when the settings key
 * (M) is pressed again. Times out after 2 minutes.
 */
public final class SetupRecorder {
    public enum Phase { IDLE, COUNTDOWN, RECORDING }

    public static final int COUNTDOWN_TICKS = 60;
    private static final int TIMEOUT_TICKS = 20 * 120;
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder");

    private static Phase phase = Phase.IDLE;
    private static ItemSources.Kind kind;
    private static String itemId;
    private static int ticks;
    private static int countBefore;
    private static final List<ItemSources.ShopStep> steps = new ArrayList<>();
    private static ItemSources.ChestSource chest;
    private static Runnable onDone;
    /** Set by finish(); run on the next tick so we never open a screen while one is being closed. */
    private static Runnable pendingDone;
    private static Field hoveredSlotField;

    private SetupRecorder() {}

    public static boolean isActive() {
        return phase != Phase.IDLE;
    }

    public static Phase phase() {
        return phase;
    }

    public static String itemId() {
        return itemId;
    }

    public static ItemSources.Kind kind() {
        return kind;
    }

    /** Seconds left in the countdown (3, 2, 1), or 0 when not counting down. */
    public static int countdownSeconds() {
        return phase == Phase.COUNTDOWN ? (COUNTDOWN_TICKS - ticks + 19) / 20 : 0;
    }

    /** Closes any screen and starts the countdown. afterDone runs (on the client thread) when finished. */
    public static void start(Minecraft mc, String item, ItemSources.Kind k, Runnable afterDone) {
        itemId = item;
        kind = k;
        onDone = afterDone;
        steps.clear();
        chest = null;
        ticks = 0;
        phase = Phase.COUNTDOWN;
        mc.gui.setScreen(null);
    }

    public static void cancel(Minecraft mc, String why) {
        if (phase == Phase.IDLE) return;
        phase = Phase.IDLE;
        say(mc, "■ Cancelled, nothing was saved: " + why + ".");
    }

    static void register() {
        ClientSendMessageEvents.COMMAND.register(command -> {
            if (phase == Phase.RECORDING && kind == ItemSources.Kind.SHOP) steps.add(ItemSources.ShopStep.command(command));
        });
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (phase != Phase.RECORDING || !isWorldContainer(screen)) return;
            if (kind == ItemSources.Kind.CHEST) {
                if (chest == null && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                        && mc.level != null) {
                    BlockPos p = hit.getBlockPos();
                    chest = new ItemSources.ChestSource(mc.level.dimension().identifier().toString(),
                            p.getX(), p.getY(), p.getZ(), screen.getTitle().getString());
                    ScreenEvents.remove(screen).register(s -> finish(mc));
                }
            } else {
                String title = screen.getTitle().getString();
                ScreenMouseEvents.beforeMouseClick(screen).register((s, click) -> onShopClick(s, title, click));
                ScreenEvents.remove(screen).register(s -> {
                    if (phase == Phase.RECORDING && count(mc) > countBefore) finish(mc);
                });
            }
        });
    }

    private static boolean isWorldContainer(Screen screen) {
        return screen instanceof AbstractContainerScreen<?> && !(screen instanceof InventoryScreen)
                && !(screen instanceof CreativeModeInventoryScreen);
    }

    private static void onShopClick(Screen screen, String title, MouseButtonEvent click) {
        if (phase != Phase.RECORDING) return;
        Slot slot = hoveredSlot(screen);
        if (slot == null) return;
        boolean shift = (click.modifiers() & 1) != 0; // GLFW_MOD_SHIFT
        ItemStack st = slot.getItem();
        String id = st.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
        steps.add(ItemSources.ShopStep.click(title, slot.index, click.button(), shift ? "QUICK_MOVE" : "PICKUP", id));
    }

    /** AbstractContainerScreen.hoveredSlot is protected; names are not obfuscated in 26.x. */
    private static Slot hoveredSlot(Screen screen) {
        try {
            if (hoveredSlotField == null) {
                hoveredSlotField = AbstractContainerScreen.class.getDeclaredField("hoveredSlot");
                hoveredSlotField.setAccessible(true);
            }
            return (Slot) hoveredSlotField.get(screen);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("Cannot read the hovered slot", e);
            return null;
        }
    }

    static void tick(Minecraft mc) {
        if (pendingDone != null && mc.gui.screen() == null) {
            Runnable r = pendingDone;
            pendingDone = null;
            r.run();
        }
        if (phase == Phase.IDLE) return;
        if (mc.player == null) {
            phase = Phase.IDLE;
            return;
        }
        ticks++;
        if (phase == Phase.COUNTDOWN) {
            if (ticks >= COUNTDOWN_TICKS) {
                phase = Phase.RECORDING;
                ticks = 0;
                countBefore = count(mc);
                say(mc, kind == ItemSources.Kind.CHEST
                        ? "● Now walk to the chest with " + nice(itemId) + " and open it."
                        : "● Now buy " + nice(itemId) + " in /shop like you normally do. Then close the shop.");
            }
        } else if (ticks > TIMEOUT_TICKS) {
            cancel(mc, "it took longer than 2 minutes");
        }
    }

    /** Saves what was recorded (if enough) and ends the setup. */
    public static void finish(Minecraft mc) {
        if (phase == Phase.IDLE) return;
        if (phase == Phase.COUNTDOWN) {
            cancel(mc, "you stopped it during the countdown");
            return;
        }
        phase = Phase.IDLE;
        if (kind == ItemSources.Kind.CHEST) {
            if (chest == null) {
                say(mc, "⚠ No chest was opened, so nothing was saved. Try again and open the chest.");
                return;
            }
            ItemSources.addChest(itemId, chest);
            say(mc, "✔ Saved the chest at " + chest.x() + " " + chest.y() + " " + chest.z() + " for " + nice(itemId) + ".");
        } else {
            int got = count(mc) - countBefore;
            if (steps.isEmpty() || got <= 0) {
                say(mc, "⚠ You didn't get any " + nice(itemId) + ", so nothing was saved. Try again and buy it once.");
                return;
            }
            ItemSources.setShop(itemId, new ItemSources.ShopSource(List.copyOf(steps), got));
            say(mc, "✔ Saved how to buy " + nice(itemId) + " (" + got + " each time).");
        }
        ItemSources.saveQuietly();
        pendingDone = onDone;
    }

    /** How many of the item the player carries (main inventory + hotbar). */
    public static int count(Minecraft mc) {
        if (mc.player == null || itemId == null) return 0;
        int n = 0;
        for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) {
            if (!s.isEmpty() && BuiltInRegistries.ITEM.getKey(s.getItem()).toString().equals(itemId)) n += s.getCount();
        }
        return n;
    }

    /** "minecraft:oak_planks" -> "oak planks". */
    private static String nice(String id) {
        if (id == null) return "";
        return (id.contains(":") ? id.substring(id.indexOf(':') + 1) : id).replace('_', ' ');
    }

    private static void say(Minecraft mc, String text) {
        if (mc.player != null) dev.buildingmod.macro.ui.Notice.show(text, 70);
    }
}
