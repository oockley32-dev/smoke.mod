package com.smokemod.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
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
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import java.util.*;

public class SmokeClient implements ClientModInitializer {
    /** How fast a body dissolves into smoke, in 1/ticks (16 ticks = 0.8 s). */
    private static final float STEP = 1f / 16f;

    static final class View {
        int grip = -1;
        float energy = 100, surge = 1, nova = 1;
        /** 0 = solid body, 1 = fully smoke. Everything visual keys off this. */
        float morph, prevMorph;
        Vec3 vel = Vec3.ZERO, last;
        final Deque<Vec3> trail = new ArrayDeque<>();
        DriftSound sound;
    }
    record Ring(Vec3 at, long start) { }

    static final Map<UUID, View> VIEWS = new HashMap<>();
    static final List<Ring> RINGS = new ArrayList<>();
    private KeyMapping form, surge, grip, nova;
    private boolean gripping;
    private float shake, shownEnergy = 100, shownSurge = 1, shownNova = 1;

    /** Transformation progress for rendering, smoothed between ticks. */
    public static float morph(Player p, float partial) {
        View v = VIEWS.get(p.getUUID());
        if (v == null) return SmokeState.isSmoke(p) ? 1f : 0f;
        return Mth.lerp(partial, v.prevMorph, v.morph);
    }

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
            View v = VIEWS.get(msg.player());
            if (v == null) {
                v = new View();
                // someone who is already smoke when we first see them does not replay the dissolve
                v.morph = v.prevMorph = msg.smoke() ? 1f : 0f;
                VIEWS.put(msg.player(), v);
            }
            v.grip = msg.grip();
            v.energy = msg.energy();
            v.surge = msg.surge();
            v.nova = msg.nova();
            boolean changed = msg.smoke() ? SmokeState.CLIENT.add(msg.player()) : SmokeState.CLIENT.remove(msg.player());
            Player p = ctx.client().level == null ? null : ctx.client().level.getPlayerByUUID(msg.player());
            if (changed && p != null) p.refreshDimensions();
        });
        ClientPlayNetworking.registerGlobalReceiver(Net.Nova.TYPE, (msg, ctx) -> {
            Minecraft mc = ctx.client();
            if (mc.level == null) return;
            RINGS.add(new Ring(new Vec3(msg.x(), msg.y(), msg.z()), mc.level.getGameTime()));
            if (mc.player != null) {
                double dist = mc.player.position().distanceTo(new Vec3(msg.x(), msg.y(), msg.z()));
                shake = Math.max(shake, (float) Mth.clamp(1.0 - dist / 20.0, 0.0, 1.0));
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            VIEWS.clear(); RINGS.clear(); SmokeState.CLIENT.clear(); gripping = false; shake = 0;
        });

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.AFTER_ENTITIES.register(SmokeRenderer::render);
        HudRenderCallback.EVENT.register((g, delta) -> hud(g, delta.getGameTimeDeltaPartialTick(false)));
    }

    private static void send(int action) { ClientPlayNetworking.send(new Net.Action(action)); }

    private void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) return;
        while (form.consumeClick()) send(Net.FORM);
        while (surge.consumeClick()) send(Net.SURGE);
        while (nova.consumeClick()) send(Net.NOVA);
        if (grip.isDown() != gripping) { gripping = grip.isDown(); send(gripping ? Net.GRIP_ON : Net.GRIP_OFF); }
        RINGS.removeIf(r -> mc.level.getGameTime() - r.start() > 22);

        for (Player p : mc.level.players()) {
            View v = VIEWS.get(p.getUUID());
            if (v == null) continue;
            boolean smoke = SmokeState.isSmoke(p);
            v.prevMorph = v.morph;
            v.morph += Mth.clamp((smoke ? 1f : 0f) - v.morph, -STEP, STEP);

            Vec3 cur = p.position();
            if (v.last != null) v.vel = v.vel.scale(.6).add(cur.subtract(v.last).scale(.4));
            v.last = cur;

            if (v.morph <= .001f && !smoke) { v.trail.clear(); continue; }
            if (smoke && p.getBbHeight() > 1) p.refreshDimensions(); // e.g. after changing dimension
            boolean own = p == mc.player;
            boolean ownView = own && mc.options.getCameraType().isFirstPerson();
            morphFx(mc, p, v, ownView);

            if (v.morph > .4f) {
                v.trail.addFirst(cur.add(0, .3, 0));
                while (v.trail.size() > 16) v.trail.removeLast();
                var rand = p.getRandom();
                for (int i = 0; i < (ownView ? 1 : 3); i++)
                    mc.level.addParticle(SmokeMod.PUFF, p.getX() + rand.nextGaussian() * .25,
                            p.getY() + (ownView ? -.3 : rand.nextDouble() * .6), p.getZ() + rand.nextGaussian() * .25, 0, .01, 0);
                if (rand.nextInt(4) == 0) mc.level.addParticle(SmokeMod.EMBER, p.getX(), p.getY() + .2, p.getZ(),
                        rand.nextGaussian() * .03, .03, rand.nextGaussian() * .03);
            }
            if (smoke && (v.sound == null || v.sound.isStopped())) mc.getSoundManager().play(v.sound = new DriftSound(p));
            if (own && v.prevMorph < 1f && v.morph >= 1f) shake = Math.max(shake, .45f);
        }

        // a short camera kick for the nova and the moment you finish dissolving
        if (shake > .02f) {
            float a = shake * 3.2f;
            var r = mc.player.getRandom();
            mc.player.setYRot(mc.player.getYRot() + (r.nextFloat() - .5f) * a);
            mc.player.setXRot(Mth.clamp(mc.player.getXRot() + (r.nextFloat() - .5f) * a * .6f, -90f, 90f));
            shake *= .84f;
        } else shake = 0;
    }

    /** Particles that sell the change: the body sheds smoke from the feet up, or smoke gathers into a body. */
    private static void morphFx(Minecraft mc, Player p, View v, boolean ownView) {
        float d = v.morph - v.prevMorph;
        if (Math.abs(d) < 1e-4f) return;
        var r = p.getRandom();
        boolean forming = d > 0;
        float m = v.morph;
        if ((forming && v.prevMorph <= .001f) || (!forming && v.prevMorph >= .999f)) {
            for (int i = 0; i < 28; i++) {
                double a = i / 28.0 * Math.PI * 2, sp = .18 + r.nextDouble() * .08;
                mc.level.addParticle(SmokeMod.PUFF, p.getX() + Math.cos(a) * .3, p.getY() + .1, p.getZ() + Math.sin(a) * .3,
                        Math.cos(a) * sp, .02, Math.sin(a) * sp);
            }
        }
        int n = ownView ? 3 : 8;
        for (int i = 0; i < n; i++) {
            double h = r.nextDouble() * 1.8;
            if (forming && h > m * 2.2 + .25) continue; // the dissolve front climbs the body
            double a = r.nextDouble() * Math.PI * 2, c = Math.cos(a), s = Math.sin(a);
            double rad = forming ? .12 + r.nextDouble() * .4 : 1.0 + r.nextDouble() * .5;
            double tan = forming ? .09 : .05, inward = forming ? -.045 : -.11;
            double vx = -s * tan + c * inward, vz = c * tan + s * inward;
            double vy = forming ? .015 + (.35 - h) * .03 : (.9 - h) * .05;
            mc.level.addParticle(r.nextInt(5) == 0 ? SmokeMod.EMBER : SmokeMod.PUFF,
                    p.getX() + c * rad, p.getY() + h * (forming ? 1 : .9), p.getZ() + s * rad, vx, vy, vz);
        }
    }

    private void hud(GuiGraphics g, float pt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui) return;
        View v = VIEWS.get(mc.player.getUUID());
        float m = v == null ? 0f : Mth.lerp(pt, v.prevMorph, v.morph);
        int w = g.guiWidth(), h = g.guiHeight();
        float t = m * m * (3f - 2f * m);
        if (t > .01f) {
            RenderSystem.enableBlend();
            float ang = (mc.level.getGameTime() + pt) * .35f;
            g.setColor(1, 1, 1, t * .85f);
            g.blit(SmokeMod.id("textures/gui/vignette.png"), 0, 0, w, h, 0, 0, 256, 256, 256, 256);
            // second layer slowly turning the other way, so the haze feels alive
            int sz = (int) Math.ceil(Math.hypot(w, h) * 1.05);
            PoseStack ps = g.pose();
            ps.pushPose();
            ps.translate(w / 2f, h / 2f, 0f);
            ps.mulPose(Axis.ZP.rotationDegrees(-ang));
            g.setColor(1, 1, 1, t * .55f);
            g.blit(SmokeMod.id("textures/gui/vignette2.png"), -sz / 2, -sz / 2, sz, sz, 0, 0, 256, 256, 256, 256);
            ps.popPose();
            g.setColor(1, 1, 1, 1);
        }
        if (m > .001f && m < .999f) {
            int a = Mth.clamp((int) (Math.sin(Math.PI * m) * 70), 0, 120);
            g.fill(0, 0, w, h, (a << 24) | 0xA8A2B8);
        }
        if (v == null) return;

        shownEnergy += (v.energy - shownEnergy) * .2f;
        shownSurge += (v.surge - shownSurge) * .3f;
        shownNova += (v.nova - shownNova) * .3f;
        boolean smoke = SmokeState.isSmoke(mc.player);
        boolean busy = smoke || v.grip >= 0 || shownEnergy < 99.5f || shownSurge < .99f || shownNova < .99f;
        if (!busy || mc.player.getInventory().countItem(SmokeMod.CORE) <= 0 && !smoke) return;

        int bw = 90, x0 = w / 2 - bw / 2, y = h - 72;
        boolean low = shownEnergy < 25f;
        g.fill(x0 - 1, y - 1, x0 + bw + 1, y + 5, 0xB0000000);
        int fill = (int) (bw * Mth.clamp(shownEnergy / 100f, 0f, 1f));
        g.fillGradient(x0, y, x0 + fill, y + 4, low ? 0xFFFFB35A : 0xFFD9D4E6, low ? 0xFFFF7A2E : 0xFF7F7A99);
        pip(g, mc, x0, y + 8, "G", shownSurge);
        pip(g, mc, x0 + 48, y + 8, "B", shownNova);
    }

    private static void pip(GuiGraphics g, Minecraft mc, int x, int y, String key, float frac) {
        boolean ready = frac >= .99f;
        g.drawString(mc.font, key, x, y - 1, ready ? 0xFFFFFFFF : 0xFF807A90);
        g.fill(x + 9, y + 2, x + 9 + 32, y + 5, 0xB0000000);
        g.fill(x + 9, y + 2, x + 9 + (int) (32 * Mth.clamp(frac, 0f, 1f)), y + 5, ready ? 0xFFD9D4E6 : 0xFF6E6985);
    }
}
