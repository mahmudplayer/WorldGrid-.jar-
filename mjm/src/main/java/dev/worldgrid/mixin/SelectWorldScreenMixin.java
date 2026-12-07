package dev.worldgrid.mixin;

import dev.worldgrid.WorldGridScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SelectWorldScreen.class)
public class SelectWorldScreenMixin {
    @Unique private Screen wg$parent;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void wg$ctor(Screen parent, CallbackInfo ci) { this.wg$parent = parent; }

    @Inject(method = "init", at = @At("HEAD"), cancellable = true)
    private void wg$init(CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        Screen p = wg$parent;
        mc.execute(() -> mc.setScreenAndShow(new WorldGridScreen(p)));
        ci.cancel();
    }
}
