package dev.worldgrid.mixin;

import dev.worldgrid.ThumbnailCapture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PauseScreen.class)
public class PauseScreenMixin {
    @Inject(method = "<init>*", at = @At("RETURN"), require = 0)
    private void wg$onPauseInit(CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.level != null) {
            ThumbnailCapture.begin(mc, null);
        }
    }
}
