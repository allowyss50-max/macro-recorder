package dev.buildingmod.macro.combat;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.Settings;
import dev.buildingmod.macro.api.modules.CombatHandler;
import dev.buildingmod.macro.mixin.KeyMappingAccessor;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;

/**
 * W9 combat. While a task runs, the executor calls {@link #tick} every tick (after safety). When the
 * player takes a hit from a mob, we take over: pick the best hotbar weapon, turn toward the mob, walk
 * into reach and click attack on full cooldown until it is dead. Then we look for another mob that is still
 * on us, and finally restore the hotbar slot and the view and hand control back (isHandling false).
 *
 * Players are never attacked. If a fight lasts longer than {@link #MAX_FIGHT_TICKS}, the task is stopped
 * with a reason instead of fighting forever.
 */
public class CombatController implements CombatHandler {
    /** A hit counts as "recent" for this many ticks (3 s). */
    static final int RECENT_HIT_TICKS = 60;
    /** Look for the attacker this far away when the damage source does not name it (melee). */
    static final double MELEE_SEARCH = 5.0;
    /** ...and this far for ranged attackers (skeletons, pillagers...). */
    static final double RANGED_SEARCH = 16.0;
    /** Give up on a target that gets farther than this. */
    static final double CHASE_LIMIT = 24.0;
    /** Beyond this distance, use the navigator (if any) instead of walking straight. */
    static final double NAVIGATE_BEYOND = 6.0;
    /** After a kill, keep fighting mobs this close if we were hit recently. */
    static final double FOLLOW_UP_RADIUS = 4.0;
    /** Max degrees per tick the view turns, so the camera does not snap. */
    static final float TURN_SPEED = 35f;
    /** Stop the task if one fight lasts longer than this (60 s). */
    static final int MAX_FIGHT_TICKS = 20 * 60;
    /** Ticks to wait after the last kill before handing back (lets drops/knockback settle). */
    static final int SETTLE_TICKS = 5;

    private boolean handling;
    private LivingEntity target;
    private int fightTicks;
    private int settleTicks;
    private int lastHitTick = Integer.MIN_VALUE / 2;
    private int prevHurtTime;
    private Entity lastHitBy;

    // State saved when the fight starts, restored when it ends.
    private int savedSlot = -1;
    private float savedYaw;
    private float savedPitch;
    private boolean usedNavigator;
    private boolean movingKeysHeld;

    @Override
    public boolean isHandling() {
        return handling;
    }

    @Override
    public void tick(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.gameMode == null) {
            hardReset(mc);
            return;
        }
        int now = player.tickCount;
        detectHit(player, now);

        if (!Settings.autoFight) {
            if (handling) finish(mc, player);
            return;
        }
        // Let safety finish what it is doing (eating, digging out); a screen open means the player took over.
        boolean safetyBusy = Services.safety != null && Services.safety.isHandling();
        if (safetyBusy || !mc.mouseHandler.isMouseGrabbed()) {
            if (handling) releaseMovement(mc);
            return;
        }

        if (!handling) {
            LivingEntity attacker = findAttacker(mc, player, now);
            if (attacker == null) return;
            begin(player, attacker);
        }

        fightTicks++;
        if (fightTicks > MAX_FIGHT_TICKS) {
            String name = target != null ? target.getName().getString() : "mob";
            finish(mc, player);
            if (Services.executor != null) {
                Services.executor.stop(mc, "Combat: could not kill " + name + " within " + (MAX_FIGHT_TICKS / 20) + " s");
            }
            return;
        }

