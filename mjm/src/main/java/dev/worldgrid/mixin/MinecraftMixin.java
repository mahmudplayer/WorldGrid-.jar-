package dev.worldgrid.mixin;

import dev.worldgrid.ThumbnailCapture;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MinecraftMixin {
    @Inject(method = "tick", at = @At("RETURN"), require = 0)
    private void wg$onTick(CallbackInfo ci) {
        ThumbnailCapture.tick((Minecraft) (Object) this);
    }
}
