package com.smokemod;

import net.minecraft.world.entity.player.Player;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Who is currently smoke. Client and server are kept apart for singleplayer. */
public final class SmokeState {
    public static final Set<UUID> SERVER = ConcurrentHashMap.newKeySet();
    public static final Set<UUID> CLIENT = ConcurrentHashMap.newKeySet();

    public static boolean isSmoke(Player p) {
        if (p.level() == null) return false;
        return (p.level().isClientSide ? CLIENT : SERVER).contains(p.getUUID());
    }
}
