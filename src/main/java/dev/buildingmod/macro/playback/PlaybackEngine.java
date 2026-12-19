package dev.buildingmod.macro.playback;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Playback;
import dev.buildingmod.macro.api.Recording;
import dev.buildingmod.macro.api.TrackedKeys;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

import java.util.List;

/**
 * Replays a {@link Recording}: at the start of each client tick, frame N sets the camera, the hotbar
 * slot, and for every recorded key its held state and pending click count. Minecraft then consumes
 * those inputs during the same tick exactly as if the player had pressed them.
 *
 * While a screen is open (pause menu, chat, inventory) or the window is unfocused, playback pauses and releases the keys, so the
 * player always gets control back with Esc.
 */
public class PlaybackEngine implements Playback {
    private Recording recording;
    /** keys[i] is the KeyMapping for recording.keyIds().get(i), or null if it no longer exists. */
    private KeyMapping[] keys = new KeyMapping[0];
    private int index;
    private boolean playing;
    private boolean paused;
    private boolean loop;
    private int loopsDone;

    @Override
    public void start(Minecraft mc, Recording recording, boolean loop) {
        stop(mc);
        if (recording == null || recording.isEmpty()) return;
        this.recording = recording;
        this.loop = loop;
        List<String> ids = recording.keyIds();
        keys = new KeyMapping[ids.size()];
        for (int i = 0; i < ids.size(); i++) keys[i] = TrackedKeys.byId(mc.options, ids.get(i));
        index = 0;
        loopsDone = 0;
        paused = false;
        playing = true;
        TimelineHooks.start(mc, recording);
    }

    @Override
    public void onStartTick(Minecraft mc) {
        if (!playing) return;
        LocalPlayer player = mc.player;
        if (player == null) {
            stop(mc);
            return;
        }
        // A screen is open (pause menu, chat, inventory): hold. An unfocused window keeps playing
        // (co-op runs several windows; only one can have focus).
        if (mc.gui.screen() != null || mc.isPaused()) {
            if (!paused) {
                releaseKeys();
                paused = true;
            }
            return;
        }
        paused = false;

        List<Frame> frames = recording.frames();
        if (index >= frames.size()) {
            if (!loop) {
                stop(mc);
                return;
            }
            index = 0;
            loopsDone++;
        }
        int tick = index++;
        Frame f = frames.get(tick);
        if (dev.buildingmod.macro.exec.Plan.isWait(f)) { // wait tick: no keys, camera and slot untouched
            releaseKeys();
            return;
        }
        Frame next = tick + 1 < frames.size() ? frames.get(tick + 1) : loop ? frames.get(0) : null;
        if (next != null && dev.buildingmod.macro.exec.Plan.isWait(next)) next = null;
        FrameDriver.apply(mc, player, recording, tick, keys, f, next, 0f);
    }

    private void releaseKeys() {
        FrameDriver.release(keys);
    }

    @Override
    public void stop(Minecraft mc) {
        if (playing) {
            releaseKeys();
            TimelineHooks.stop(mc);
        }
        playing = false;
        paused = false;
    }

    @Override public boolean isPlaying() { return playing; }
    @Override public void setLoop(boolean loop) { this.loop = loop; }
    @Override public boolean isLoop() { return loop; }
    @Override public int position() { return index; }

    /** True while playing but held because a screen is open. */
    public boolean isPaused() { return playing && paused; }
    /** How many times the recording has wrapped around in loop mode. */
    public int loopsDone() { return loopsDone; }
    /** The recording being played (null when nothing has been started). */
    public Recording recording() { return recording; }
}
