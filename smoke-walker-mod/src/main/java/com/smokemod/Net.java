package com.smokemod;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import java.util.UUID;

public final class Net {
    public static final int FORM = 0, SURGE = 1, GRIP_ON = 2, GRIP_OFF = 3, NOVA = 4;

    public record Action(int id) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(SmokeMod.id("action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, Action::id, Action::new);
        @Override public Type<Action> type() { return TYPE; }
    }

    public record State(UUID player, boolean smoke, int grip, float energy, float surge, float nova) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(SmokeMod.id("state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, State::player, ByteBufCodecs.BOOL, State::smoke,
                ByteBufCodecs.VAR_INT, State::grip, ByteBufCodecs.FLOAT, State::energy,
                ByteBufCodecs.FLOAT, State::surge, ByteBufCodecs.FLOAT, State::nova, State::new);
        @Override public Type<State> type() { return TYPE; }
    }

    public record Nova(double x, double y, double z) implements CustomPacketPayload {
        public static final Type<Nova> TYPE = new Type<>(SmokeMod.id("nova"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Nova> CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Nova::x, ByteBufCodecs.DOUBLE, Nova::y, ByteBufCodecs.DOUBLE, Nova::z, Nova::new);
        @Override public Type<Nova> type() { return TYPE; }
    }

    static void register() {
        PayloadTypeRegistry.playC2S().register(Action.TYPE, Action.CODEC);
        PayloadTypeRegistry.playS2C().register(State.TYPE, State.CODEC);
        PayloadTypeRegistry.playS2C().register(Nova.TYPE, Nova.CODEC);
    }
}
