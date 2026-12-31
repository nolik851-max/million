package com.example;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.stats.Stat;
import net.minecraft.stats.StatType;
import net.minecraft.stats.Stats;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

public class Million implements ClientModInitializer {
    static final int TOTAL = 1_000_000_000 - 400_541;   // вместе с особыми цепочками ровно миллиард
    static final int GAP = 40;          // расстояние между узлами
    static final int FIRST = 200;       // где начинаются цепочки

    record Branch(String action, Component name, ItemStack icon, Stat<?> stat, int kind) {
        Branch(String action, Component name, ItemStack icon, Stat<?> stat) {
            this(action, name, icon, stat, NORMAL);
        }
    }
    record Group(String title, ItemStack icon, int start, int end) {}

    static final List<Branch> BRANCHES = new ArrayList<>();
    static final List<Group> GROUPS = new ArrayList<>();
    static int levels;

    // особые цепочки в начале дерева
    static final int NORMAL = -1, WALKED = 0, BROKEN = 1, PICKED = 2, TURNED = 3, YAW = 4, PITCH = 5;
    static final int EXTRA = 6, PIXELS = 100_000;
    static final long[] extra = new long[4];      // значения WALKED..TURNED
    static final BitSet yawSeen = new BitSet(360), pitchSeen = new BitSet(181);
    static double turned;
    private float lastYaw = Float.NaN, lastPitch;
    private static final Path SAVE = FabricLoader.getInstance().getConfigDir().resolve("million.txt");
    static boolean vanilla;
    static boolean all;      // включается командой /ach all
    private int[] known;
    private int ticks;
    private AchToast toast;

    static void build() {
        if (!BRANCHES.isEmpty()) return;
        special("Пройти пиксели", "Шаги", Items.LEATHER_BOOTS, WALKED);
        special("Сломать пиксели", "Блоки", Items.DIAMOND_PICKAXE, BROKEN);
        special("Подобрать пиксели", "Предметы", Items.HOPPER, PICKED);
        special("Повернуть камеру", "Градусы", Items.COMPASS, TURNED);
        special("Посмотреть на угол", "По сторонам", Items.SPYGLASS, YAW);
        special("Посмотреть с наклоном", "Вверх и вниз", Items.ENDER_EYE, PITCH);
        int start = group("Взгляд и пиксели", Items.SPYGLASS, 0);
        for (Block b : BuiltInRegistries.BLOCK) {
            if (b.asItem() == Items.AIR) continue;
            ItemStack icon = new ItemStack(b.asItem());
            BRANCHES.add(new Branch("Добыть", icon.getHoverName(), icon, Stats.BLOCK_MINED.get(b)));
        }
        start = group("Шахтёр", Items.IRON_PICKAXE, start);
        start = items("Создать", "Мастер", Items.CRAFTING_TABLE, Stats.ITEM_CRAFTED, start);
        start = items("Использовать", "Практик", Items.FLINT_AND_STEEL, Stats.ITEM_USED, start);
        start = items("Подобрать", "Собиратель", Items.CHEST, Stats.ITEM_PICKED_UP, start);
        start = items("Выбросить", "Расточитель", Items.DROPPER, Stats.ITEM_DROPPED, start);
        start = items("Сломать", "Разрушитель", Items.ANVIL, Stats.ITEM_BROKEN, start);
        start = mobs("Убить", "Охотник", Items.IRON_SWORD, Stats.ENTITY_KILLED, start);
        mobs("Погибнуть от", "Жертва", Items.SKELETON_SKULL, Stats.ENTITY_KILLED_BY, start);
        int normal = BRANCHES.size() - EXTRA;
        levels = (TOTAL + normal - 1) / normal;
    }

    private static void special(String action, String name, Item icon, int kind) {
        BRANCHES.add(new Branch(action, Component.literal(name), new ItemStack(icon), null, kind));
    }

    private static int group(String title, Item icon, int start) {
        GROUPS.add(new Group(title, new ItemStack(icon), start, BRANCHES.size()));
        return BRANCHES.size();
    }

