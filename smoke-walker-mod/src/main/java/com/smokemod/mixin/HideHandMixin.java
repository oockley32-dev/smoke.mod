package com.smokemod.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.smokemod.client.SmokeClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
public class HideHandMixin {
    @Inject(method = "renderHandsWithItems", at = @At("HEAD"), cancellable = true, require = 0)
    private void smokemod$hide(float pt, PoseStack pose, MultiBufferSource.BufferSource buf, LocalPlayer p, int light, CallbackInfo ci) {
        if (SmokeClient.morph(p, pt) > .2f) ci.cancel();
    }
}
