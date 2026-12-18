package com.smokemod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.smokemod.SmokeMod;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Procedural 3D smoke. Everything is built from lumpy ellipsoids and swept tubes, shaded per vertex
 * (soft silhouettes, sun lambert, violet rim) and drawn back to front without depth writes, so
 * overlapping smoke blends like real volume instead of looking like stacked solids.
 */
final class SmokeRenderer {
    private static final ResourceLocation SMOKE_TEX = SmokeMod.id("textures/entity/smoke.png");
    private static final ResourceLocation GLOW_TEX = SmokeMod.id("textures/entity/glow.png");
    private static final float PI = (float) Math.PI, TAU = PI * 2f;
    private static final Vec3 SUN = new Vec3(.35, .8, .45).normalize();
    private static final int[][] PAL = {{104, 100, 126}, {90, 86, 112}, {120, 116, 142}, {78, 75, 100}};

    private record Piece(double dist, Consumer<VertexConsumer> draw) { }
    private static final List<Piece> SMOKE_Q = new ArrayList<>(), GLOW_Q = new ArrayList<>();
    private static PoseStack.Pose pose;
    private static Vec3 cam = Vec3.ZERO;
    private static float time;

    // ------------------------------------------------------------------ frame

    static void render(WorldRenderContext ctx) {
        Minecraft mc = Minecraft.getInstance();
        MultiBufferSource buffers = ctx.consumers();
        if (mc.level == null || buffers == null) return;
        boolean any = !SmokeClient.RINGS.isEmpty();
        for (SmokeClient.View v : SmokeClient.VIEWS.values()) if (v.morph > .001f || v.grip >= 0) { any = true; break; }
        if (!any) return;

        float pt = ctx.tickCounter().getGameTimeDeltaPartialTick(false);
        time = (mc.level.getGameTime() % 24000 + pt) * .12f;
        cam = ctx.camera().getPosition();
        PoseStack stack = ctx.matrixStack();
        stack.pushPose();
        stack.translate(-cam.x, -cam.y, -cam.z);
        pose = stack.last();
        SMOKE_Q.clear();
        GLOW_Q.clear();

        for (Player p : mc.level.players()) {
            SmokeClient.View v = SmokeClient.VIEWS.get(p.getUUID());
            if (v == null) continue;
            float m = Mth.lerp(pt, v.prevMorph, v.morph);
            boolean ownView = p == mc.player && mc.options.getCameraType().isFirstPerson();
            Vec3 pos = p.getPosition(pt);
            int lc = LevelRenderer.getLightColor(mc.level, BlockPos.containing(pos.x, pos.y + .5, pos.z));
            int light = Math.max((lc & 0xFFFF) >> 4, ((lc >> 16) & 0xFFFF) >> 4);
            float lm = .6f + .4f * light / 15f;
            if (m > .01f) {
                if (ownView) firstPersonArms(p, v, pt, m, lm);
                else body(p, v, pos, pt, m, lm);
                vortex(pos, m, lm);
            }
            Entity target = v.grip < 0 ? null : mc.level.getEntity(v.grip);
            if (target != null) grip(p, target, pos, ownView, pt, m > .5f);
        }
        for (SmokeClient.Ring r : SmokeClient.RINGS) rings(r, mc.level.getGameTime(), pt);

        flush(buffers);
        stack.popPose();
    }

    private static void flush(MultiBufferSource buffers) {
        if (!SMOKE_Q.isEmpty()) {
            SMOKE_Q.sort((a, b) -> Double.compare(b.dist(), a.dist()));
            VertexConsumer out = buffers.getBuffer(RenderType.entityTranslucentEmissive(SMOKE_TEX));
            for (Piece it : SMOKE_Q) it.draw().accept(out);
        }
        if (!GLOW_Q.isEmpty()) {
            GLOW_Q.sort((a, b) -> Double.compare(b.dist(), a.dist()));
            VertexConsumer out = buffers.getBuffer(RenderType.entityTranslucentEmissive(GLOW_TEX));
            for (Piece it : GLOW_Q) it.draw().accept(out);
        }
    }

