package com.smokemod.client;

import com.smokemod.SmokeMod;
import com.smokemod.SmokeState;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;

class DriftSound extends AbstractTickableSoundInstance {
    private final Player player;

    DriftSound(Player player) {
        super(SmokeMod.DRIFT, SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
        this.player = player;
        looping = true;
        delay = 0;
        volume = .15f;
        x = player.getX(); y = player.getY(); z = player.getZ();
    }

    @Override
    public void tick() {
        if (player.isRemoved() || !SmokeState.isSmoke(player)) { stop(); return; }
        x = player.getX(); y = player.getY(); z = player.getZ();
        float speed = (float) player.position().distanceTo(new net.minecraft.world.phys.Vec3(player.xo, player.yo, player.zo));
        volume = Math.min(.8f, .25f + speed);
        pitch = 1 + Math.min(.5f, speed * .4f);
    }
}
