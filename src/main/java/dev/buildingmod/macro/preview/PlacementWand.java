package dev.buildingmod.macro.preview;

import com.mojang.blaze3d.platform.InputConstants;
import dev.buildingmod.macro.api.MacroServices;
import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.action.MacroProgram;
import dev.buildingmod.macro.api.action.Placement;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

import java.util.function.UnaryOperator;

/**
 * Litematica-style placement wand (a stick). Instead of modes, it edits ONE segment at a time
 * (the part of the recording between two teleports), so moving it never moves the others.
 * <pre>
 * Left-click            select next segment (sneak: previous)
 * Right-click a block   move the selected segment's start onto that block
 * Right-click the air   move the selected segment's start to where you stand
 * Sneak + right-click   rotate the selected segment 90° clockwise
 * Ctrl + scroll         push it forward/back where you look (up/down when looking up/down)
 * Arrow keys / PgUp/PgDn  nudge 1 block (forward/back/left/right/up/down)
 * Home                  reset the segment to where it was recorded
 * </pre>
 * Edits replace {@link Services#selected} with a new program whose placements changed.
 */
final class PlacementWand {
    private static final int HUD_REFRESH_TICKS = 10;
    private static final double FAR_REACH = 64;
    /** Save this many ticks after the last edit, so holding a nudge key doesn't write every tick. */
    private static final int SAVE_DELAY_TICKS = 20;
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("macrorecorder");
    private static int hudIn;
    private static int saveIn = -1;
    private static boolean hudShown;

    private PlacementWand() {}

    static boolean holdingWand(Player p) {
        return p != null && p.getMainHandItem().is(Items.STICK);
    }

    /** Wand is active only while holding it with a program loaded that has segments. */
    static boolean active(Player p) {
        // Never while recording or running: the stick may be part of the recording, and the
        // executor's own clicks go through the same callbacks (a FAIL here would cancel them).
        if (MacroServices.capture.isRecording() || MacroServices.playback.isPlaying()
                || (Services.executor != null && Services.executor.isRunning())) return false;
        MacroProgram prog = Services.selected;
        return holdingWand(p) && prog != null && prog.segments() != null && !prog.segments().isEmpty();
    }

    private static int count() {
        return Services.selected.segments().size();
    }

    private static int current() {
        return PreviewState.selectedSegment(count());
    }

    private static void edit(UnaryOperator<MacroProgram> change, String what) {
        MacroProgram p = Services.selected;
        if (p == null) return;
        Services.selected = change.apply(p);
        saveIn = SAVE_DELAY_TICKS;
        hudIn = 0;
        PreviewState.visible = true;
        flash(what);
    }

    // ---- Fabric callbacks ----

