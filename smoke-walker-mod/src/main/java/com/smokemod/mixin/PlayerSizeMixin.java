package com.smokemod.mixin;

import com.smokemod.SmokeState;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public class PlayerSizeMixin {
    @Inject(method = "getDefaultDimensions", at = @At("HEAD"), cancellable = true)
    private void smokemod$shrink(Pose pose, CallbackInfoReturnable<EntityDimensions> cir) {
        if (SmokeState.isSmoke((Player) (Object) this))
            cir.setReturnValue(EntityDimensions.scalable(0.6f, 0.6f).withEyeHeight(0.4f));
    }
}
