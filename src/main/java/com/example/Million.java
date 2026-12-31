package com.example;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;

/** 20 категорий по 50 000 уровней = 1 000 000 достижений. Прогресс берётся из статистики игры. */
public class Million implements ModInitializer {
    private static final int LEVELS = 50_000;

    private record Category(String name, Stat<?> stat, int step) {}

    private static final Category[] CATEGORIES = {
        new Category("Прыгун", Stats.CUSTOM.get(Stats.JUMP), 10),
        new Category("Пешеход", Stats.CUSTOM.get(Stats.WALK_ONE_CM), 1000),
        new Category("Бегун", Stats.CUSTOM.get(Stats.SPRINT_ONE_CM), 1000),
        new Category("Пловец", Stats.CUSTOM.get(Stats.SWIM_ONE_CM), 500),
        new Category("Летун", Stats.CUSTOM.get(Stats.FLY_ONE_CM), 1000),
        new Category("Тихоня", Stats.CUSTOM.get(Stats.CROUCH_ONE_CM), 500),
        new Category("Парашютист", Stats.CUSTOM.get(Stats.FALL_ONE_CM), 500),
        new Category("Альпинист", Stats.CUSTOM.get(Stats.CLIMB_ONE_CM), 500),
        new Category("Мореход", Stats.CUSTOM.get(Stats.BOAT_ONE_CM), 1000),
        new Category("Старожил", Stats.CUSTOM.get(Stats.PLAY_TIME), 1200),
        new Category("Охотник", Stats.CUSTOM.get(Stats.MOB_KILLS), 1),
        new Category("Неудачник", Stats.CUSTOM.get(Stats.DEATHS), 1),
        new Category("Боец", Stats.CUSTOM.get(Stats.DAMAGE_DEALT), 100),
        new Category("Живучий", Stats.CUSTOM.get(Stats.DAMAGE_TAKEN), 100),
        new Category("Фермер", Stats.CUSTOM.get(Stats.ANIMALS_BRED), 1),
        new Category("Рыбак", Stats.CUSTOM.get(Stats.FISH_CAUGHT), 1),
        new Category("Торговец", Stats.CUSTOM.get(Stats.TRADED_WITH_VILLAGER), 1),
        new Category("Чародей", Stats.CUSTOM.get(Stats.ENCHANT_ITEM), 1),
        new Category("Соня", Stats.CUSTOM.get(Stats.SLEEP_IN_BED), 1),
        new Category("Кладоискатель", Stats.CUSTOM.get(Stats.OPEN_CHEST), 1),
    };

    private final Map<UUID, int[]> known = new HashMap<>();
    private int ticks;

    private static int level(ServerPlayer player, Category c) {
        return Math.min(player.getStats().getValue(c.stat()) / c.step(), LEVELS);
    }

    @Override
    public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks % 20 != 0) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                int[] old = known.get(player.getUUID());
                int[] now = new int[CATEGORIES.length];
                for (int i = 0; i < now.length; i++) {
                    Category c = CATEGORIES[i];
                    now[i] = level(player, c);
                    if (old != null && now[i] > old[i]) {
                        player.displayClientMessage(Component.literal(
                            "§6Достижение: §e" + c.name() + " " + now[i]
                            + (now[i] - old[i] > 1 ? " §7(+" + (now[i] - old[i]) + ")" : "")), false);
                    }
                }
                known.put(player.getUUID(), now);
            }
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
            known.remove(handler.getPlayer().getUUID()));

        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) ->
            dispatcher.register(Commands.literal("ach").executes(context -> {
                ServerPlayer player = context.getSource().getPlayerOrException();
                long total = 0;
                for (Category c : CATEGORIES) {
                    int lvl = level(player, c);
                    total += lvl;
                    String next = lvl == LEVELS ? "максимум"
                        : player.getStats().getValue(c.stat()) % c.step() + "/" + c.step();
                    player.displayClientMessage(Component.literal(
                        "§e" + c.name() + "§f: " + lvl + " §7(" + next + ")"), false);
                }
                player.displayClientMessage(Component.literal(
                    "§6Всего: " + total + " / " + (long) LEVELS * CATEGORIES.length), false);
                return 1;
            })));
    }
}
