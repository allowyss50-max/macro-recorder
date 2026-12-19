package dev.buildingmod.macro.craft;

import dev.buildingmod.macro.api.Services;
import dev.buildingmod.macro.api.modules.Navigator;
import dev.buildingmod.macro.api.modules.TaskStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.crafting.display.RecipeDisplayId;

import java.util.List;

/**
 * Crafts count more of itemId: plans the crafts (intermediates first), walks to the nearest crafting
 * table if any step needs the 3x3 grid, then for each craft lets the server fill the grid from the
 * inventory (recipe-book placement) and shift-clicks the result out.
 */
final class CraftTask {
    private static final int FILL_TIMEOUT = 40;
    private static final int OPEN_TIMEOUT = 80;

    private enum Phase { PLAN, WALK, OPEN, PLACE, WAIT_RESULT, TAKE_WAIT, VERIFY, DONE }

    final String itemId;
    private final int count;
    private Phase phase = Phase.PLAN;
    private List<CraftPlanner.Step> steps;
    private int stepIndex;
    private int timesDone;
    private boolean useTable;
    private BlockPos table;
    private boolean walking;
    private int timer;
    private int startCount;

    CraftTask(String itemId, int count) {
        this.itemId = itemId;
        this.count = Math.max(1, count);
    }

    TaskStatus tick(Minecraft mc) {
        if (mc.player == null || mc.gameMode == null) return TaskStatus.failed("Not in a world");
        return switch (phase) {
            case PLAN -> plan(mc);
            case WALK -> walk(mc);
            case OPEN -> open(mc);
            case PLACE -> place(mc);
            case WAIT_RESULT -> waitResult(mc);
            case TAKE_WAIT -> takeWait();
            case VERIFY -> verify(mc);
            case DONE -> TaskStatus.DONE;
        };
    }

    private TaskStatus plan(Minecraft mc) {
        CraftPlanner planner = new CraftPlanner(Recipes.known(mc));
        if (!planner.hasRecipe(itemId)) return fail("no recipe for it in your recipe book");
        CraftPlanner.Plan p = planner.plan(itemId, count, Recipes.inventory(mc));
        if (!p.ok()) return fail("missing " + p.missing());
        steps = p.steps();
        startCount = Recipes.inventory(mc).getOrDefault(itemId, 0);
        useTable = p.needsTable();
        if (useTable) {
            table = Tables.nearest(mc);
            if (table == null) return fail("needs a crafting table within " + Tables.RADIUS + " blocks");
            phase = Phase.WALK;
        } else {
            closeScreen(mc);
            phase = Phase.PLACE;
        }
        return TaskStatus.RUNNING;
    }

    private TaskStatus walk(Minecraft mc) {
        if (mc.player.blockPosition().distSqr(table) <= 9) {
            if (walking && Services.navigator != null) Services.navigator.cancel();
            Tables.open(mc, table);
            timer = 0;
            phase = Phase.OPEN;
            return TaskStatus.RUNNING;
        }
        Navigator nav = Services.navigator;
        if (nav == null) return fail("the crafting table is out of reach and navigation is not installed");
        if (!walking) {
            nav.goTo(table, 3);
            walking = true;
            return TaskStatus.RUNNING;
        }
        TaskStatus s = nav.tick(mc);
        if (s.state() == TaskStatus.State.FAILED) return fail("can't reach the crafting table: " + s.reason());
        if (s.state() == TaskStatus.State.DONE) {
            walking = false;
            Tables.open(mc, table);
            timer = 0;
            phase = Phase.OPEN;
        }
        return TaskStatus.RUNNING;
    }

    private TaskStatus open(Minecraft mc) {
        timer++;
        if (menu(mc) instanceof CraftingMenu) {
            if (timer > 3) phase = Phase.PLACE;
            return TaskStatus.RUNNING;
        }
        if (timer % 20 == 0) Tables.open(mc, table);
        if (timer > OPEN_TIMEOUT) return fail("the crafting table did not open");
        return TaskStatus.RUNNING;
    }

    private TaskStatus place(Minecraft mc) {
        if (stepIndex >= steps.size()) {
            phase = Phase.VERIFY;
            timer = 0;
            return TaskStatus.RUNNING;
        }
        AbstractCraftingMenu menu = menu(mc);
        if (menu == null) return fail(useTable ? "the crafting table closed" : "a menu is open");
        CraftPlanner.Step step = steps.get(stepIndex);
        mc.gameMode.handlePlaceRecipe(menu.containerId, (RecipeDisplayId) step.recipe().handle(), false);
        timer = 0;
        phase = Phase.WAIT_RESULT;
        return TaskStatus.RUNNING;
    }

    private TaskStatus waitResult(Minecraft mc) {
        AbstractCraftingMenu menu = menu(mc);
        if (menu == null) return fail("the crafting grid closed");
        CraftPlanner.Step step = steps.get(stepIndex);
        String got = Recipes.id(menu.getResultSlot().getItem());
        if (!got.equals(step.recipe().result())) {
            if (++timer > FILL_TIMEOUT) {
                return fail("could not fill the grid for " + CraftPlanner.short_(step.recipe().result()));
            }
            return TaskStatus.RUNNING;
        }
        // the grid holds exactly one set, so a shift-click crafts once
        mc.gameMode.handleContainerInput(menu.containerId, menu.getResultSlot().index, 0, ContainerInput.QUICK_MOVE, mc.player);
        if (++timesDone >= step.times()) {
            stepIndex++;
            timesDone = 0;
        }
        timer = 0;
        phase = Phase.TAKE_WAIT;
        return TaskStatus.RUNNING;
    }

    private TaskStatus takeWait() {
        if (++timer >= 3) phase = Phase.PLACE;
        return TaskStatus.RUNNING;
    }

    private TaskStatus verify(Minecraft mc) {
        int now = Recipes.inventory(mc).getOrDefault(itemId, 0);
        if (now > startCount) {
            closeScreen(mc);
            phase = Phase.DONE;
            return TaskStatus.DONE;
        }
        if (++timer > 20) return fail("nothing came out (inventory full?)");
        return TaskStatus.RUNNING;
    }

    /** The crafting menu we work in: the table's screen, or the player's own 2x2 grid. */
    private AbstractCraftingMenu menu(Minecraft mc) {
        Screen s = mc.gui.screen();
        if (s instanceof AbstractContainerScreen<?> cs) {
            if (cs.getMenu() instanceof CraftingMenu cm) return cm;
            if (cs.getMenu() == mc.player.inventoryMenu && !useTable) return mc.player.inventoryMenu;
            return null;
        }
        if (s != null) return null;
        return useTable ? null : mc.player.inventoryMenu;
    }

    private static void closeScreen(Minecraft mc) {
        Screen s = mc.gui.screen();
        if (s instanceof AbstractContainerScreen<?> cs && cs.getMenu() != mc.player.inventoryMenu) mc.player.closeContainer();
        else if (s != null) mc.gui.setScreen(null);
    }

    void cancel(Minecraft mc) {
        if (walking && Services.navigator != null) Services.navigator.cancel();
        if (phase != Phase.PLAN && phase != Phase.DONE) closeScreen(mc);
    }

    private TaskStatus fail(String why) {
        phase = Phase.DONE;
        Minecraft mc = Minecraft.getInstance();
        if (useTable) closeScreen(mc);
        return TaskStatus.failed("Can't craft " + CraftPlanner.short_(itemId) + ": " + why);
    }
}