    // ------------------------------------------------------------------ the wraith

    private static float ss(float a, float b, float x) {
        float t = Mth.clamp((x - a) / (b - a), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private static Vec3 clampLen(Vec3 v, double max) {
        double l = v.length();
        return l > max ? v.scale(max / l) : v;
    }

    private static void body(Player p, SmokeClient.View v, Vec3 pos, float pt, float m, float lm) {
        float e = m * m * (3f - 2f * m);
        float sc = .3f + .7f * e;               // grows out of the dissolving body
        float al = ss(.12f, .9f, m);
        float yaw = (float) Math.toRadians(Mth.rotLerp(pt, p.yRotO, p.getYRot()));
        Vec3 fwd = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw));
        Vec3 right = new Vec3(-Mth.cos(yaw), 0, -Mth.sin(yaw));
        Vec3 up = new Vec3(0, 1, 0);
        Vec3 lean = clampLen(v.vel.scale(2.2), .6);
        Vec3 c0 = pos.add(0, .36, 0);

        // head, hood and the dark hollow of the face
        Vec3 hc = c0.add(0, .42 * sc, 0).add(lean.scale(.35));
        blob(hc, .21f * sc, .26f * sc, .23f * sc, yaw, .10f, 1, 84, 80, 106, 235 * al, lm, false);
        blob(hc.add(fwd.scale(-.10 * sc)).add(0, .04 * sc, 0), .25f * sc, .31f * sc, .27f * sc, yaw, .12f, 2, 70, 66, 92, 190 * al, lm, false);
        blob(hc.add(fwd.scale(.115 * sc)), .15f * sc, .19f * sc, .12f * sc, yaw, 0f, 3, 12, 11, 18, 245 * al, lm, false);

        // torso: overlapping billows that slowly churn
        for (int i = 0; i < 4; i++) {
            float k = i / 3f;
            double sw = time * 1.3 + i * 1.7;
            Vec3 c = c0.add(0, (.16 - .24 * k) * sc, 0).add(lean.scale(.2 - .1 * k))
                    .add(Math.cos(sw) * .05 * sc, 0, Math.sin(sw) * .05 * sc);
            float rr = (.30f - .07f * k) * sc;
            int[] col = PAL[i & 3];
            blob(c, rr, rr * .9f, rr, yaw, .16f, 10 + i, col[0], col[1], col[2], (215 - 40 * k) * al, lm, false);
        }

        // lower body: a spiral cone that tapers into a tail trailing behind the motion
        for (int i = 0; i < 16; i++) {
            float k = i / 15f;
            double ang = time * (1.6 + k * 2.2) + i * 2.4;
            float r = (.30f * (1f - k) + .04f) * sc;
            Vec3 c = c0.add(0, (.05 - .5 * k) * sc, 0).subtract(lean.scale(1.2 * k * k))
                    .add(Math.cos(ang) * r, 0, Math.sin(ang) * r);
            int[] col = PAL[i & 3];
            float rad = (.15f - .105f * k) * sc;
            blob(c, rad, rad, rad, 0f, .2f, 20 + i, col[0], col[1], col[2], (205 - 95 * k) * al, lm, false);
        }

        arm(c0.add(0, .2 * sc, 0).add(right.scale(.27 * sc)).add(lean.scale(.25)), right, up, fwd, lean, sc, al, lm, 1, .12f, 1f);
        arm(c0.add(0, .2 * sc, 0).add(right.scale(-.27 * sc)).add(lean.scale(.25)), right, up, fwd, lean, sc, al, lm, -1, .12f, 1f);

        // six long tendrils that stream away from the direction of travel
        for (int t = 0; t < 6; t++) {
            double a = t * 1.047 + time * .2;
            Vec3 out = new Vec3(Math.cos(a), .15, Math.sin(a));
            Vec3 base = c0.add(out.x * .22 * sc, .1 * Math.sin(t * 2.1), out.z * .22 * sc);
            List<Vec3> pts = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                float k = i / 7f;
                double sway = Math.sin(time * 2.2 + t + k * 5) * .08 * k;
                pts.add(base.add(out.scale(k * .55 * sc)).add(0, -.2 * k * sc, 0).subtract(lean.scale(1.4 * k * k))
                        .add(-out.z * sway, 0, out.x * sway));
            }
            tube(pts, .08f * sc, .0f, 100, 96, 124, 170 * al, lm, false);
        }

