package dev.buildingmod.macro.inventory;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.action.CapturedEvent;
import dev.buildingmod.macro.extract.EventSource;
import dev.buildingmod.macro.extract.ExtractInit;
import dev.buildingmod.macro.extract.EventTypes;
import dev.buildingmod.macro.playback.TimelineHook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Timeline mode (tick-exact replay) in CREATIVE: shortly before a tick where the recording placed a block,
 * the hotbar slot the recording used gets that block from the creative inventory, if it isn't there already.
 * So a recording replays in creative even with an empty or different hotbar, with no screen and no pause.
 *
 * Only acts in creative mode; survival is the hotbar thread's hook (pulls from the inventory).
 */
final class CreativeTimelineHook implements TimelineHook {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/creative");
    /** Fill the slot this many ticks ahead of the place, so it is there even if the frames shift a little. */
    static final int LOOKAHEAD = 2;

    /** Recording being replayed and its PLACE ticks -> item id. */
    private Recording current;
    private Map<Integer, String> places = Map.of();

    @Override
    public void onStart(Minecraft mc, Recording recording) {
        load(recording);
    }

    @Override
    public void onStop(Minecraft mc) {
        current = null;
        places = Map.of();
    }

    @Override
    public void beforeFrame(Minecraft mc, LocalPlayer p, Recording recording, int tick, Frame f) {
        if (recording == null || tick < 0 || !CreativeSupply.active(mc)) return;
        if (recording != current) load(recording);
        if (places.isEmpty()) return;
        List<Frame> frames = recording.frames();
        for (int t = tick; t <= tick + LOOKAHEAD && t < frames.size(); t++) {
            String item = places.get(t);
            if (item == null) continue;
            int slot = dev.buildingmod.macro.playback.FrameDriver.slotUsed(recording, frames.get(t));
            if (slot < 0 || slot > 8) continue;
            CreativeSupply.giveToSlot(mc, slot, item);
        }
    }

    private void load(Recording recording) {
        current = recording;
        places = placesOf(recording, ExtractInit.events);
    }

    /** Tick -> item id of every PLACE event of the recording (block ids turned into their item). */
    static Map<Integer, String> placesOf(Recording recording, EventSource source) {
        if (recording == null || source == null) return Map.of();
        try {
            Map<Integer, String> out = new HashMap<>();
            for (CapturedEvent e : source.eventsFor(recording)) {
                if (!EventTypes.PLACE.equals(e.type()) || e.id() == null || e.id().isEmpty()) continue;
                out.putIfAbsent(e.tick(), InventoryModule.itemFor(e.id()));
            }
            return out;
        } catch (Exception | LinkageError e) {
            LOG.warn("Could not read the events of '{}'", recording.name(), e);
            return Map.of();
        }
    }
}
