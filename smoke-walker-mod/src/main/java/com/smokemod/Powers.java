package com.smokemod;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** All gameplay is decided on the server. */
public final class Powers {
    private static final int FORM_TICKS = 16;   // length of the dissolve animation on the client
    private static final int SURGE_TICKS = 9;

    private static final class Data {
        float energy = 100;
        LivingEntity grip;
        long formReady, surgeReady, novaReady;
        int surging, formTicks;
    }
    private static final Map<UUID, Data> DATA = new HashMap<>();
    private static Data data(ServerPlayer p) { return DATA.computeIfAbsent(p.getUUID(), k -> new Data()); }

    static void register() {
        ServerPlayNetworking.registerGlobalReceiver(Net.Action.TYPE, (msg, ctx) -> act(ctx.player(), msg.id()));
        ServerTickEvents.END_SERVER_TICK.register(server -> server.getPlayerList().getPlayers().forEach(Powers::tick));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(entity instanceof Player p && SmokeState.isSmoke(p)
                        && (source.getDirectEntity() != null || source.is(DamageTypeTags.IS_FALL))));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            leave(handler.player, true);
            DATA.remove(handler.player.getUUID());
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server ->
                server.getPlayerList().getPlayers().forEach(p -> leave(p, true)));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> { DATA.clear(); SmokeState.SERVER.clear(); });
        EntityTrackingEvents.START_TRACKING.register((tracked, viewer) -> {
            if (tracked instanceof ServerPlayer p) ServerPlayNetworking.send(viewer, state(p));
        });
    }

    private static Net.State state(ServerPlayer p) {
        Data d = data(p);
        long now = p.serverLevel().getGameTime();
        float surge = Mth.clamp(1f - (d.surgeReady - now) / 25f, 0f, 1f);
        float nova = Mth.clamp(1f - (d.novaReady - now) / 100f, 0f, 1f);
        return new Net.State(p.getUUID(), SmokeState.isSmoke(p), d.grip == null ? -1 : d.grip.getId(), d.energy, surge, nova);
    }

    private static void sync(ServerPlayer p) {
        Net.State s = state(p);
        ServerPlayNetworking.send(p, s);
        for (ServerPlayer other : PlayerLookup.tracking(p)) if (other != p) ServerPlayNetworking.send(other, s);
    }

    private static boolean hasCore(ServerPlayer p) { return p.getInventory().countItem(SmokeMod.CORE) > 0; }

    private static boolean pay(ServerPlayer p, float cost) {
        if (p.isCreative()) return true;
        Data d = data(p);
        if (d.energy < cost) return false;
        d.energy -= cost;
        return true;
    }

    private static void act(ServerPlayer p, int action) {
        if (!p.isAlive() || p.isSpectator()) return;
        Data d = data(p);
        if (action == Net.GRIP_OFF) { release(p, true); return; }
        if (!hasCore(p)) {
            p.displayClientMessage(Component.literal("You need a Smoke Core in your inventory."), true);
            return;
        }
        long now = p.serverLevel().getGameTime();
        switch (action) {
            case Net.FORM -> {
                if (now < d.formReady) return;
                d.formReady = now + 20;
                if (SmokeState.isSmoke(p)) {
                    if (!leave(p, false)) p.displayClientMessage(Component.literal("Not enough room to re-form."), true);
                } else if (p.isCreative() || d.energy >= 15) enter(p);
            }
            case Net.SURGE -> {
                if (now < d.surgeReady || !pay(p, 12)) return;
                d.surgeReady = now + 25;
                d.surging = SURGE_TICKS;
                p.stopRiding();
                p.setDeltaMovement(p.getLookAngle().scale(1.9));
                p.hurtMarked = true;
                p.resetFallDistance();
                play(p, SmokeMod.SURGE, 1f);
                burst(p.serverLevel(), p.position().add(0, .5, 0), 30, .3);
            }
            case Net.GRIP_ON -> {
                if (d.grip != null) return;
                Vec3 eye = p.getEyePosition(), end = eye.add(p.getLookAngle().scale(20));
                EntityHitResult hit = ProjectileUtil.getEntityHitResult(p, eye, end,
                        new AABB(eye, end).inflate(1), e -> grabbable(p, e), 400);
                if (hit != null && p.hasLineOfSight(hit.getEntity()) && pay(p, 5)) {
                    d.grip = (LivingEntity) hit.getEntity();
                    play(p, SmokeMod.GRIP, 1f);
                    sync(p);
                }
            }
            case Net.NOVA -> {
                if (now < d.novaReady || !pay(p, 35)) return;
                d.novaReady = now + 100;
                nova(p);
            }
            default -> { }
        }
    }

    private static boolean harmable(ServerPlayer p, Entity e) {
        if (e == p || !(e instanceof LivingEntity) || e instanceof ArmorStand || !e.isAlive() || e.isSpectator()) return false;
        if (e instanceof OwnableEntity pet && p.getUUID().equals(pet.getOwnerUUID())) return false;
        if (e instanceof Player other) return p.server.isPvpAllowed() && p.canHarmPlayer(other) && !other.isCreative();
        return true;
    }

    private static boolean grabbable(ServerPlayer p, Entity e) {
        return harmable(p, e) && !(e instanceof WitherBoss || e instanceof Warden || e instanceof EnderDragon);
    }

    private static void nova(ServerPlayer p) {
        Vec3 c = p.position().add(0, .5, 0);
        for (Entity e : p.level().getEntities(p, p.getBoundingBox().inflate(8), e -> harmable(p, e))) {
            LivingEntity l = (LivingEntity) e;
            if (l.distanceTo(p) > 8 || !p.hasLineOfSight(l)) continue;
            l.hurt(p.damageSources().indirectMagic(p, p), 5);
            Vec3 away = l.position().subtract(p.position()).normalize();
            l.setDeltaMovement(away.x * 1.4, .6, away.z * 1.4);
            l.hurtMarked = true;
            l.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 80));
            l.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 80, 1));
        }
        play(p, SmokeMod.NOVA, 1.6f);
        burst(p.serverLevel(), c, 220, 1.2);
        p.serverLevel().sendParticles(ParticleTypes.FLASH, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        Net.Nova msg = new Net.Nova(c.x, c.y, c.z);
        ServerPlayNetworking.send(p, msg);
        for (ServerPlayer other : PlayerLookup.tracking(p)) if (other != p) ServerPlayNetworking.send(other, msg);
    }

    private static void enter(ServerPlayer p) {
        Data d = data(p);
        d.formTicks = 0;
        p.stopRiding();
        SmokeState.SERVER.add(p.getUUID());
        p.refreshDimensions();
        p.getAbilities().mayfly = true;
        p.getAbilities().flying = true;
        p.getAbilities().setFlyingSpeed(.07f);
        p.onUpdateAbilities();
        // a gentle lift while the body unravels
        p.setDeltaMovement(p.getDeltaMovement().add(0, .28, 0));
        p.hurtMarked = true;
        play(p, SmokeMod.SHIFT_IN, 1f);
        sync(p);
    }

    /** Returns false if there is no room to become solid again. */
    private static boolean leave(ServerPlayer p, boolean force) {
        release(p, false);
        if (!SmokeState.SERVER.remove(p.getUUID())) return true;
        // checked after removal, so bars and doors count as solid again
        if (!force && !p.level().noCollision(p, Player.STANDING_DIMENSIONS.makeBoundingBox(p.position()).deflate(1.0E-4))) {
            SmokeState.SERVER.add(p.getUUID());
            return false;
        }
        data(p).formTicks = 0;
        p.refreshDimensions();
        if (!p.isCreative() && !p.isSpectator()) {
            p.getAbilities().mayfly = false;
            p.getAbilities().flying = false;
        }
        p.getAbilities().setFlyingSpeed(.05f);
        p.onUpdateAbilities();
        p.removeEffect(MobEffects.INVISIBILITY);
        p.resetFallDistance();
        // short soft landing when you re-form in mid-air
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 60, 0, false, false, false));
        play(p, SmokeMod.SHIFT_OUT, 1f);
        sync(p);
        return true;
    }

    private static void release(ServerPlayer p, boolean hurl) {
        Data d = data(p);
        LivingEntity target = d.grip;
        if (target == null) return;
        d.grip = null;
        if (hurl && target.isAlive()) {
            target.hurt(p.damageSources().indirectMagic(p, p), 6);
            target.setDeltaMovement(p.getLookAngle().scale(2.2));
            target.hurtMarked = true;
            play(p, SmokeMod.HURL, 1f);
            burst(p.serverLevel(), target.getBoundingBox().getCenter(), 40, .4);
        }
        sync(p);
    }

    private static void tick(ServerPlayer p) {
        Data d = data(p);
        boolean smoke = SmokeState.isSmoke(p);
        if (!p.isAlive() || p.isSpectator()) { if (smoke) leave(p, true); else release(p, false); return; }
        if (smoke) {
            d.formTicks++;
            if (!p.isCreative()) d.energy = Math.max(0, d.energy - .25f);
            if (!p.getAbilities().mayfly) { p.getAbilities().mayfly = true; p.getAbilities().flying = true; p.onUpdateAbilities(); }
            // only vanish for real once the dissolve animation has finished, otherwise it could not be seen
            if (d.formTicks >= FORM_TICKS)
                p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 10, 0, false, false, false));
            p.resetFallDistance();
            if (d.energy <= 0 || !hasCore(p)) leave(p, false);
        } else if (d.grip == null) {
            d.energy = Math.min(100, d.energy + .6f);
        }

        // eased dash: starts fast, steers with your aim, then bleeds off smoothly
        if (d.surging > 0) {
            d.surging--;
            double speed = .5 + 1.5 * (d.surging / (double) SURGE_TICKS);
            p.setDeltaMovement(p.getLookAngle().scale(speed));
            p.hurtMarked = true;
            p.resetFallDistance();
            burst(p.serverLevel(), p.position().add(0, .5, 0), 6, .15);
        }

        if (d.grip != null) {
            LivingEntity t = d.grip;
            if (!t.isAlive() || t.level() != p.level() || t.distanceTo(p) > 32 || !hasCore(p) || !pay(p, .5f)) {
                release(p, false);
            } else {
                // spring toward the hold point with some damping so the victim glides instead of snapping
                Vec3 goal = p.getEyePosition().add(p.getLookAngle().scale(6)).subtract(0, t.getBbHeight() / 2, 0);
                Vec3 vel = t.getDeltaMovement().scale(.45).add(goal.subtract(t.position()).scale(.18));
                double len = vel.length();
                if (len > 1.6) vel = vel.scale(1.6 / len);
                t.setDeltaMovement(vel);
                t.hurtMarked = true;
                t.resetFallDistance();
            }
        }
        if (p.tickCount % 2 == 0) ServerPlayNetworking.send(p, state(p));
    }

    private static void play(ServerPlayer p, SoundEvent s, float volume) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), s, SoundSource.PLAYERS, volume,
                .95f + p.getRandom().nextFloat() * .1f);
    }

    private static void burst(ServerLevel level, Vec3 at, int count, double spread) {
        level.sendParticles(SmokeMod.PUFF, at.x, at.y, at.z, count, spread, spread, spread, .08);
        level.sendParticles(SmokeMod.EMBER, at.x, at.y, at.z, count / 6, spread, spread, spread, .05);
    }
}