        // motion trail
        if (v.trail.size() > 2) {
            List<Vec3> pts = new ArrayList<>(v.trail);
            pts.set(0, pos.add(0, .3, 0));
            if (pts.get(0).distanceToSqr(pts.get(pts.size() - 1)) > .25) tube(pts, .26f * sc, 0f, 96, 92, 118, 150 * al, lm, false);
        }

        // glowing parts are drawn last and fade out when seen from behind the head
        Vec3 toCam = cam.subtract(hc).normalize();
        float facing = ss(-.15f, .45f, (float) fwd.dot(toCam)) * al;
        for (int s = -1; s <= 1; s += 2) {
            Vec3 eye = hc.add(fwd.scale(.19 * sc)).add(right.scale(-s * .085 * sc)).add(0, .03 * sc, 0);
            blob(eye, .07f * sc, .02f * sc, .02f * sc, yaw, 0f, 0, 255, 236, 190, 255 * facing, 1f, true);
            blob(eye, .14f * sc, .07f * sc, .07f * sc, yaw, 0f, 0, 255, 110, 30, 80 * facing, 1f, true);
            List<Vec3> w = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                float k = i / 5f;
                w.add(eye.subtract(fwd.scale(.35 * k * sc)).subtract(lean.scale(.7 * k)).add(0, .04 * Math.sin(time * 3 + k * 5 + s), 0));
            }
            tube(w, .022f * sc, 0f, 255, 140, 40, 150 * facing, 1f, true);
        }
        float pulse = 1f + .12f * (float) Math.sin(time * 3);
        blob(c0.add(0, .1 * sc, 0).add(lean.scale(.15)), .13f * sc * pulse, .13f * sc * pulse, .13f * sc * pulse, 0f, 0f, 0, 255, 120, 40, 70 * al, 1f, true);
        for (int i = 0; i < 9; i++) {
            double a = time * (1.2 + i * .17) + i * 1.9;
            double rad = (.4 + .25 * ((i * .37) % 1)) * sc;
            Vec3 c = c0.add(Math.cos(a) * rad, Math.sin(time * .8 + i) * .35 * sc, Math.sin(a) * rad);
            float fl = .6f + .4f * (float) Math.sin(time * 7 + i * 3);
            blob(c, .028f * sc, .028f * sc, .028f * sc, 0f, 0f, 0, 255, 175, 70, 230 * fl * al, 1f, true);
            blob(c, .06f * sc, .06f * sc, .06f * sc, 0f, 0f, 0, 255, 120, 30, 60 * fl * al, 1f, true);
        }
    }

    private static void arm(Vec3 shoulder, Vec3 right, Vec3 up, Vec3 fwd, Vec3 lean, float sc, float al, float lm,
                            int side, float reach, float len) {
        List<Vec3> pts = new ArrayList<>();
        for (int t = 0; t <= 6; t++) {
            float k = t / 6f;
            double s1 = Math.sin(time * 1.9 + k * 4 + side * 2) * .06 * k, s2 = Math.cos(time * 1.4 + k * 3) * .05 * k;
            pts.add(shoulder.add(right.scale((side * .14 * k + s1) * sc))
                    .add(up.scale(((-.55 * k + .12 * Math.sin(Math.PI * k)) * len + s2) * sc))
                    .add(fwd.scale(reach * Math.sin(Math.PI * Math.min(1f, k * 1.1f)) * sc))
                    .subtract(lean.scale(.9 * k * k)));
        }
        tube(pts, .075f * sc, .018f * sc, 90, 86, 112, 215 * al, lm, false);
        Vec3 end = pts.get(6);
        for (int f = 0; f < 3; f++) {
            double spread = (f - 1) * .55;
            List<Vec3> fp = new ArrayList<>();
            for (int t = 0; t <= 3; t++) {
                double k = t / 3.0;
                fp.add(end.add(right.scale(side * spread * .1 * k * sc)).add(up.scale(-.12 * k * sc))
                        .add(fwd.scale(.05 * k * sc * (f == 1 ? 1.4 : 1))).subtract(lean.scale(.2 * k * k)));
            }
            tube(fp, .028f * sc, .006f * sc, 96, 92, 120, 200 * al, lm, false);
        }
    }

    /** In first person you see your own smoke arms drifting in front of you. */
    private static void firstPersonArms(Player p, SmokeClient.View v, float pt, float m, float lm) {
        Vec3 look = p.getViewVector(pt);
        Vec3 right = look.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 up = right.cross(look).normalize();
        Vec3 eye = p.getEyePosition(pt);
        Vec3 lean = clampLen(v.vel.scale(2.2), .6);
        float al = ss(.12f, .9f, m) * .85f;
        for (int side = -1; side <= 1; side += 2)
            arm(eye.add(right.scale(side * .5)).add(up.scale(-.45)).add(look.scale(.35)), right, up, look, lean, 1f, al, lm, side, .75f, .5f);
    }

    /** A helix that winds up the body as it turns to smoke (or back down as it re-forms). */
    private static void vortex(Vec3 pos, float m, float lm) {
        float inten = (float) Math.sin(Math.PI * m);
        if (inten < .05f) return;
        for (int strand = 0; strand < 2; strand++) {
            List<Vec3> pts = new ArrayList<>();
            for (int i = 0; i <= 20; i++) {
                float k = i / 20f;
                double ang = k * 10.0 + time * 4.0 + strand * Math.PI;
                double rad = .32 + .5 * (1 - m) + .12 * Math.sin(k * 6 + time * 2);
                pts.add(pos.add(Math.cos(ang) * rad, k * 1.7, Math.sin(ang) * rad));
            }
            tube(pts, .07f * inten + .02f, .02f, 130, 125, 150, 190 * inten, lm, false);
            tube(pts, .02f, .01f, 255, 150, 60, 150 * inten, 1f, true);
        }
    }

    // ------------------------------------------------------------------ the grip and the nova

    private static void grip(Player p, Entity target, Vec3 pos, boolean ownView, float pt, boolean smokeForm) {
        float h = target.getBbHeight(), w = target.getBbWidth();
        Vec3 to = target.getPosition(pt).add(0, h * .45, 0);
        Vec3 look = p.getViewVector(pt);
        Vec3 from = ownView ? p.getEyePosition(pt).add(look.scale(.8)).add(0, -.5, 0) : pos.add(0, smokeForm ? .35 : 1.1, 0);
        for (int strand = 0; strand < 3; strand++) {
            List<Vec3> pts = new ArrayList<>();
            for (int i = 0; i <= 12; i++) {
                double k = i / 12.0, a = strand * 2.094 + k * 12 - time * 3, sway = Math.sin(k * Math.PI) * .28;
                pts.add(from.lerp(to, k).add(Math.cos(a) * sway, Math.sin(a) * sway, Math.sin(a + 1.5) * sway));
            }
            tube(pts, .1f, .06f, 100, 92, 128, 225, 1f, false);
        }
        // pulses of heat running down the arm toward the victim
        for (int i = 0; i < 4; i++) {
            double k = (time * .35 + i * .25) % 1.0;
            Vec3 c = from.lerp(to, k);
            float a = (float) Math.sin(Math.PI * k);
            blob(c, .055f, .055f, .055f, 0f, 0f, 0, 255, 160, 60, 220 * a, 1f, true);
            blob(c, .12f, .12f, .12f, 0f, 0f, 0, 255, 110, 30, 70 * a, 1f, true);
        }
        // five fingers curl around whatever is held
        for (int f = 0; f < 5; f++) {
            double base = f * Math.PI * 2 / 5 + time * .35;
            List<Vec3> pts = new ArrayList<>();
            for (int i = 0; i <= 10; i++) {
                double k = i / 10.0, a = base + k * 1.9, curl = Math.sin(Math.PI * (.12 + .78 * k)), rad = (w * .65 + .2) * curl;
                pts.add(to.add(Math.cos(a) * rad, (k - .5) * (h + .35), Math.sin(a) * rad));
            }
            tube(pts, .13f, .03f, 72, 66, 96, 235, 1f, false);
            Vec3 tip = pts.get(pts.size() - 1);
            blob(tip, .04f, .04f, .04f, 0f, 0f, 0, 255, 150, 50, 220, 1f, true);
        }
        for (int i = 0; i < 6; i++) {
            double a = time + i * 1.047;
            blob(to.add(Math.cos(a) * w, -h * .4, Math.sin(a) * w), .2f, .2f, .2f, 0f, .2f, i, 104, 98, 126, 130, 1f, false);
        }
    }

    private static void rings(SmokeClient.Ring r, long now, float pt) {
        for (int layer = 0; layer < 3; layer++) {
            float age = (now - r.start() + pt - layer * 2.2f) / 18f;
            if (age <= 0f || age > 1f) continue;
            double radius = .5 + 9 * (1 - Math.pow(1 - age, 3));
            float fade = 1f - age;
            List<Vec3> pts = new ArrayList<>();
            for (int i = 0; i <= 48; i++) {
                double a = i / 48.0 * Math.PI * 2;
                pts.add(r.at().add(Math.cos(a) * radius, Math.sin(a * 7 + time * 3) * .15 + layer * .35, Math.sin(a) * radius));
            }
            tube(pts, .45f * fade + .08f, .45f * fade + .08f, 150, 144, 172, 210 * fade, 1f, false);
            tube(pts, .05f * fade + .02f, .05f * fade + .02f, 255, 170, 80, 190 * fade, 1f, true);
        }
    }

    // ------------------------------------------------------------------ geometry

    private static final class Grid {
        final float[] x, y, z, nx, ny, nz, u, v;
        final int[] c;
        Grid(int n) { x = new float[n]; y = new float[n]; z = new float[n]; nx = new float[n]; ny = new float[n]; nz = new float[n]; u = new float[n]; v = new float[n]; c = new int[n]; }
    }

    private static void put(VertexConsumer out, Grid g, int i) {
        int col = g.c[i];
        out.addVertex(pose, g.x[i], g.y[i], g.z[i]).setColor((col >> 16) & 255, (col >> 8) & 255, col & 255, (col >>> 24) & 255)
                .setUv(g.u[i], g.v[i]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, g.nx[i], g.ny[i], g.nz[i]);
    }

    /** Soft per-vertex shading: translucent silhouette, sun lambert and a cool rim light. */
    private static int shade(float nx, float ny, float nz, double px, double py, double pz,
                             int r, int g, int b, float a, float lm, boolean glow) {
        float vx = (float) (cam.x - px), vy = (float) (cam.y - py), vz = (float) (cam.z - pz);
        float vl = Math.max(1e-4f, (float) Math.sqrt(vx * vx + vy * vy + vz * vz));
        float f = Math.min(1f, Math.abs(nx * vx + ny * vy + nz * vz) / vl);
        float alpha, k, rim;
        if (glow) {
            alpha = a * (.35f + .65f * (float) Math.sqrt(f));
            k = 1f;
            rim = 0f;
        } else {
            alpha = a * (.12f + .88f * f * f * (3f - 2f * f));
            float lam = Math.max(0f, (float) (nx * SUN.x + ny * SUN.y + nz * SUN.z));
            k = (.55f + .45f * lam) * lm;
            rim = (1f - f) * (1f - f) * 26f * lm;
        }
        int A = Mth.clamp((int) alpha, 0, 255), R = Mth.clamp((int) (r * k + rim), 0, 255),
                G = Mth.clamp((int) (g * k + rim), 0, 255), B = Mth.clamp((int) (b * k + rim * 1.3f), 0, 255);
        return (A << 24) | (R << 16) | (G << 8) | B;
    }

    private static void blob(Vec3 c, float rx, float ry, float rz, float yaw, float lump, int seed,
                             int r, int g, int b, float a, float lm, boolean glow) {
        if (a < 2f) return;
        Piece it = new Piece(c.distanceToSqr(cam), out -> buildBlob(out, c, rx, ry, rz, yaw, lump, seed, r, g, b, a, lm, glow));
        (glow ? GLOW_Q : SMOKE_Q).add(it);
    }

    private static void buildBlob(VertexConsumer out, Vec3 c, float rx, float ry, float rz, float yaw, float lump, int seed,
                                  int r, int g, int b, float a, float lm, boolean glow) {
        float big = Math.max(rx, Math.max(ry, rz));
        int rows = big > .18f ? 9 : 6, cols = rows * 3 / 2, stride = cols + 1;
        Grid gr = new Grid((rows + 1) * stride);
        float cy = Mth.cos(yaw), sy = Mth.sin(yaw);
        for (int i = 0; i <= rows; i++) {
            float th = PI * i / rows, st = Mth.sin(th), ct = Mth.cos(th);
            for (int j = 0; j <= cols; j++) {
                float ph = TAU * j / cols, sp = Mth.sin(ph), cp = Mth.cos(ph);
                float disp = 1f;
                if (lump > 0f)
                    disp += lump * (.6f * Mth.sin(3 * th + time * .9f + seed) * Mth.sin(3 * ph - time * 1.2f + seed * 1.7f)
                            + .4f * Mth.sin(5 * ph + 2 * th + time * 1.7f + seed));
                float ux = st * cp, uy = ct, uz = st * sp;
                float lx = ux * rx * disp, ly = uy * ry * disp, lz = uz * rz * disp;
                float wx = lx * cy - lz * sy, wz = lx * sy + lz * cy;
                float nx0 = ux / rx, ny0 = uy / ry, nz0 = uz / rz;
                float nl = Math.max(1e-5f, (float) Math.sqrt(nx0 * nx0 + ny0 * ny0 + nz0 * nz0));
                float nx = (nx0 * cy - nz0 * sy) / nl, ny = ny0 / nl, nz = (nx0 * sy + nz0 * cy) / nl;
                int k = i * stride + j;
                gr.x[k] = (float) c.x + wx; gr.y[k] = (float) c.y + ly; gr.z[k] = (float) c.z + wz;
                gr.nx[k] = nx; gr.ny[k] = ny; gr.nz[k] = nz;
                gr.u[k] = glow ? .5f : (float) j / cols + time * .015f + seed * .13f;
                gr.v[k] = glow ? .5f : (float) i / rows * .7f - time * .02f;
                gr.c[k] = shade(nx, ny, nz, gr.x[k], gr.y[k], gr.z[k], r, g, b, a, lm, glow);
            }
        }
        for (int i = 0; i < rows; i++)
            for (int j = 0; j < cols; j++) {
                put(out, gr, i * stride + j);
                put(out, gr, (i + 1) * stride + j);
                put(out, gr, (i + 1) * stride + j + 1);
                put(out, gr, i * stride + j + 1);
            }
    }

    private static void tube(List<Vec3> raw, float r0, float r1, int r, int g, int b, float a, float lm, boolean glow) {
        if (raw.size() < 2 || a < 2f) return;
        List<Vec3> pts = smooth(raw, 2);
        Vec3 mid = pts.get(pts.size() / 2);
        Piece it = new Piece(mid.distanceToSqr(cam), out -> buildTube(out, pts, r0, r1, r, g, b, a, lm, glow));
        (glow ? GLOW_Q : SMOKE_Q).add(it);
    }

    private static void buildTube(VertexConsumer out, List<Vec3> pts, float r0, float r1,
                                  int r, int g, int b, float a, float lm, boolean glow) {
        int n = pts.size(), sides = 7, ring = sides + 1;
        Grid gr = new Grid(n * ring);
        Vec3 prevU = null;
        float travelled = 0f;
        for (int i = 0; i < n; i++) {
            Vec3 t = (i == 0 ? pts.get(1).subtract(pts.get(0))
                    : i == n - 1 ? pts.get(n - 1).subtract(pts.get(n - 2))
                    : pts.get(i + 1).subtract(pts.get(i - 1)));
            if (t.lengthSqr() < 1e-10) t = new Vec3(0, 1, 0);
            t = t.normalize();
            Vec3 u;
            if (prevU == null) {
                u = t.cross(Math.abs(t.y) > .9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
            } else {
                u = prevU.subtract(t.scale(prevU.dot(t)));
                double l = u.length();
                u = l < 1e-5 ? t.cross(new Vec3(0, 1, 0)).normalize() : u.scale(1.0 / l);
            }
            prevU = u;
            Vec3 w = t.cross(u);
            float k = i / (float) (n - 1);
            float rad = Mth.lerp(k, r0, r1);
            float ak = a * (1f - k * .75f);
            if (i > 0) travelled += (float) pts.get(i).distanceTo(pts.get(i - 1));
            Vec3 p = pts.get(i);
            for (int s = 0; s <= sides; s++) {
                float ang = TAU * s / sides;
                Vec3 nrm = u.scale(Mth.cos(ang)).add(w.scale(Mth.sin(ang)));
                int q = i * ring + s;
                gr.x[q] = (float) (p.x + nrm.x * rad); gr.y[q] = (float) (p.y + nrm.y * rad); gr.z[q] = (float) (p.z + nrm.z * rad);
                gr.nx[q] = (float) nrm.x; gr.ny[q] = (float) nrm.y; gr.nz[q] = (float) nrm.z;
                gr.u[q] = glow ? .5f : (float) s / sides;
                gr.v[q] = glow ? .5f : travelled * 1.3f - time * .35f;
                gr.c[q] = shade(gr.nx[q], gr.ny[q], gr.nz[q], gr.x[q], gr.y[q], gr.z[q], r, g, b, ak, lm, glow);
            }
        }
        for (int i = 0; i < n - 1; i++)
            for (int s = 0; s < sides; s++) {
                put(out, gr, i * ring + s);
                put(out, gr, (i + 1) * ring + s);
                put(out, gr, (i + 1) * ring + s + 1);
                put(out, gr, i * ring + s + 1);
            }
    }

    /** Catmull-Rom smoothing, so tendrils and arms flow instead of showing their control points. */
    private static List<Vec3> smooth(List<Vec3> p, int sub) {
        if (p.size() < 3) return p;
        List<Vec3> out = new ArrayList<>();
        for (int i = 0; i < p.size() - 1; i++) {
            Vec3 p0 = p.get(Math.max(i - 1, 0)), p1 = p.get(i), p2 = p.get(i + 1), p3 = p.get(Math.min(i + 2, p.size() - 1));
            for (int s = 0; s < sub; s++) {
                double t = s / (double) sub, t2 = t * t, t3 = t2 * t;
                out.add(new Vec3(cr(p0.x, p1.x, p2.x, p3.x, t, t2, t3), cr(p0.y, p1.y, p2.y, p3.y, t, t2, t3), cr(p0.z, p1.z, p2.z, p3.z, t, t2, t3)));
            }
        }
        out.add(p.get(p.size() - 1));
        return out;
    }

    private static double cr(double a, double b, double c, double d, double t, double t2, double t3) {
        return .5 * ((2 * b) + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t2 + (-a + 3 * b - 3 * c + d) * t3);
    }
}
