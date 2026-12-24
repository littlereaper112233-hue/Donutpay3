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
        // Type /paytest in game to preview the effect
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) ->
                dispatcher.register(ClientCommands.literal("paytest").executes(c -> {
                    queue.add(new Payment("TestPlayer", "2.5M"));
                    return 1;
                })));
    }

    private void read(String text) {
        Matcher m = PAY.matcher(text.replaceAll("§.", "").trim());
        if (!m.matches()) return;
        queue.add(new Payment(m.group(1), m.group(2).toUpperCase()));
        sessionTotal += parse(m.group(2));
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
        if (current != null && now - start > SHOW_MS) current = null;
        if (current == null) {
            current = queue.poll();
            if (current == null) return;
            start = now;
            if (Minecraft.getInstance().player != null) Minecraft.getInstance().player.playSound(SoundEvents.PLAYER_LEVELUP, 1.0F, 1.2F);
        }
        long age = now - start;
        Font font = Minecraft.getInstance().font;
        int cx = g.guiWidth() / 2;

        // Gold coin burst
        double t = age / 1000.0;
        if (t < 1.8) {
            for (int i = 0; i < 40; i++) {
                double angle = i * 2.399;
                double speed = 50 + (i * 37 % 80);
                int x = cx + (int) (Math.cos(angle) * speed * t);
                int y = 55 + (int) (Math.sin(angle) * speed * t + 60 * t * t);
                g.fill(x, y, x + 4, y + 4, i % 2 == 0 ? 0xFFFFD700 : 0xFFFFA000);
            }
        }

        // Banner that pops in, holds, then slides up and away
        float scale = age < 250 ? 0.3F + age / 250F * 0.9F : age < 400 ? 1.2F - (age - 250) / 150F * 0.2F : 1F;
        float slide = age > SHOW_MS - 400 ? -(age - (SHOW_MS - 400)) / 400F * 110 : 0;
        g.pose().pushMatrix();
        g.pose().translate(cx, 55 + slide);
        g.pose().scale(scale, scale);
        g.fill(-92, -30, 92, 30, 0xFFFFC107);
        g.fill(-90, -28, 90, 28, 0xE0101010);
        g.centeredText(font, current.name() + " paid you", 0, -23, 0xFFFFFFFF);
        g.pose().pushMatrix();
        g.pose().scale(2F, 2F);
        g.centeredText(font, "$" + current.amount(), 0, -5, 0xFF55FF55);
        g.pose().popMatrix();
        g.centeredText(font, "Session total: $" + format(sessionTotal), 0, 14, 0xFFAAAAAA);
        g.pose().popMatrix();
    }
}
