package com.amor.client;

import net.fabricmc.api.ClientModInitializer;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.io.*;
import java.nio.file.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class AmorClient implements ClientModInitializer {
    public static final String[] FEATURES = {"FPS", "CPS", "Ping", "Koordinat", "Keystrokes", "Toggle Sprint",
            "Armor", "Efek Potion", "Arah", "Jam", "Waktu Main", "Kecepatan", "Saturasi", "RAM", "Fullbright", "ESP Block"};
    public static final boolean[] enabled = {true, true, true, true, true, false,
            true, true, true, true, false, false, false, false, false, false};
    public static KeyBinding zoomKey;
    private static KeyBinding menuKey;

    private final Deque<Long> clicks = new ArrayDeque<>();
    private boolean wasDown;
    private final Deque<Long> rightClicks = new ArrayDeque<>();
    private boolean wasRightDown;
    private final long start = System.currentTimeMillis();
    private double lastX, lastZ, speed;
    private int scanTimer;
    private final List<BlockPos> found = new ArrayList<>();
    private boolean sprinting;

    @Override
    public void onInitializeClient() {
        load();
        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("amorclient", "main"));
        menuKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.amorclient.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, category));
        zoomKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.amorclient.zoom", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_C, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (menuKey.wasPressed()) client.setScreen(new MenuScreen());
            if (client.player == null) return;
            if (enabled[5]) {
                client.options.sprintKey.setPressed(true);
                sprinting = true;
            } else if (sprinting) {
                client.options.sprintKey.setPressed(false);
                sprinting = false;
            }

            if (!enabled[15] || !espAllowed(client)) {
                found.clear();
            } else if (++scanTimer >= 20) {
                scanTimer = 0;
                scan(client);
            }

            double x = client.player.getX(), z = client.player.getZ();
            speed = Math.hypot(x - lastX, z - lastZ) * 20;
            lastX = x;
            lastZ = z;

            // Night vision hanya di sisi client; efek asli dari server tidak disentuh
            StatusEffectInstance night = client.player.getStatusEffect(StatusEffects.NIGHT_VISION);
            boolean ours = night != null && !night.shouldShowIcon();
            if (enabled[14] && (night == null || ours)) {
                client.player.addStatusEffect(new StatusEffectInstance(
                        StatusEffects.NIGHT_VISION, 400, 0, false, false, false));
            } else if (!enabled[14] && ours) {
                client.player.removeStatusEffect(StatusEffects.NIGHT_VISION);
            }
        });

        HudElementRegistry.addLast(Identifier.of("amorclient", "hud"), (context, tickCounter) -> draw(context));
    }

    // Hanya singleplayer, atau server yang memberi kamu perintah /gamemode (OP)
    private static boolean espAllowed(MinecraftClient mc) {
        return mc.isInSingleplayer() || (mc.getNetworkHandler() != null
                && mc.getNetworkHandler().getCommandDispatcher().getRoot().getChild("gamemode") != null);
    }

    private static String targetName(BlockState state) {
        if (state.isOf(Blocks.DIAMOND_ORE) || state.isOf(Blocks.DEEPSLATE_DIAMOND_ORE)) return "Diamond";
        if (state.isOf(Blocks.EMERALD_ORE) || state.isOf(Blocks.DEEPSLATE_EMERALD_ORE)) return "Emerald";
        if (state.isOf(Blocks.ANCIENT_DEBRIS)) return "Debris";
        if (state.isOf(Blocks.CHEST)) return "Peti";
        if (state.isOf(Blocks.SPAWNER)) return "Spawner";
        return null;
    }

    private void scan(MinecraftClient mc) {
        found.clear();
        BlockPos center = mc.player.getBlockPos();
        for (BlockPos pos : BlockPos.iterate(center.add(-24, -24, -24), center.add(24, 24, 24))) {
            if (targetName(mc.world.getBlockState(pos)) != null) found.add(pos.toImmutable());
        }
        found.sort(Comparator.comparingDouble(pos -> pos.getSquaredDistance(center)));
        if (found.size() > 40) found.subList(40, found.size()).clear();
    }

    private void drawEsp(DrawContext context, MinecraftClient mc) {
        if (!enabled[15] || !espAllowed(mc)) return;
        Vec3d eye = mc.player.getEyePos();
        double yaw = Math.toRadians(mc.player.getYaw()), pitch = Math.toRadians(mc.player.getPitch());
        Vec3d forward = new Vec3d(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
        Vec3d right = new Vec3d(-Math.cos(yaw), 0, -Math.sin(yaw));
        Vec3d up = right.crossProduct(forward);
        double fov = mc.options.getFov().getValue();
        double scale = context.getScaledWindowHeight() / 2.0 / Math.tan(Math.toRadians(fov) / 2);
        if (zoomKey.isPressed()) scale *= 4;

        for (BlockPos pos : found) {
            String name = targetName(mc.world.getBlockState(pos));
            if (name == null) continue;
            Vec3d d = Vec3d.ofCenter(pos).subtract(eye);
            double depth = d.dotProduct(forward);
            if (depth < 0.1) continue;
            int x = (int) (context.getScaledWindowWidth() / 2.0 + d.dotProduct(right) / depth * scale);
            int y = (int) (context.getScaledWindowHeight() / 2.0 - d.dotProduct(up) / depth * scale);
            context.fill(x - 2, y - 2, x + 2, y + 2, 0xFF00FFFF);
            context.drawCenteredTextWithShadow(mc.textRenderer,
                    name + " " + (int) d.length() + "m", x, y + 5, 0xFF00FFFF);
        }
    }

    private void draw(DrawContext context) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options.hudHidden) return;

        drawEsp(context, mc);

        long now = System.currentTimeMillis();
        boolean down = GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        if (down && !wasDown && mc.currentScreen == null) clicks.add(now);
        wasDown = down;
        while (!clicks.isEmpty() && now - clicks.peek() > 1000) clicks.poll();

        List<String> lines = new ArrayList<>();
        lines.add("AmorClient");
        if (enabled[0]) lines.add("FPS: " + mc.getCurrentFps());
        boolean right = GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        if (right && !wasRightDown && mc.currentScreen == null) rightClicks.add(now);
        wasRightDown = right;
        while (!rightClicks.isEmpty() && now - rightClicks.peek() > 1000) rightClicks.poll();
        if (enabled[1]) lines.add("CPS: " + clicks.size() + " | " + rightClicks.size());
        if (enabled[2] && mc.getNetworkHandler() != null) {
            PlayerListEntry entry = mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
            if (entry != null) lines.add("Ping: " + entry.getLatency() + " ms");
        }
        if (enabled[3]) lines.add("XYZ: " + mc.player.getBlockX() + " " + mc.player.getBlockY() + " " + mc.player.getBlockZ());
        if (enabled[8]) lines.add("Arah: " + mc.player.getHorizontalFacing().asString());
        if (enabled[9]) lines.add("Jam: " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")));
        if (enabled[10]) {
            long s = (now - start) / 1000;
            lines.add(String.format("Main: %d:%02d:%02d", s / 3600, s / 60 % 60, s % 60));
        }
        if (enabled[11]) lines.add(String.format("Speed: %.1f blok/dtk", speed));
        if (enabled[12]) lines.add(String.format("Saturasi: %.1f", mc.player.getHungerManager().getSaturationLevel()));
        if (enabled[13]) {
            Runtime r = Runtime.getRuntime();
            lines.add("RAM: " + (r.totalMemory() - r.freeMemory()) / 1048576 + " MB");
        }

        // Kanan atas: armor dan item di tangan, lalu efek potion
        int right_x = context.getScaledWindowWidth();
        int ry = 4;
        if (enabled[6]) {
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                    EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND}) {
                ItemStack stack = mc.player.getEquippedStack(slot);
                if (stack.isEmpty()) continue;
                context.drawItem(stack, right_x - 20, ry);
                if (stack.isDamageable()) {
                    String text = String.valueOf(stack.getMaxDamage() - stack.getDamage());
                    context.drawTextWithShadow(mc.textRenderer, text,
                            right_x - 24 - mc.textRenderer.getWidth(text), ry + 4, 0xFFFFFFFF);
                }
                ry += 18;
            }
        }
        if (enabled[7]) {
            for (StatusEffectInstance effect : mc.player.getStatusEffects()) {
                if (!effect.shouldShowIcon()) continue;
                int sec = effect.getDuration() / 20;
                String time = effect.isInfinite() ? "∞" : String.format("%d:%02d", sec / 60, sec % 60);
                String text = effect.getEffectType().value().getName().getString()
                        + " " + (effect.getAmplifier() + 1) + " " + time;
                context.drawTextWithShadow(mc.textRenderer, text,
                        right_x - 4 - mc.textRenderer.getWidth(text), ry + 2, 0xFFFFFFFF);
                ry += 11;
            }
        }

        int y = 4;
        for (String line : lines) {
            context.drawTextWithShadow(mc.textRenderer, line, 4, y, y == 4 ? 0xFFFF6699 : 0xFFFFFFFF);
            y += 11;
        }

        if (enabled[4]) {
            y += 4;
            key(context, "W", 26, y, 20, mc.options.forwardKey.isPressed());
            key(context, "A", 4, y + 22, 20, mc.options.leftKey.isPressed());
            key(context, "S", 26, y + 22, 20, mc.options.backKey.isPressed());
            key(context, "D", 48, y + 22, 20, mc.options.rightKey.isPressed());
            key(context, "SPASI", 4, y + 44, 64, mc.options.jumpKey.isPressed());
        }
    }

    private void key(DrawContext context, String label, int x, int y, int width, boolean pressed) {
        MinecraftClient mc = MinecraftClient.getInstance();
        context.fill(x, y, x + width, y + 20, pressed ? 0xCCFF6699 : 0x80000000);
        context.drawCenteredTextWithShadow(mc.textRenderer, label, x + width / 2, y + 6, 0xFFFFFFFF);
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("amorclient.properties");
    }

    private static void load() {
        if (!Files.exists(file())) return;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(file())) {
            p.load(r);
            for (int i = 0; i < FEATURES.length; i++)
                enabled[i] = Boolean.parseBoolean(p.getProperty(FEATURES[i], String.valueOf(enabled[i])));
        } catch (IOException ignored) {}
    }

    public static void save() {
        Properties p = new Properties();
        for (int i = 0; i < FEATURES.length; i++) p.setProperty(FEATURES[i], String.valueOf(enabled[i]));
        try (Writer w = Files.newBufferedWriter(file())) {
            p.store(w, "AmorClient");
        } catch (IOException ignored) {}
    }
}
