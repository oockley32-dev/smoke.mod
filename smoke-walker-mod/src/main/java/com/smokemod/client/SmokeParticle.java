package com.smokemod.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.*;

public class SmokeParticle extends TextureSheetParticle {
    private final boolean ember;
    private final float spin, startSize;

    SmokeParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz,
                  SpriteSet sprites, boolean ember) {
        super(level, x, y, z);
        this.ember = ember;
        xd = dx; yd = dy; zd = dz;
        pickSprite(sprites);
        friction = .9f;
        hasPhysics = !ember;
        lifetime = (ember ? 16 : 30) + random.nextInt(16);
        startSize = ember ? .05f : .18f + random.nextFloat() * .2f;
        quadSize = startSize;
        spin = (random.nextFloat() - .5f) * .12f;
        roll = oRoll = random.nextFloat() * 6.28f;
        if (!ember) { float c = .35f + random.nextFloat() * .35f; setColor(c, c, c * 1.12f); }
    }

    @Override
    public void tick() {
        oRoll = roll;
        super.tick();
        roll += spin;
        float life = age / (float) lifetime;
        yd += ember ? .002 : .0015;
        quadSize = startSize * (ember ? 1 - life * .7f : 1 + life * 1.8f);
        alpha = Math.max(0, (1 - life) * (ember ? 1f : .8f));
    }

    @Override public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }
    @Override public int getLightColor(float pt) { return ember ? 0xF000F0 : super.getLightColor(pt); }
}
