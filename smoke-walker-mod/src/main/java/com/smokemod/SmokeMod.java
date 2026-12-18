package com.smokemod;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

public class SmokeMod implements ModInitializer {
    public static final String MOD = "smokemod";
    public static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD, path); }

    public static final Item CORE = new Item(new Item.Properties().stacksTo(1));
    public static final TagKey<Block> PASSABLE = TagKey.create(Registries.BLOCK, id("smoke_passable"));
    public static final SimpleParticleType PUFF = FabricParticleTypes.simple();
    public static final SimpleParticleType EMBER = FabricParticleTypes.simple();

    public static final SoundEvent SHIFT_IN = sound("shift_in"), SHIFT_OUT = sound("shift_out"),
            SURGE = sound("surge"), GRIP = sound("grip"), HURL = sound("hurl"),
            NOVA = sound("nova"), DRIFT = sound("drift");

    private static SoundEvent sound(String name) {
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id(name), SoundEvent.createVariableRangeEvent(id(name)));
    }

    @Override
    public void onInitialize() {
        Registry.register(BuiltInRegistries.ITEM, id("smoke_core"), CORE);
        Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("puff"), PUFF);
        Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("ember"), EMBER);
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(e -> e.accept(CORE));
        Net.register();
        Powers.register();
    }
}
