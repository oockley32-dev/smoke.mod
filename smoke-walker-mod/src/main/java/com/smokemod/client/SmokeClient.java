package com.smokemod.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.smokemod.Net;
import com.smokemod.SmokeMod;
import com.smokemod.SmokeState;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import java.util.*;

public class SmokeClient implements ClientModInitializer {
    static final class View {
        int grip = -1;
        float energy = 100;
        final Deque<Vec3> trail = new ArrayDeque<>();
        DriftSound sound;
    }
    record Ring(Vec3 at, long start) { }

    static final Map<UUID, View> VIEWS = new HashMap<>();
    static final List<Ring> RINGS = new ArrayList<>();
    private KeyMapping form, surge, grip, nova;
    private boolean gripping;
    private float fade;

    private static KeyMapping key(String name, int code) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping("key.smokemod." + name,
                InputConstants.Type.KEYSYM, code, "category.smokemod"));
    }

    @Override
    public void onInitializeClient() {
        form = key("form", GLFW.GLFW_KEY_R);
        surge = key("surge", GLFW.GLFW_KEY_G);
        grip = key("grip", GLFW.GLFW_KEY_V);
        nova = key("nova", GLFW.GLFW_KEY_B);

        ParticleFactoryRegistry.getInstance().register(SmokeMod.PUFF, sprites ->
                (type, level, x, y, z, dx, dy, dz) -> new SmokeParticle(level, x, y, z, dx, dy, dz, sprites, false));
        ParticleFactoryRegistry.getInstance().register(SmokeMod.EMBER, sprites ->
                (type, level, x, y, z, dx, dy, dz) -> new SmokeParticle(level, x, y, z, dx, dy, dz, sprites, true));

        ClientPlayNetworking.registerGlobalReceiver(Net.State.TYPE, (msg, ctx) -> {
            View v = VIEWS.computeIfAbsent(msg.player(), k -> new View());
            v.grip = msg.grip();
            v.energy = msg.energy();
            boolean changed = msg.smoke() ? SmokeState.CLIENT.add(msg.player()) : SmokeState.CLIENT.remove(msg.player());
            Player p = ctx.client().level == null ? null : ctx.client().level.getPlayerByUUID(msg.player());
            if (changed && p != null) p.refreshDimensions();
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.Nova.TYPE, (msg, ctx) -> {
            if (ctx.client().level != null)
                RINGS.add(new Ring(new Vec3(msg.x(), msg.y(), msg.z()), ctx.client().level.getGameTime()));
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            VIEWS.clear(); RINGS.clear(); SmokeState.CLIENT.clear(); gripping = false;
        });

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.AFTER_ENTITIES.register(SmokeRenderer::render);
        HudRenderCallback.EVENT.register((g, delta) -> hud(g));
    }

    private static void send(int action) { ClientPlayNetworking.send(new Net.Action(action)); }

    private void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) return;
        while (form.consumeClick()) send(Net.FORM);
        while (surge.consumeClick()) send(Net.SURGE);
        while (nova.consumeClick()) send(Net.NOVA);
        if (grip.isDown() != gripping) { gripping = grip.isDown(); send(gripping ? Net.GRIP_ON : Net.GRIP_OFF); }

        fade += ((SmokeState.isSmoke(mc.player) ? 1f : 0f) - fade) * .15f;
        RINGS.removeIf(r -> mc.level.getGameTime() - r.start() > 16);

        for (Player p : mc.level.players()) {
            View v = VIEWS.get(p.getUUID());
            if (v == null) continue;
            if (!SmokeState.isSmoke(p)) { v.trail.clear(); continue; }
            if (p.getBbHeight() > 1) p.refreshDimensions(); // respawned entity, e.g. new dimension
            v.trail.addFirst(p.position().add(0, .3, 0));
            while (v.trail.size() > 14) v.trail.removeLast();
            boolean ownView = p == mc.player && mc.options.getCameraType().isFirstPerson();
            var rand = p.getRandom();
            for (int i = 0; i < (ownView ? 1 : 3); i++)
                mc.level.addParticle(SmokeMod.PUFF, p.getX() + rand.nextGaussian() * .25,
                        p.getY() + (ownView ? -.3 : rand.nextDouble() * .6), p.getZ() + rand.nextGaussian() * .25, 0, .01, 0);
            if (rand.nextInt(4) == 0) mc.level.addParticle(SmokeMod.EMBER, p.getX(), p.getY() + .2, p.getZ(),
                    rand.nextGaussian() * .03, .03, rand.nextGaussian() * .03);
            if (v.sound == null || v.sound.isStopped()) mc.getSoundManager().play(v.sound = new DriftSound(p));
        }
    }

    private void hud(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;
        int w = g.guiWidth(), h = g.guiHeight();
        if (fade > .02f) {
            RenderSystem.enableBlend();
            g.setColor(1, 1, 1, fade * .85f);
            g.blit(SmokeMod.id("textures/gui/vignette.png"), 0, 0, w, h, 0, 0, 256, 256, 256, 256);
            g.setColor(1, 1, 1, 1);
        }
        View v = VIEWS.get(mc.player.getUUID());
        if (v == null || (v.energy >= 99.5f && !SmokeState.isSmoke(mc.player))) return;
        int x = w / 2 - 51, y = h - 62;
        g.fill(x, y, x + 102, y + 5, 0xC0101014);
        g.fill(x + 1, y + 1, x + 1 + (int) v.energy, y + 4, v.energy < 25 ? 0xFFFF7A2E : 0xFFB9B4C9);
    }
}
