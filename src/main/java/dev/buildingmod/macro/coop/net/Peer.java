package dev.buildingmod.macro.coop.net;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * One TCP connection to another instance on this PC. A reader thread hands frames to the node, a writer
 * thread drains the outgoing queue, so a slow peer never blocks the game or the node lock.
 * Fields below are written under the node lock (identity, state) or by the reader thread (lastHeard).
 */
final class Peer {
    private static final byte[] POISON = new byte[0];
    private static final int MAX_QUEUE = 10_000;

    final Socket socket;
    /** Port we dialled (outgoing) or -1 until hello tells us the peer's listening port. */
    int port;

    // identity from hello
    volatile boolean ready;
    String nodeId;
    String player;
    String uuid = "";
    long startedAt;

    // live state from heartbeats
    volatile String server = "";
    volatile long lastHeard;
    volatile long tickAgeMs;
    /** Leader side: when we last sent this member our claim table (resync throttle). */
    volatile long lastSyncSent = Long.MIN_VALUE / 2;
    volatile int[] position;
    volatile String dimension;

    private final LinkedBlockingQueue<byte[]> out = new LinkedBlockingQueue<>();
    private volatile boolean closed;

    Peer(Socket socket, int port, long now) {
        this.socket = socket;
        this.port = port;
        this.lastHeard = now;
    }

    void start(String name, BiConsumer<Peer, String> onFrame, Consumer<Peer> onClosed) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        DataOutputStream o = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        Thread reader = new Thread(() -> {
            try {
                while (!closed) onFrame.accept(this, Frames.read(in));
            } catch (IOException | RuntimeException ignored) {
                // socket closed or garbage: drop the peer
            } finally {
                close();
                onClosed.accept(this);
            }
        }, "coop-read-" + name);
        Thread writer = new Thread(() -> {
            try {
                while (true) {
                    byte[] b = out.poll(5, TimeUnit.SECONDS);
                    if (b == null) { if (closed) break; continue; }
                    if (b == POISON) break;
                    Frames.write(o, b);
                    if (out.isEmpty()) o.flush();
                }
                o.flush();
            } catch (IOException | InterruptedException ignored) {
                close();
            }
        }, "coop-write-" + name);
        reader.setDaemon(true);
        writer.setDaemon(true);
        reader.start();
        writer.start();
    }

    /** Queues a frame; false if the peer is gone or hopelessly backed up (then it is closed). */
    boolean send(byte[] frame) {
        if (closed) return false;
        if (out.size() >= MAX_QUEUE) {
            close();
            return false;
        }
        out.add(frame);
        return true;
    }

    /** Sends what is queued (best effort), then closes. */
    void closeAfterFlush() {
        out.add(POISON);
        Thread t = new Thread(() -> {
            try { Thread.sleep(200); } catch (InterruptedException ignored) {}
            close();
        }, "coop-close");
        t.setDaemon(true);
        t.start();
    }

    void close() {
        if (closed) return;
        closed = true;
        out.clear();
        out.add(POISON);
        try { socket.close(); } catch (IOException ignored) {}
    }

    boolean isClosed() {
        return closed;
    }
}
