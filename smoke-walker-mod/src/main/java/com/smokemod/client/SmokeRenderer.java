package com.smokemod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.smokemod.SmokeMod;
import com.smokemod.SmokeState;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;

/** Procedural 3D meshes: the wraith body, tendrils, the grasping hand and the nova ring. */
final class SmokeRenderer {
    private static final ResourceLocation SMOKE = SmokeMod.id("textures/entity/smoke.png");
    private static final ResourceLocation GLOW = SmokeMod.id("textures/entity/glow.png");

    static void render(WorldRenderContext ctx) {
        Minecraft mc = Minecraft.getInstance();
        MultiBufferSource buffers = ctx.consumers();
        if (mc.level == null || buffers == null) return;
        float pt = ctx.tickCounter().getGameTimeDeltaPartialTick(false);
        float time = (mc.level.getGameTime() % 24000 + pt) * .12f;
        Vec3 cam = ctx.camera().getPosition();
        PoseStack stack = ctx.matrixStack();
        stack.pushPose();
        stack.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose pose = stack.last();

        for (Player p : mc.level.players()) {
            SmokeClient.View v = SmokeClient.VIEWS.get(p.getUUID());
            if (v == null) continue;
            boolean smoke = SmokeState.isSmoke(p);
            boolean ownView = p == mc.player && mc.options.getCameraType().isFirstPerson();
            Vec3 pos = p.getPosition(pt);
            VertexConsumer out = buffers.getBuffer(RenderType.entityTranslucent(SMOKE));
            if (smoke && !ownView) body(pose, out, p, v, pos, time, pt);

            Entity target = v.grip < 0 ? null : mc.level.getEntity(v.grip);
            if (target != null) {
                Vec3 look = p.getViewVector(pt);
                Vec3 from = ownView ? p.getEyePosition(pt).add(look.scale(.8)).add(0, -.55, 0)
                        : pos.add(0, smoke ? .35 : 1.1, 0);
                grip(pose, out, from, target, time, pt);
            }
            if (smoke && !ownView) {
                VertexConsumer glow = buffers.getBuffer(RenderType.entityTranslucentEmissive(GLOW));
                Vec3 look = p.getViewVector(pt);
                Vec3 side = look.cross(new Vec3(0, 1, 0)).normalize().scale(.1);
                Vec3 face = pos.add(0, .62, 0).add(look.scale(.27));
                for (int s = -1; s <= 1; s += 2) {
                    Vec3 eye = face.add(side.scale(s));
                    puff(pose, glow, eye, .04f, time, s, 255, 140, 40, 255, true);
                    puff(pose, glow, eye, .09f, time, s, 255, 90, 20, 70, true);
                }
            }
        }

        VertexConsumer out = buffers.getBuffer(RenderType.entityTranslucent(SMOKE));
        for (SmokeClient.Ring r : SmokeClient.RINGS) {
            float age = (mc.level.getGameTime() - r.start() + pt) / 16f;
            if (age > 1) continue;
            double radius = .5 + 8 * (1 - Math.pow(1 - age, 3));
            for (int layer = 0; layer < 2; layer++) {
                List<Vec3> pts = new ArrayList<>();
                for (int i = 0; i <= 48; i++) {
                    double a = i / 48.0 * Math.PI * 2;
                    pts.add(r.at().add(Math.cos(a) * radius * (1 - layer * .2),
                            Math.sin(a * 7 + time * 3) * .2 + layer * .5, Math.sin(a) * radius * (1 - layer * .2)));
                }
                tube(pose, out, pts, .5f * (1 - age) + .1f, false, 190, 184, 205, (int) (220 * (1 - age)));
            }
        }
        stack.popPose();
    }

