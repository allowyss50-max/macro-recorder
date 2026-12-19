package dev.buildingmod.macro.api;

import java.util.List;

/**
 * A whole recording: frames in tick order (20 per second), the key ids the frame arrays refer to
 * (KeyMapping.getName(), e.g. "key.forward"; stored by name so adding keys never breaks old files),
 * and where the player started.
 */
public record Recording(String name, long createdAtMillis, List<String> keyIds, List<Frame> frames,
                        double startX, double startY, double startZ) {
    public int ticks() { return frames.size(); }
    public boolean isEmpty() { return frames.isEmpty(); }
}