        if (!isValidTarget(player, target)) {
            target = (now - lastHitTick <= RECENT_HIT_TICKS) ? nearestEnemy(mc, player, FOLLOW_UP_RADIUS) : null;
            if (target == null) {
                releaseMovement(mc);
                if (++settleTicks >= SETTLE_TICKS) finish(mc, player);
                return;
            }
        }
        settleTicks = 0;
        fight(mc, player, target);
    }

    // ---------------------------------------------------------------- detection

    private void detectHit(LocalPlayer player, int now) {
        int hurt = player.hurtTime;
        if (hurt > prevHurtTime) {
            lastHitTick = now;
            DamageSource src = player.getLastDamageSource();
            lastHitBy = src != null ? src.getEntity() : null;
        }
        prevHurtTime = hurt;
    }

    private LivingEntity findAttacker(Minecraft mc, LocalPlayer player, int now) {
        if (now - lastHitTick > RECENT_HIT_TICKS) return null;
        // 1) The damage source names the attacker (the shooter for arrows): fight it, even a neutral mob.
        if (lastHitBy instanceof LivingEntity named && !(named instanceof Player) && named.isAlive()
                && named.distanceTo(player) <= RANGED_SEARCH) {
            return named;
        }
        // 2) Unknown or environmental source: only react if a hostile mob is actually around.
        if (lastHitBy == null) {
            LivingEntity melee = nearestEnemy(mc, player, MELEE_SEARCH);
            if (melee != null) return melee;
            return nearestVisibleEnemy(mc, player, RANGED_SEARCH);
        }
        return null;
    }

    private LivingEntity nearestEnemy(Minecraft mc, LocalPlayer player, double radius) {
        List<LivingEntity> list = mc.level.getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(radius),
                e -> e instanceof Enemy && e.isAlive() && e.distanceTo(player) <= radius);
        return list.stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(player))).orElse(null);
    }

    private LivingEntity nearestVisibleEnemy(Minecraft mc, LocalPlayer player, double radius) {
        List<LivingEntity> list = mc.level.getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(radius),
                e -> e instanceof Enemy && e.isAlive() && e.distanceTo(player) <= radius && player.hasLineOfSight(e));
        return list.stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(player))).orElse(null);
    }

    private static boolean isValidTarget(LocalPlayer player, LivingEntity t) {
        return t != null && t.isAlive() && !t.isRemoved() && !(t instanceof Player)
                && t.level() == player.level() && t.distanceTo(player) <= CHASE_LIMIT;
    }

    // ---------------------------------------------------------------- fighting

    private void begin(LocalPlayer player, LivingEntity attacker) {
        handling = true;
        target = attacker;
        fightTicks = 0;
        settleTicks = 0;
        savedSlot = player.getInventory().getSelectedSlot();
        savedYaw = player.getYRot();
        savedPitch = player.getXRot();
        usedNavigator = false;
    }

    private void fight(Minecraft mc, LocalPlayer player, LivingEntity t) {
        selectBestWeapon(player);

        Vec3 eye = player.getEyePosition();
        double aimY = t.getY() + t.getBbHeight() * 0.6;
        double dx = t.getX() - eye.x;
        double dz = t.getZ() - eye.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float wantYaw = Aim.yawTo(eye.x, eye.z, t.getX(), t.getZ());
        float wantPitch = Aim.pitchTo(eye.y, aimY, horizontal);
        float yaw = Aim.approach(player.getYRot(), wantYaw, TURN_SPEED);
        float pitch = Math.max(-90f, Math.min(90f, Aim.approach(player.getXRot(), wantPitch, TURN_SPEED)));
        // Turn speed is per tick; the view glides between the ticks instead of stepping 20 times a second.
        dev.buildingmod.macro.playback.CameraDriver.glideTo(player, yaw, pitch, 1f);
        player.setYHeadRot(yaw);

        double reach = player.entityInteractionRange();
        double distSq = t.getBoundingBox().distanceToSqr(eye);
        boolean inReach = distSq <= reach * reach;
        boolean facing = Math.abs(Aim.wrap(wantYaw - yaw)) < 15f && Math.abs(wantPitch - pitch) < 20f;

        if (inReach) {
            stopNavigator();
            releaseMovement(mc);
            if (facing && player.hasLineOfSight(t) && player.getAttackStrengthScale(0.5f) >= 1.0f) {
                // Click attack like a player: vanilla picks the entity under the crosshair this tick and
                // does the real attack + swing + cooldown reset.
                ((KeyMappingAccessor) mc.options.keyAttack).macrorecorder$setClickCount(1);
            }
            return;
        }

        double dist = Math.sqrt(distSq);
        if (dist > NAVIGATE_BEYOND && Services.navigator != null) {
            releaseMovement(mc);
            Services.navigator.goTo(BlockPos.containing(t.getX(), t.getY(), t.getZ()), 2.0);
            usedNavigator = true;
            Services.navigator.tick(mc);
            return;
        }
        stopNavigator();
        // Walk straight at it; hop over one-block steps.
        hold(mc.options.keyUp, true);
        hold(mc.options.keyJump, player.horizontalCollision && player.onGround());
        movingKeysHeld = true;
    }

    private void selectBestWeapon(LocalPlayer player) {
        int best = -1;
        double bestScore = WeaponScore.fist();
        for (int i = 0; i < 9; i++) {
            double s = scoreOf(player.getInventory().getItem(i));
            if (s > bestScore) {
                bestScore = s;
                best = i;
            }
        }
        if (best >= 0 && player.getInventory().getSelectedSlot() != best) {
            player.getInventory().setSelectedSlot(best);
        }
    }

    private static double scoreOf(ItemStack stack) {
        if (stack.isEmpty()) return -1;
        double[] bonus = new double[2]; // damage, speed
        stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (modifier.operation() != AttributeModifier.Operation.ADD_VALUE) return;
            if (attribute.equals(Attributes.ATTACK_DAMAGE)) bonus[0] += modifier.amount();
            else if (attribute.equals(Attributes.ATTACK_SPEED)) bonus[1] += modifier.amount();
        });
        if (bonus[0] <= 0) return -1; // not a weapon or tool: never better than a fist
        int max = stack.isDamageableItem() ? stack.getMaxDamage() : 0;
        return WeaponScore.score(bonus[0], bonus[1], stack.getDamageValue(), max, Settings.minToolDurabilityPercent);
    }

    // ---------------------------------------------------------------- hand back

    private void finish(Minecraft mc, LocalPlayer player) {
        releaseMovement(mc);
        stopNavigator();
        if (player != null) {
            if (savedSlot >= 0 && savedSlot <= 8) player.getInventory().setSelectedSlot(savedSlot);
            dev.buildingmod.macro.playback.CameraDriver.glideTo(player, savedYaw, savedPitch, 3f);
            player.setYHeadRot(savedYaw);
        }
        handling = false;
        target = null;
        savedSlot = -1;
        fightTicks = 0;
        settleTicks = 0;
    }

    private void hardReset(Minecraft mc) {
        if (handling) releaseMovement(mc);
        handling = false;
        target = null;
        savedSlot = -1;
        lastHitBy = null;
        prevHurtTime = 0;
        lastHitTick = Integer.MIN_VALUE / 2;
        usedNavigator = false;
    }

    private void stopNavigator() {
        if (usedNavigator && Services.navigator != null) Services.navigator.cancel();
        usedNavigator = false;
    }

    private void releaseMovement(Minecraft mc) {
        if (!movingKeysHeld) return;
        hold(mc.options.keyUp, false);
        hold(mc.options.keyJump, false);
        movingKeysHeld = false;
    }

    private static void hold(KeyMapping key, boolean down) {
        key.setDown(down);
    }
}
