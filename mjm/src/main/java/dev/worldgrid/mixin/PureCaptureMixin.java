package dev.worldgrid.mixin;

import dev.worldgrid.ThumbnailCapture;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.PauseScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PauseScreen.class)
public class PureCaptureMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private void wg$cancelPauseRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (ThumbnailCapture.isHidingMenu()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true, require = 0)
    private void wg$cancelPauseExtract(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (ThumbnailCapture.isHidingMenu()) {
            ci.cancel();
        }
    }
}
