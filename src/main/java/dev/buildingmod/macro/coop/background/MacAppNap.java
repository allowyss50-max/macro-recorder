package dev.buildingmod.macro.coop.background;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.Locale;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/**
 * macOS only: tells the system "the user started something that must keep running" while a macro runs, through
 * {@code [[NSProcessInfo processInfo] beginActivityWithOptions:NSActivityUserInitiated reason:...]}. Without it,
 * macOS "App Nap" slows down the timers of a game whose windows are covered by other windows (typical with three
 * game windows on one Mac), and the covered windows play choppy. The activity also keeps the Mac from going to
 * sleep by itself in the middle of a long build (the screen may still turn off). It ends as soon as the run ends.
 *
 * <p>Uses Java's foreign function API (Java 22+, the game runs on 25) to call the Objective-C runtime. Every call is
 * checked with {@code respondsToSelector:} first, any failure switches the feature off for the session, and
 * {@code -Dmacrorecorder.appnap=false} turns it off completely. On Windows and Linux it does nothing.
 */
final class MacAppNap {
    private static final Logger LOG = LoggerFactory.getLogger("macrorecorder/background");

    /** NSActivityUserInitiated: no App Nap, no idle system sleep (display sleep still allowed). */
    static final long NS_ACTIVITY_USER_INITIATED = 0x00FFFFFFL;

    private static final boolean ENABLED = isMac(System.getProperty("os.name", ""))
            && !"false".equalsIgnoreCase(System.getProperty("macrorecorder.appnap", "true"));

    private static Objc objc;
    private static boolean broken;
    private static MemorySegment activity;

    private MacAppNap() {}

    static boolean isMac(String osName) {
        return osName.toLowerCase(Locale.ROOT).startsWith("mac");
    }

    /** True while an activity is held (always false off macOS). */
    static synchronized boolean active() {
        return activity != null;
    }

    static synchronized void begin() {
        if (!ENABLED || broken || activity != null) return;
        try {
            if (objc == null) objc = new Objc();
            activity = objc.begin(NS_ACTIVITY_USER_INITIATED, "Macro Recorder is running a macro");
        } catch (Throwable t) {
            broken = true;
            activity = null;
            LOG.warn("Could not keep macOS from slowing the game down in the background (App Nap); continuing without", t);
        }
    }

    static synchronized void end() {
        if (activity == null) return;
        MemorySegment a = activity;
        activity = null;
        try {
            objc.end(a);
        } catch (Throwable t) {
            broken = true;
            LOG.warn("Could not end the macOS activity", t);
        }
    }

    /** The few Objective-C runtime calls needed, bound once. */
    private static final class Objc {
        private final MethodHandle getClass, selector, poolPush, poolPop;
        private final MethodHandle sendId, sendIdPtr, sendBoolPtr, sendBegin, sendVoid, sendVoidPtr;
        private final MemorySegment processInfo;

        Objc() throws Throwable {
            Linker linker = Linker.nativeLinker();
            SymbolLookup rt = SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", Arena.global());
            // NSProcessInfo lives in Foundation; the game window (Cocoa) normally loaded it already.
            SymbolLookup.libraryLookup("/System/Library/Frameworks/Foundation.framework/Foundation", Arena.global());
            MemorySegment msgSend = rt.find("objc_msgSend").orElseThrow();
            getClass = linker.downcallHandle(rt.find("objc_getClass").orElseThrow(), FunctionDescriptor.of(ADDRESS, ADDRESS));
            selector = linker.downcallHandle(rt.find("sel_registerName").orElseThrow(), FunctionDescriptor.of(ADDRESS, ADDRESS));
            poolPush = linker.downcallHandle(rt.find("objc_autoreleasePoolPush").orElseThrow(), FunctionDescriptor.of(ADDRESS));
            poolPop = linker.downcallHandle(rt.find("objc_autoreleasePoolPop").orElseThrow(), FunctionDescriptor.ofVoid(ADDRESS));
            // objc_msgSend must be called with the exact prototype of each method (arm64): one handle per shape.
            sendId = linker.downcallHandle(msgSend, FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
            sendIdPtr = linker.downcallHandle(msgSend, FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS));
            sendBoolPtr = linker.downcallHandle(msgSend, FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, ADDRESS));
            sendBegin = linker.downcallHandle(msgSend, FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS));
            sendVoid = linker.downcallHandle(msgSend, FunctionDescriptor.ofVoid(ADDRESS, ADDRESS));
            sendVoidPtr = linker.downcallHandle(msgSend, FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS));

            MemorySegment cls = cls("NSProcessInfo");
            require(cls, "processInfo");
            MemorySegment pi = (MemorySegment) sendId.invokeExact(cls, sel("processInfo"));
            if (pi.address() == 0) throw new IllegalStateException("no NSProcessInfo");
            require(pi, "beginActivityWithOptions:reason:");
            require(pi, "endActivity:");
            processInfo = pi;
        }

        MemorySegment begin(long options, String why) throws Throwable {
            MemorySegment pool = (MemorySegment) poolPush.invokeExact();
            try {
                MemorySegment reason = nsString(why);
                MemorySegment token = (MemorySegment) sendBegin.invokeExact(processInfo,
                        sel("beginActivityWithOptions:reason:"), options, reason);
                if (token.address() == 0) throw new IllegalStateException("beginActivity returned nil");
                MemorySegment kept = (MemorySegment) sendId.invokeExact(token, sel("retain")); // outlives the pool
                sendVoid.invokeExact(reason, sel("release"));
                return kept;
            } finally {
                poolPop.invokeExact(pool);
            }
        }

        void end(MemorySegment token) throws Throwable {
            MemorySegment pool = (MemorySegment) poolPush.invokeExact();
            try {
                sendVoidPtr.invokeExact(processInfo, sel("endActivity:"), token);
                sendVoid.invokeExact(token, sel("release"));
            } finally {
                poolPop.invokeExact(pool);
            }
        }

        /** A retained NSString (+1); the caller releases it. */
        private MemorySegment nsString(String s) throws Throwable {
            MemorySegment cls = cls("NSString");
            MemorySegment raw = (MemorySegment) sendId.invokeExact(cls, sel("alloc"));
            require(raw, "initWithUTF8String:");
            try (Arena a = Arena.ofConfined()) {
                MemorySegment str = (MemorySegment) sendIdPtr.invokeExact(raw, sel("initWithUTF8String:"), a.allocateFrom(s));
                if (str.address() == 0) throw new IllegalStateException("NSString init failed");
                return str;
            }
        }

        private MemorySegment cls(String name) throws Throwable {
            try (Arena a = Arena.ofConfined()) {
                MemorySegment c = (MemorySegment) getClass.invokeExact(a.allocateFrom(name));
                if (c.address() == 0) throw new IllegalStateException("no class " + name);
                return c;
            }
        }

        private MemorySegment sel(String name) throws Throwable {
            try (Arena a = Arena.ofConfined()) {
                return (MemorySegment) selector.invokeExact(a.allocateFrom(name));
            }
        }

        /** Never send a message the object does not understand: that would end the process. */
        private void require(MemorySegment obj, String selName) throws Throwable {
            byte yes = (byte) sendBoolPtr.invokeExact(obj, sel("respondsToSelector:"), sel(selName));
            if (yes == 0) throw new IllegalStateException(selName + " not supported");
        }
    }
}