    private static int items(String action, String title, Item groupIcon, StatType<Item> type, int start) {
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) continue;
            ItemStack icon = new ItemStack(item);
            BRANCHES.add(new Branch(action, icon.getHoverName(), icon, type.get(item)));
        }
        return group(title, groupIcon, start);
    }

    private static int mobs(String action, String title, Item icon, StatType<EntityType<?>> type, int start) {
        for (EntityType<?> e : BuiltInRegistries.ENTITY_TYPE) {
            if (e.getCategory() == MobCategory.MISC && e != EntityType.VILLAGER) continue;
            BRANCHES.add(new Branch(action, e.getDescription(), new ItemStack(icon), type.get(e)));
        }
        return group(title, icon, start);
    }

    /** Сколько нужно для уровня n (с единицы). */
    static int need(Branch b, int n) {
        return n;
    }

    static int size(int i) {
        if (i < EXTRA) return i == YAW ? 360 : i == PITCH ? 181 : PIXELS;
        return Math.max(0, Math.min(levels, TOTAL - (i - EXTRA) * levels));
    }

    static int value(Minecraft mc, Branch b) {
        if (b.kind() == NORMAL) return mc.player.getStats().getValue(b.stat());
        if (b.kind() == YAW) return yawSeen.cardinality();
        if (b.kind() == PITCH) return pitchSeen.cardinality();
        return (int) Math.min(extra[b.kind()], PIXELS);
    }

    static int done(Branch b, int value, int max) {
        return all ? max : Math.min(value, max);
    }

    static boolean has(Branch b, int n, int got) {
        if (all) return true;
        if (b.kind() == YAW) return yawSeen.get(n);
        if (b.kind() == PITCH) return pitchSeen.get(n);
        return n < got;
    }

    static void updatePixels(Minecraft mc) {
        var stats = mc.player.getStats();
        long cm = 0, broken = 0, picked = 0;
        for (var id : List.of(Stats.WALK_ONE_CM, Stats.SPRINT_ONE_CM, Stats.CROUCH_ONE_CM)) {
            cm += stats.getValue(Stats.CUSTOM.get(id));
        }
        for (Block block : BuiltInRegistries.BLOCK) broken += stats.getValue(Stats.BLOCK_MINED.get(block));
        for (Item item : BuiltInRegistries.ITEM) picked += stats.getValue(Stats.ITEM_PICKED_UP.get(item));
        extra[WALKED] = cm * 16 / 100;      // в блоке 16 пикселей
        extra[BROKEN] = broken * 4096;      // 16 x 16 x 16
        extra[PICKED] = picked * 256;       // 16 x 16
        extra[TURNED] = (long) turned;
    }

    private void look(Minecraft mc) {
        if (mc.screen != null) return;
        float yaw = mc.player.getYRot(), pitch = mc.player.getXRot();
        yawSeen.set(Math.floorMod(Mth.floor(yaw), 360));
        pitchSeen.set(Mth.clamp(Math.round(pitch) + 90, 0, 180));
        if (!Float.isNaN(lastYaw)) {
            turned += Math.abs(Mth.wrapDegrees(yaw - lastYaw)) + Math.abs(pitch - lastPitch);
        }
        lastYaw = yaw;
        lastPitch = pitch;
    }

    private static void load() {
        try {
            if (!Files.exists(SAVE)) return;
            List<String> lines = Files.readAllLines(SAVE);
            turned = Double.parseDouble(lines.get(0));
            for (int i = 0; i < 360; i++) yawSeen.set(i, lines.get(1).charAt(i) == '1');
            for (int i = 0; i < 181; i++) pitchSeen.set(i, lines.get(2).charAt(i) == '1');
            all = lines.size() > 3 && lines.get(3).equals("all");
        } catch (IOException | RuntimeException e) {
            System.err.println("million: не удалось прочитать сохранение: " + e);
        }
    }

    private static void save() {
        StringBuilder yaw = new StringBuilder(), pitch = new StringBuilder();
        for (int i = 0; i < 360; i++) yaw.append(yawSeen.get(i) ? '1' : '0');
        for (int i = 0; i < 181; i++) pitch.append(pitchSeen.get(i) ? '1' : '0');
        try {
            Files.write(SAVE, List.of(Double.toString(turned), yaw.toString(), pitch.toString(), all ? "all" : ""));
        } catch (IOException e) {
            System.err.println("million: не удалось сохранить: " + e);
        }
    }

    @Override
    public void onInitializeClient() {
        load();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
            ClientCommandManager.literal("ach")
                .then(ClientCommandManager.literal("all").executes(context -> {
                    all = true;
                    save();
                    context.getSource().sendFeedback(Component.literal("§aВсе достижения выданы. Вернуть: /ach reset"));
                    return 1;
                }))
                .then(ClientCommandManager.literal("reset").executes(context -> {
                    all = false;
                    save();
                    context.getSource().sendFeedback(Component.literal("§eПоказан настоящий прогресс"));
                    return 1;
                }))));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.player == null || mc.getConnection() == null) {
                if (known != null) save();
                lastYaw = Float.NaN;
                toast = null;
                known = null;
                ticks = 0;
                vanilla = false;
                return;
            }
            if (mc.screen instanceof AdvancementsScreen) {
                if (!vanilla) mc.setScreen(new TreeScreen());
            } else {
                vanilla = false;
            }
            look(mc);
            ticks++;
            if (ticks % 20 == 15) {
                build();
                updatePixels(mc);
            }
            if (ticks % 200 == 0) save();
            if (ticks % 20 == 1) requestStats(mc);
            if (ticks % 20 == 16) announce(mc);
        });
    }

    static void requestStats(Minecraft mc) {
        mc.getConnection().send(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.REQUEST_STATS));
    }

    private void announce(Minecraft mc) {
        build();
        int[] now = new int[BRANCHES.size()];
        int gained = 0;
        String last = null;
        ItemStack lastIcon = ItemStack.EMPTY;
        for (int i = 0; i < now.length; i++) {
            Branch b = BRANCHES.get(i);
            now[i] = done(b, value(mc, b), size(i));
            if (known != null && now[i] > known[i]) {
                gained += now[i] - known[i];
                lastIcon = b.icon();
                last = b.action() + ": " + b.name().getString() + (b.kind() == YAW || b.kind() == PITCH ? " (углов: " + now[i] + ")" : " ×" + need(b, now[i]));
            }
        }
        known = now;
        if (last != null) {
            String title = gained > 1 ? "Достижения: +" + gained : "Достижение получено!";
            // одно окно обновляется, чтобы не копилась очередь
            if (toast == null || toast.visibility == Toast.Visibility.HIDE) {
                toast = new AchToast();
                mc.getToastManager().addToast(toast);
            }
            toast.show(title, last, lastIcon);
        }
    }

    static class AchToast implements Toast {
        private static final Identifier BACKGROUND = Identifier.withDefaultNamespace("toast/advancement");
        Visibility visibility = Visibility.SHOW;
        private String title, text;
        private ItemStack icon;
        private boolean fresh;
        private long since;

        void show(String title, String text, ItemStack icon) {
            this.title = title;
            this.text = text;
            this.icon = icon;
            fresh = true;
        }

        @Override
        public Visibility getWantedVisibility() {
            return visibility;
        }

        @Override
        public void update(ToastManager manager, long time) {
            if (fresh) {
                since = time;
                fresh = false;
            }
            visibility = time - since > 5000 * manager.getNotificationDisplayTimeMultiplier()
                ? Visibility.HIDE : Visibility.SHOW;
        }

        @Override
        public void render(GuiGraphics g, Font font, long time) {
            g.blitSprite(RenderPipelines.GUI_TEXTURED, BACKGROUND, 0, 0, width(), height());
            g.drawString(font, title, 30, 7, 0xFFFFFF00, false);
            g.drawString(font, font.plainSubstrByWidth(text, width() - 34), 30, 18, 0xFFFFFFFF, false);
            g.renderFakeItem(icon, 8, 8);
        }
    }

    static class TreeScreen extends Screen {
        private static double zoom = 1, camX, camY = -30;
        private static boolean placed;

        TreeScreen() {
            super(Component.literal("Дерево достижений"));
        }

        @Override
        protected void init() {
            build();
            updatePixels(minecraft);
            requestStats(minecraft);
            if (!placed) {
                camX = center(0) - width / 2.0;
                placed = true;
            }
            addRenderableWidget(Button.builder(Component.literal("Ванильные"), button -> {
                vanilla = true;
                minecraft.setScreen(new AdvancementsScreen(minecraft.getConnection().getAdvancements()));
            }).bounds(width - 90, 5, 85, 20).build());
            for (int i = 0; i < GROUPS.size(); i++) {
                Group group = GROUPS.get(i);
                int w = width / GROUPS.size();
                addRenderableWidget(Button.builder(Component.literal(group.title()), button -> {
                    zoom = 1;
                    camX = group.start() * GAP - width / 2.0;
                    camY = 60;
                }).bounds(i * w, height - 20, w, 20).build());
            }
        }

        private static int center(int group) {
            Group g = GROUPS.get(group);
            return (g.start() + g.end() - 1) * GAP / 2;
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        @Override
        public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
            camX -= dx / zoom;
            camY -= dy / zoom;
            return true;
        }

        @Override
        public boolean mouseScrolled(double mx, double my, double sx, double sy) {
            double old = zoom;
            zoom = Math.max(0.3, Math.min(3, zoom * (sy > 0 ? 1.2 : 1 / 1.2)));
            camX += mx / old - mx / zoom;
            camY += my / old - my / zoom;
            return true;
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
            g.fill(0, 0, width, height, 0xE0101018);
            double wx = mouseX / zoom + camX, wy = mouseY / zoom + camY;
            List<Component> tip = null;
            g.pose().pushMatrix();
            g.pose().scale((float) zoom, (float) zoom);
            g.pose().translate((float) -camX, (float) -camY);

            double right = camX + width / zoom, bottom = camY + height / zoom;
            int rootX = (center(0) + center(GROUPS.size() - 1)) / 2;
            g.fill(rootX, 0, rootX + 2, 40, 0xFFFFFFFF);
            g.fill(center(0), 40, center(GROUPS.size() - 1), 42, 0xFFFFFFFF);
            node(g, new ItemStack(Items.GRASS_BLOCK), rootX, 0, true);

            for (int i = 0; i < GROUPS.size(); i++) {
                Group group = GROUPS.get(i);
                int x = center(i);
                g.fill(x, 40, x + 2, 140, 0xFFFFFFFF);
                g.fill(group.start() * GAP, 140, (group.end() - 1) * GAP, 142, 0xFFFFFFFF);
                node(g, group.icon(), x, 90, true);
                g.drawString(font, group.title(), x + 18, 86, 0xFFFFFFFF);
                if (over(wx, wy, x, 90)) tip = List.of(Component.literal(group.title()));
            }

            // рисуем только то, что видно на экране
            int from = Math.max(0, (int) (camX / GAP) - 1);
            int to = Math.min(BRANCHES.size(), (int) (right / GAP) + 2);
            boolean detailed = zoom >= 0.7;   // издалека рисуем только полосы
            int top = (int) Math.max(FIRST, camY + 40 / zoom);
            for (int i = from; i < to; i++) {
                Branch b = BRANCHES.get(i);
                int max = size(i);
                if (max == 0) continue;
                int x = i * GAP;
                int got = done(b, value(minecraft, b), max);
                boolean flags = b.kind() == YAW || b.kind() == PITCH;
                int endY = FIRST + (max - 1) * GAP;
                int lineEnd = (int) Math.min(endY, bottom + GAP);
                if (lineEnd > 140) {
                    g.fill(x, 140, x + 2, lineEnd, 0xFF505050);
                    if (got > 0 && !flags) {
                        int gotEnd = Math.min(lineEnd, FIRST + (got - 1) * GAP);
                        if (gotEnd > 140) g.fill(x, 140, x + 2, gotEnd, 0xFFFFC020);
                    }
                }
                if (detailed) {
                    int first = Math.max(0, (int) ((camY - FIRST) / GAP) - 1);
                    int end = Math.min(max, (int) ((bottom - FIRST) / GAP) + 2);
                    for (int n = first; n < end; n++) {
                        int y = FIRST + n * GAP;
                        g.fill(x - 8, y - 9, x + 10, y + 9, has(b, n, got) ? 0xFFFFC020 : 0xFF707070);
                    }
                }
                // одна иконка на цепочку, всегда у верхнего края
                if (zoom >= 0.55 && top <= endY && top < bottom) node(g, b.icon(), x, top, got > 0);
            }

            // подсказка считается по положению мыши, без перебора узлов
            int i = (int) Math.floor((wx + GAP / 2.0) / GAP);
            int n = (int) Math.floor((wy - FIRST + GAP / 2.0) / GAP);
            if (i >= 0 && i < BRANCHES.size() && n >= 0 && n < size(i)) {
                Branch b = BRANCHES.get(i);
                int value = value(minecraft, b);
                boolean mine = has(b, n, done(b, value, size(i)));
                String goal = b.kind() == YAW ? "Угол: " + n + "°"
                    : b.kind() == PITCH ? "Наклон: " + (n - 90) + "°"
                    : "Нужно: " + need(b, n + 1) + ", у вас: " + value;
                tip = List.of(
                    Component.literal(b.action() + ": ").append(b.name()),
                    Component.literal(goal),
                    Component.literal(mine ? "§aПолучено" : "§7Не получено"));
            }
            g.pose().popMatrix();

            g.drawString(font, "Всего: 1 000 000 000. Колесо: зум, мышь: двигать", 5, 10, 0xFFFFFFFF);
            super.render(g, mouseX, mouseY, delta);
            if (tip != null) g.setComponentTooltipForNextFrame(font, tip, mouseX, mouseY);
        }

        private static boolean over(double wx, double wy, int x, int y) {
            return Math.abs(wx - x - 1) <= 13 && Math.abs(wy - y) <= 13;
        }

        private void node(GuiGraphics g, ItemStack icon, int x, int y, boolean got) {
            g.fill(x - 12, y - 13, x + 14, y + 13, got ? 0xFFFFC020 : 0xFF707070);
            g.fill(x - 10, y - 11, x + 12, y + 11, 0xFF202028);
            if (zoom >= 0.4) g.renderItem(icon, x - 7, y - 8);
        }
    }
}
