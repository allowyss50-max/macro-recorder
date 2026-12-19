package dev.buildingmod.macro.coop.net;

import com.google.gson.JsonObject;

/** Application message handler. Runs on the co-op network thread of the sending peer (see {@link CoopListener}). */
@FunctionalInterface
public interface MessageHandler {
    void handle(String fromPlayer, JsonObject body);
}
