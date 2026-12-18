package com.smokemod.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.*;
import net.minecraft.util.Mth;

/** Smoke that billows (sprite evolves with age, grows, curls and fades) and glowing embers. */
public class SmokeParticle extends TextureSheetParticle {
    private final SpriteSet sprites;
    private final boolean ember;
    private final float spin, startSize, grow, phase;

    SmokeParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz,
                  SpriteSet sprites, boolean ember) {
        super(level, x, y, z);
        this.sprites = sprites;
        this.ember = ember;
        xd = dx; yd = dy; zd = dz;
        friction = ember ? .94f : .915f;
        hasPhysics = false;
        lifetime = ember ? 14 + random.nextInt(14) : 28 + random.nextInt(22);
        startSize = ember ? .05f + random.nextFloat() * .04f : .16f + random.nextFloat() * .2f;
        grow = ember ? -.65f : 1.8f + random.nextFloat();
        spin = (random.nextFloat() - .5f) * .1f;
        phase = random.nextFloat() * 6.28f;
        roll = oRoll = random.nextFloat() * 6.28f;
        quadSize = startSize;
        if (!ember) {
            float c = .42f + random.nextFloat() * .4f;
            setColor(c, c, Math.min(1f, c * 1.08f));
        }
        alpha = 0f;
        setSpriteFromAge(sprites);
    }

    @Override
    public void tick() {
        oRoll = roll;
        super.tick();
        if (removed) return;
        roll += spin;
        float life = Mth.clamp(age / (float) lifetime, 0f, 1f);
        setSpriteFromAge(sprites);
        if (ember) {
            yd += .002;
            alpha = (float) Math.pow(1f - life, .7);
        } else {
            yd += .0012;
            xd += Math.sin(age * .25 + phase) * .0016;
            zd += Math.cos(age * .22 + phase) * .0016;
            float in = Mth.clamp(life / .12f, 0f, 1f);
            alpha = in * in * (3f - 2f * in) * (float) Math.pow(1f - life, 1.25) * .8f;
        }
    }

    /** Evaluated per frame, so growth is smooth instead of stepping 20 times a second. */
    @Override
    public float getQuadSize(float partial) {
        float life = Mth.clamp((age + partial) / lifetime, 0f, 1f);
        return ember ? startSize * (1f + grow * life) : startSize * (1f + grow * (1f - (1f - life) * (1f - life)));
    }

    @Override public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }

    @Override
    public int getLightColor(float partial) {
        if (ember) return 0xF000F0;
        // never fully black in caves or at night: smoke here glows a little
        int base = super.getLightColor(partial);
        int block = Math.max((base & 0xFFFF) >> 4, 5), sky = Math.max(((base >> 16) & 0xFFFF) >> 4, 5);
        return (block << 4) | (sky << 20);
    }
}
