package dev.buildingmod.macro.gametest;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pretend server plugins for the in-game tests: /sethome NAME, /home NAME (teleport) and /shop
 * (a chest menu titled "Shop" whose middle slot always holds 64 cobblestone to take).
 */
public class TestServerCommands implements ModInitializer {
    static final Map<String, double[]> HOMES = new ConcurrentHashMap<>();
    /** How often each home was used with /home NAME. */
    static final Map<String, Integer> HOME_USES = new ConcurrentHashMap<>();
    static final SimpleContainer SHOP = new SimpleContainer(27);
    static final int SHOP_SLOT = 13;
    static volatile int shopOpened;
    /** What one take from the shop slot costs, taken from the "money" score (like an economy plugin). */
    static final int PRICE = 10;

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, env) -> {
            dispatcher.register(Commands.literal("sethome")
                    .then(Commands.argument("name", StringArgumentType.word()).executes(ctx -> {
                        ServerPlayer p = ctx.getSource().getPlayerOrException();
                        String name = StringArgumentType.getString(ctx, "name").toLowerCase(Locale.ROOT);
                        HOMES.put(name, new double[]{p.getX(), p.getY(), p.getZ()});
                        ctx.getSource().sendSuccess(() -> Component.literal("Home " + name + " set."), false);
                        return 1;
                    })));
            dispatcher.register(Commands.literal("home")
                    .then(Commands.argument("name", StringArgumentType.word()).executes(ctx -> {
                        ServerPlayer p = ctx.getSource().getPlayerOrException();
                        String name = StringArgumentType.getString(ctx, "name").toLowerCase(Locale.ROOT);
                        double[] h = HOMES.get(name);
                        if (h == null) {
                            ctx.getSource().sendFailure(Component.literal("No home " + name));
                            return 0;
                        }
                        HOME_USES.merge(name, 1, Integer::sum);
                        MinecraftServer server = ctx.getSource().getServer();
                        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                                "tp " + p.getScoreboardName() + " " + h[0] + " " + h[1] + " " + h[2]);
                        ctx.getSource().sendSuccess(() -> Component.literal("Teleporting to " + name), false);
                        return 1;
                    })));
            dispatcher.register(Commands.literal("shop").executes(ctx -> {
                ServerPlayer p = ctx.getSource().getPlayerOrException();
                refill();
                shopOpened++;
                p.openMenu(new SimpleMenuProvider((id, inv, pl) -> ChestMenu.threeRows(id, inv, SHOP),
                        Component.literal("Shop")));
                return 1;
            }));
        });
        ServerTickEvents.END_SERVER_TICK.register(TestServerCommands::chargeAndRefill);
    }

    /** Someone took from the shop slot: charge whoever has the shop open, then fill it again. */
    private static void chargeAndRefill(MinecraftServer server) {
        ItemStack s = SHOP.getItem(SHOP_SLOT);
        if (!s.isEmpty() && s.getCount() >= 64) return;
        net.minecraft.world.scores.Scoreboard sb = server.getScoreboard();
        net.minecraft.world.scores.Objective money = sb.getObjective("money");
        if (money != null) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (p.containerMenu instanceof ChestMenu m && m.getContainer() == SHOP) {
                    sb.getOrCreatePlayerScore(p, money).add(-PRICE);
                }
            }
        }
        refill();
    }

    private static void refill() {
        ItemStack s = SHOP.getItem(SHOP_SLOT);
        if (s.isEmpty() || s.getCount() < 64) SHOP.setItem(SHOP_SLOT, new ItemStack(Items.COBBLESTONE, 64));
    }
}