    private static void body(PoseStack.Pose pose, VertexConsumer out, Player p, SmokeClient.View v,
                             Vec3 pos, float time, float pt) {
        // head, then a churning spiral of billows below it
        puff(pose, out, pos.add(0, .6, 0), .27f, time, 1, 70, 66, 82, 235, false);
        for (int i = 0; i < 16; i++) {
            float k = i / 16f;
            double a = time * (1.1 + k) + i * 2.4;
            Vec3 c = pos.add(Math.cos(a) * (.12 + .2 * k), .5 - .55 * k + Math.sin(time + i) * .05,
                    Math.sin(a) * (.12 + .2 * k));
            int shade = 55 + (i * 37 % 70);
            puff(pose, out, c, .24f - .13f * k, time, i, shade, shade - 3, shade + 12, (int) (200 - 90 * k), false);
        }
        // swirling tendrils
        for (int t = 0; t < 5; t++) {
            List<Vec3> pts = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                float k = i / 11f;
                double a = t * 1.256 + time * .8 + k * 3.5;
                double rad = .15 + .5 * k;
                pts.add(pos.add(Math.cos(a) * rad, .4 - .4 * k + Math.sin(time * 1.7 + t + k * 6) * .14, Math.sin(a) * rad));
            }
            tube(pose, out, pts, .085f, true, 105, 98, 125, 170);
        }
        // motion trail
        if (v.trail.size() > 2) {
            List<Vec3> pts = new ArrayList<>(v.trail);
            pts.set(0, pos.add(0, .3, 0));
            if (pts.get(0).distanceToSqr(pts.get(pts.size() - 1)) > .2) tube(pose, out, pts, .26f, true, 85, 80, 100, 150);
        }
    }

    private static void grip(PoseStack.Pose pose, VertexConsumer out, Vec3 from, Entity target, float time, float pt) {
        float h = target.getBbHeight(), w = target.getBbWidth();
        Vec3 to = target.getPosition(pt).add(0, h * .45, 0);
        for (int strand = 0; strand < 3; strand++) {
            List<Vec3> pts = new ArrayList<>();
            for (int i = 0; i <= 24; i++) {
                double k = i / 24.0, a = strand * 2.094 + k * 12 - time * 3;
                double sway = Math.sin(k * Math.PI) * .28;
                pts.add(from.lerp(to, k).add(Math.cos(a) * sway, Math.sin(a) * sway, Math.sin(a + 1.5) * sway));
            }
            tube(pose, out, pts, .11f, false, 80, 72, 100, 220);
        }
        // five fingers curling round the victim
        for (int f = 0; f < 5; f++) {
            double base = f * Math.PI * 2 / 5 + time * .35;
            List<Vec3> pts = new ArrayList<>();
            for (int i = 0; i <= 10; i++) {
                double k = i / 10.0, a = base + k * 1.9, curl = Math.sin(Math.PI * (.12 + .78 * k));
                pts.add(to.add(Math.cos(a) * (w * .65 + .2) * curl, (k - .5) * (h + .35), Math.sin(a) * (w * .65 + .2) * curl));
            }
            tube(pose, out, pts, .13f, true, 55, 48, 72, 235);
        }
        for (int i = 0; i < 6; i++) {
            double a = time + i * 1.047;
            puff(pose, out, to.add(Math.cos(a) * w, -h * .4, Math.sin(a) * w), .2f, time, i, 90, 84, 105, 130, false);
        }
    }

    /** A lumpy, animated sphere. */
    private static void puff(PoseStack.Pose pose, VertexConsumer out, Vec3 c, float radius, float time, int seed,
                             int r, int g, int b, int a, boolean glow) {
        int rows = 7, cols = 10;
        for (int i = 0; i < rows; i++) for (int j = 0; j < cols; j++) {
            int[][] quad = {{i, j}, {i + 1, j}, {i + 1, j + 1}, {i, j + 1}};
            for (int[] q : quad) {
                double theta = Math.PI * q[0] / rows, phi = Math.PI * 2 * q[1] / cols;
                Vec3 n = new Vec3(Math.sin(theta) * Math.cos(phi), Math.cos(theta), Math.sin(theta) * Math.sin(phi));
                double lump = glow ? 1 : 1 + .28 * Math.sin(3 * theta + time + seed) * Math.sin(3 * phi - time * 1.3 + seed);
                vertex(pose, out, c.add(n.scale(radius * lump)), n,
                        q[1] / (float) cols + time * .02f, q[0] / (float) rows - time * .03f, r, g, b, a);
            }
        }
    }

    /** A tube through the given points, optionally tapering to its end. */
    private static void tube(PoseStack.Pose pose, VertexConsumer out, List<Vec3> pts, float radius, boolean taper,
                             int r, int g, int b, int a) {
        int sides = 6, n = pts.size();
        for (int i = 0; i < n - 1; i++) {
            Vec3 dir = pts.get(i + 1).subtract(pts.get(i)).normalize();
            Vec3 u = dir.cross(Math.abs(dir.y) > .9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
            Vec3 v = dir.cross(u);
            for (int s = 0; s < sides; s++) {
                int[][] quad = {{i, s}, {i + 1, s}, {i + 1, s + 1}, {i, s + 1}};
                for (int[] q : quad) {
                    double ang = Math.PI * 2 * q[1] / sides;
                    float k = q[0] / (float) (n - 1);
                    float rad = taper ? radius * (1 - k * .9f) : radius;
                    Vec3 normal = u.scale(Math.cos(ang)).add(v.scale(Math.sin(ang)));
                    vertex(pose, out, pts.get(q[0]).add(normal.scale(rad)), normal, q[1] / (float) sides, k * 3, r, g, b,
                            taper ? (int) (a * (1 - k * .7f)) : a);
                }
            }
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, Vec3 p, Vec3 n, float u, float v,
                               int r, int g, int b, int a) {
        out.addVertex(pose, (float) p.x, (float) p.y, (float) p.z)
                .setColor(r, g, b, a).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, (float) n.x, (float) n.y, (float) n.z);
    }
}
