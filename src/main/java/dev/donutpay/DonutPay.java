package dev.donutpay;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayDeque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class DonutPay implements ClientModInitializer {
    // Anchored to the whole line, so "Bob: x paid you $1B" typed in chat is ignored.
    private static final Pattern PAY = Pattern.compile(
            "^(\\.?\\w{1,16}) (?:has )?paid you \\$ ?([\\d,]+(?:\\.\\d+)?[KMBT]?)\\.?$",
            Pattern.CASE_INSENSITIVE);
    private static final long SHOW_MS = 4000;

    private record Payment(String name, String amount) {}
    private final ArrayDeque<Payment> queue = new ArrayDeque<>();
    private Payment current;
    private long start;
    private double sessionTotal;

    @Override
    public void onInitializeClient() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> read(message.getString()));
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("donutpay", "popup"), this::draw);
        // Preview with /paytest 500k, /paytest 1m, /paytest 10m, /paytest 20m, /paytest 50m, /paytest 100m
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) -> {
            for (String amount : new String[]{"500k", "1m", "10m", "20m", "50m", "100m"}) {
                dispatcher.register(ClientCommands.literal("paytest").then(ClientCommands.literal(amount).executes(c -> {
                    queue.add(new Payment("TestPlayer", amount.toUpperCase()));
                    return 1;
                })));
            }
        });
    }

    private void read(String text) {
        Matcher m = PAY.matcher(text.replaceAll("§.", "").trim());
        if (!m.matches()) return;
        queue.add(new Payment(m.group(1), m.group(2).toUpperCase()));
        sessionTotal += parse(m.group(2));
    }

    // 0 = under 1M, 1 = 1M+, 2 = 10M+, 3 = 20M+, 4 = 50M+, 5 = 100M+
    private static int tier(double v) {
        return v >= 100e6 ? 5 : v >= 50e6 ? 4 : v >= 20e6 ? 3 : v >= 10e6 ? 2 : v >= 1e6 ? 1 : 0;
    }

    private static void sounds(int tier) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        player.playSound(SoundEvents.PLAYER_LEVELUP, 1.0F, 1.2F);
        if (tier >= 1) player.playSound(SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, 1.0F, 1.0F);
        if (tier >= 2) player.playSound(SoundEvents.FIREWORK_ROCKET_TWINKLE, 1.0F, 1.0F);
        if (tier >= 3) player.playSound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0F, 1.0F);
        if (tier >= 4) player.playSound(SoundEvents.WITHER_SPAWN, 0.6F, 1.0F);
        if (tier >= 5) {
            player.playSound(SoundEvents.TOTEM_USE, 1.0F, 1.0F);
            player.playSound(SoundEvents.ENDER_DRAGON_GROWL, 0.6F, 1.2F);
        }
    }

    private static double parse(String s) {
        s = s.replace(",", "").toUpperCase();
        int i = "KMBT".indexOf(s.charAt(s.length() - 1));
        if (i >= 0) s = s.substring(0, s.length() - 1);
        return Double.parseDouble(s) * Math.pow(1000, i + 1);
    }

    private static String format(double v) {
        String[] units = {"", "K", "M", "B", "T"};
        int i = 0;
        while (v >= 1000 && i < 4) { v /= 1000; i++; }
        return (v == Math.floor(v) ? String.valueOf((long) v) : String.format("%.2f", v)) + units[i];
    }

    private void draw(GuiGraphicsExtractor g, DeltaTracker delta) {
        long now = System.currentTimeMillis();
        if (current != null && now - start > SHOW_MS + tier(parse(current.amount())) * 1000L) current = null;
        if (current == null) {
            current = queue.poll();
            if (current == null) return;
            start = now;
            sounds(tier(parse(current.amount())));
        }
        long age = now - start;
        int tier = tier(parse(current.amount()));
        long showMs = SHOW_MS + tier * 1000L;
        int[] colors = {0xFFFFC107, 0xFF55FF55, 0xFF55FFFF, 0xFFFF55FF, 0xFFFF8800, 0xFFFF3333};
        String[] titles = {"PAYMENT", "BIG PAYMENT", "HUGE PAYMENT", "MASSIVE PAYMENT", "INSANE PAYMENT", "JACKPOT!"};
        // 100M+ cycles through rainbow colours
        int color = tier == 5 ? colors[(int) (age / 100 % colors.length)] : colors[tier];
        // Screen flash for 10M+, stronger for bigger payments
        if (tier >= 2 && age < 500) {
            int alpha = (int) ((1 - age / 500F) * tier * 30);
            g.fill(0, 0, g.guiWidth(), g.guiHeight(), (alpha << 24) | (color & 0xFFFFFF));
        }
        Font font = Minecraft.getInstance().font;
        int cx = g.guiWidth() / 2;

        // Coin bursts: more coins and more bursts for bigger payments
        for (int burst = 0; burst <= tier; burst++) {
            double t = (age - burst * 500) / 1000.0;
            if (t < 0 || t >= 1.8) continue;
            int bx = cx + (burst == 0 ? 0 : (burst % 2 == 0 ? 1 : -1) * (60 + burst * 30));
            for (int i = 0; i < 40 + tier * 30; i++) {
                double angle = i * 2.399;
                double speed = 50 + (i * 37 % (80 + tier * 25));
                int x = bx + (int) (Math.cos(angle) * speed * t);
                int y = 60 + (int) (Math.sin(angle) * speed * t + 60 * t * t);
                g.fill(x, y, x + 2, y + 2, i % 2 == 0 ? 0xFFFFD700 : color);
            }
        }

        // Banner that pops in, holds, then slides up and away
        float scale = age < 250 ? 0.3F + age / 250F * 0.9F : age < 400 ? 1.2F - (age - 250) / 150F * 0.2F : 1F;
        float slide = age > showMs - 400 ? -(age - (showMs - 400)) / 400F * 130 : 0;
        g.pose().pushMatrix();
        g.pose().translate(cx, 60 + slide);
        g.pose().scale(scale * 0.6F, scale * 0.6F);
        g.fill(-92, -40, 92, 30, color);
        g.fill(-90, -38, 90, 28, 0xE0101010);
        g.centeredText(font, titles[tier], 0, -35, color);
        g.centeredText(font, current.name() + " paid you", 0, -23, 0xFFFFFFFF);
        g.pose().pushMatrix();
        g.pose().scale(2F, 2F);
        g.centeredText(font, "$" + current.amount(), 0, -5, 0xFF55FF55);
        g.pose().popMatrix();
        g.centeredText(font, "Session total: $" + format(sessionTotal), 0, 14, 0xFFAAAAAA);
        g.pose().popMatrix();
    }
}

