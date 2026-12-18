package com.smokemod.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.smokemod.SmokeState;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
public class HideBodyMixin {
    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"), cancellable = true)
    private void smokemod$hide(LivingEntity e, float yaw, float pt, PoseStack pose, MultiBufferSource buf, int light, CallbackInfo ci) {
        if (e instanceof Player p && SmokeState.isSmoke(p)) ci.cancel();
    }
}