    /** UseBlockCallback: right-click on a block. */
    static InteractionResult onUseBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (!level.isClientSide() || hand != InteractionHand.MAIN_HAND || !active(player)) return InteractionResult.PASS;
        int i = current();
        if (player.isShiftKeyDown()) {
            edit(p -> WandEdits.rotate(p, i, true), "Rotated segment " + (i + 1));
        } else {
            BlockPos target = hit.getBlockPos().relative(hit.getDirection());
            edit(p -> WandEdits.moveTo(p, i, target), "Moved segment " + (i + 1) + " to " + fmt(target));
        }
        return InteractionResult.FAIL; // handled here, nothing sent to the server
    }

    /** UseItemCallback: right-click in the air. */
    static InteractionResult onUseItem(Player player, Level level, InteractionHand hand) {
        if (!level.isClientSide() || hand != InteractionHand.MAIN_HAND || !active(player)) return InteractionResult.PASS;
        int i = current();
        if (player.isShiftKeyDown()) {
            edit(p -> WandEdits.rotate(p, i, true), "Rotated segment " + (i + 1));
        } else {
            // A block too far for the normal reach still counts (up to 64 blocks), so you can point at a spot far away.
            net.minecraft.world.phys.HitResult far = player.pick(FAR_REACH, 1f, false);
            if (far instanceof BlockHitResult bh && far.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                BlockPos target = bh.getBlockPos().relative(bh.getDirection());
                edit(p -> WandEdits.moveTo(p, i, target), "Moved segment " + (i + 1) + " to " + fmt(target));
            } else {
                BlockPos feet = player.blockPosition();
                edit(p -> WandEdits.moveTo(p, i, feet), "Moved segment " + (i + 1) + " to " + fmt(feet));
            }
        }
        return InteractionResult.FAIL;
    }

    /** ClientPreAttackCallback: left-click. true = swallow the attack. */
    static boolean onPreAttack(Minecraft mc, Player player, int clickCount) {
        if (!active(player)) return false;
        if (clickCount > 0) {
            int next = WandEdits.cycle(current(), count(), !player.isShiftKeyDown());
            PreviewState.select(next);
            PreviewState.visible = true;
            hudIn = 0;
            flash("Part " + (next + 1) + " of " + count() + " selected");
        }
        return true;
    }

    /** ClientHotbarScrollEvents.ALLOW: false = don't change the hotbar slot. */
    static boolean allowScroll(double vertical) {
        Minecraft mc = Minecraft.getInstance();
        if (!active(mc.player) || vertical == 0) return true;
        if (!(InputConstants.isKeyDown(InputConstants.KEY_LCONTROL)
                || InputConstants.isKeyDown(InputConstants.KEY_RCONTROL))) return true;
        float pitch = mc.player.getXRot();
        WandEdits.Nudge n;
        if (pitch < -45f) n = vertical > 0 ? WandEdits.Nudge.UP : WandEdits.Nudge.DOWN;
        else if (pitch > 45f) n = vertical > 0 ? WandEdits.Nudge.DOWN : WandEdits.Nudge.UP;
        else n = vertical > 0 ? WandEdits.Nudge.FORWARD : WandEdits.Nudge.BACK;
        nudge(mc, n);
        return false;
    }

    static void nudge(Minecraft mc, WandEdits.Nudge n) {
        if (!active(mc.player)) return;
        int i = current();
        int[] d = WandEdits.step(mc.player.getYRot(), n);
        edit(p -> WandEdits.nudge(p, i, d[0], d[1], d[2]),
                "Segment " + (i + 1) + " → " + fmt(PreviewLayout.placementFor(Services.selected, i).origin().offset(d[0], d[1], d[2])));
    }

    static void reset(Minecraft mc) {
        if (!active(mc.player)) return;
        int i = current();
        edit(p -> WandEdits.reset(p, i), "Segment " + (i + 1) + " back to where it was recorded");
    }

    /** Saves the edited program to the library (W4) shortly after the last wand edit. */
    static void tickSave() {
        if (saveIn < 0 || --saveIn > 0) return;
        saveIn = -1;
        MacroProgram p = Services.selected;
        if (p == null || Services.library == null) return;
        try {
            Services.library.save(p);
        } catch (Exception e) {
            LOG.warn("Could not save placement of '{}'", p.name(), e);
            flash("⚠ The new spot could not be saved. Send Claude the log.");
        }
    }

    /** Action-bar help while holding the wand. */
    static void tickHud(Minecraft mc) {
        if (mc.player == null) return;
        if (!active(mc.player)) {
            if (hudShown) dev.buildingmod.macro.ui.Notice.hide(null);
            hudShown = false;
            return;
        }
        hudShown = true;
        if (--hudIn > 0) return;
        hudIn = HUD_REFRESH_TICKS;
        int i = current();
        Placement pl = PreviewLayout.placementFor(Services.selected, i);
        dev.buildingmod.macro.ui.Notice.show(
                (count() > 1 ? "Part " + (i + 1) + "/" + count() + " · " : "") + "at " + fmt(pl.origin()) + " " + WandEdits.rotationLabel(pl.rotation())
                        + " | Right-click: move here · Sneak+right-click: turn" + (count() > 1 ? " · Left-click: next part" : ""), HUD_REFRESH_TICKS + 5);
    }

    private static void flash(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) dev.buildingmod.macro.ui.Notice.show("✥ " + text, 40);
        hudIn = 40; // keep the message 2 s before the help line comes back
    }

    static String fmt(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }
}
