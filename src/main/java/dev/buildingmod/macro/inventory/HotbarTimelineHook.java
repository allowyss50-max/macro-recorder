package dev.buildingmod.macro.inventory;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.CapturedEvent;
import dev.buildingmod.macro.capture.EventRecorder;
import dev.buildingmod.macro.playback.KeyDriver;
import dev.buildingmod.macro.playback.TimelineHook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Timeline playback (recorded frames replayed tick by tick): on ticks where the recording placed a block
 * or used an item, the recorded hotbar slot gets the recorded item first, so the click lands with the
 * right item although a stack ran out, the inventory is laid out differently, or the loop goes round again.
 *
 * Everything happens inside the same tick with one inventory swap click, which the client applies at once:
 * the replay never waits for it, so walking and turning go on without a hitch. Up to {@link #LOOKAHEAD}
 * ticks early, an empty or unused slot is filled already, so the item shows in the hotbar before it is used.
 *
 * Survival only: in creative the creative-items workstream fills the slot from the creative inventory.
 * When the item is nowhere in the inventory, the click is held back (never the wrong block) and the player
 * is told once per item.
 */
final class HotbarTimelineHook implements TimelineHook {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/inventory");
    /** How far ahead a slot is filled (only slots that are empty or not used until then). */
    static final int LOOKAHEAD = 10;

    private Recording loadedFor;
    private RecordedItems items = RecordedItems.NONE;
    private final Set<String> warned = new HashSet<>();
    private int lastTick = -1;
    /** The click of this tick must not happen (item missing, another block in the slot). */
    private boolean holdBackClick;

    @Override
    public void onStart(Minecraft mc, Recording recording) {
        load(recording);
        warned.clear();
        lastTick = -1;
    }

    @Override
    public void onStop(Minecraft mc) {
        holdBackClick = false;
    }

    @Override
    public void beforeFrame(Minecraft mc, LocalPlayer p, Recording recording, int tick, Frame f) {
        holdBackClick = false;
        if (recording == null || tick < 0 || p == null || mc.gameMode == null) return;
        if (recording != loadedFor) load(recording);
        // The executor does not call onStart: a tick going back means a new run (or the next loop).
        if (tick < lastTick) warned.clear();
        lastTick = tick;
        if (items.isEmpty()) return;
        if (p.isCreative()) return; // creative: the creative-items hook (CreativeTimelineHook) fills the slot
        if (p.containerMenu != p.inventoryMenu) return; // a container is open: its menu takes the clicks

        int slot = dev.buildingmod.macro.playback.FrameDriver.slotUsed(recording, f);
        String wanted = items.at(tick);
        if (wanted != null && slot >= 0 && slot <= 8) {
            if (!fill(mc, p, slot, wanted)) {
                ItemStack inSlot = p.getInventory().getItem(slot);
                // Never place a different block than the recording did.
                holdBackClick = inSlot.getItem() instanceof BlockItem;
                if (warned.add(wanted)) {
                    InvUtil.say(mc, "§eOut of " + shortId(wanted) + ": skipping where the recording used it");
                }
            }
        }
        prefill(mc, p, recording, tick, slot);
    }

    @Override
    public void afterFrame(Minecraft mc, LocalPlayer p, Recording recording, int tick, Frame f) {
        if (!holdBackClick || mc.options == null) return;
        holdBackClick = false;
        KeyDriver.release(mc.options.keyUse);
    }

    /** Fill the slot of the next use within LOOKAHEAD ticks early, when that does not disturb anything. */
    private void prefill(Minecraft mc, LocalPlayer p, Recording recording, int tick, int selectedNow) {
        Map.Entry<Integer, String> next = items.nextAfter(tick, tick + LOOKAHEAD);
        if (next == null) return;
        List<Frame> frames = recording.frames();
        int at = next.getKey();
        if (at >= frames.size()) return;
        int slot = dev.buildingmod.macro.playback.FrameDriver.slotUsed(recording, frames.get(at));
        if (slot < 0 || slot > 8 || slot == selectedNow) return; // the hand: only change it on time
        Inventory inv = p.getInventory();
        String there = InvUtil.id(inv.getItem(slot));
        if (there.equals(next.getValue())) return;
        // Only an empty slot, or one whose item is not used again before then.
        if (!there.isEmpty() && items.usedBetween(there, tick, at)) return;
        fill(mc, p, slot, next.getValue());
    }

    /** Puts `wanted` into hotbar slot `slot` with one swap click. True if it is there now. */
    static boolean fill(Minecraft mc, LocalPlayer p, int slot, String wanted) {
        Inventory inv = p.getInventory();
        if (wanted.equals(InvUtil.id(inv.getItem(slot)))) return true;
        String[] ids = InvUtil.ids(inv);
        int[] counts = new int[36];
        for (int i = 0; i < 36; i++) counts[i] = inv.getItem(i).getCount();
        int from = RecordedItems.source(ids, counts, slot, wanted);
        if (from < 0) return false;
        // InventoryMenu ids: main inventory 9..35 as is, hotbar 0..8 -> 36..44. SWAP button = hotbar slot.
        int menuSlot = from < 9 ? 36 + from : from;
        mc.gameMode.handleContainerInput(p.inventoryMenu.containerId, menuSlot, slot, ContainerInput.SWAP, p);
        boolean ok = wanted.equals(InvUtil.id(inv.getItem(slot)));
        if (!ok) LOG.debug("Swap of {} into hotbar slot {} did not land", wanted, slot);
        return ok;
    }

    private void load(Recording recording) {
        loadedFor = recording;
        items = RecordedItems.NONE;
        if (recording == null) return;
        EventRecorder rec = EventRecorder.get();
        if (rec == null) return;
        try {
            List<CapturedEvent> events = rec.log().eventsFor(recording);
            items = RecordedItems.of(events, InventoryModule::itemFor);
        } catch (Exception e) {
            LOG.warn("Could not read the events of {}; hotbar refill off for it", recording.name(), e);
        }
    }

    private static String shortId(String id) {
        return id.startsWith("minecraft:") ? id.substring(10) : id;
    }
}
