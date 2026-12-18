package com.smokemod.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.smokemod.client.SmokeClient;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Smoke players are drawn by our own renderer. While a player is mid-transformation the real body is
 * still drawn, but it whirls, squashes and shrinks into the cloud that is forming around it.
 */
@Mixin(LivingEntityRenderer.class)
public class HideBodyMixin {
    private static boolean smokemod$scaled;

    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void smokemod$head(LivingEntity e, float yaw, float pt, PoseStack pose, MultiBufferSource buf, int light, CallbackInfo ci) {
        smokemod$scaled = false;
        if (!(e instanceof Player p)) return;
        float m = SmokeClient.morph(p, pt);
        if (m >= .995f) { ci.cancel(); return; }
        if (m <= .001f) return;
        float t = m * m * (3f - 2f * m);
        pose.pushPose();
        smokemod$scaled = true;
        float bulge = 1f + .22f * (float) Math.sin(Math.PI * t);
        float xz = (1f - .55f * t) * bulge;
        pose.translate(0f, .30f * t, 0f);
        pose.mulPose(Axis.YP.rotationDegrees(t * t * 620f));
        pose.scale(xz, 1f - .8f * t, xz);
    }

    @Inject(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("RETURN"), require = 0)
    private void smokemod$tail(LivingEntity e, float yaw, float pt, PoseStack pose, MultiBufferSource buf, int light, CallbackInfo ci) {
        if (smokemod$scaled) { smokemod$scaled = false; pose.popPose(); }
    }
}
