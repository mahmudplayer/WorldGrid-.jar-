package dev.worldgrid.mixin;

import dev.worldgrid.AdvancedVideoSettingsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VideoSettingsScreen.class)
public abstract class VideoSettingsMixin extends Screen {
    protected VideoSettingsMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("RETURN"), require = 0)
    private void wg$addAdvancedVideoButton(CallbackInfo ci) {
        int btnW = Math.min(200, this.width - 24);
        int x = this.width - btnW - 14;
        int y = Math.min(this.height - 32, Math.max(64, this.height / 2 + 24));

        this.addRenderableWidget(Button.builder(
                Component.literal("Advanced Video Settings"),
                b -> {
                    Minecraft mc = this.minecraft != null ? this.minecraft : Minecraft.getInstance();
                    if (mc != null) {
                        mc.setScreenAndShow(new AdvancedVideoSettingsScreen(this));
                    }
                }
        ).bounds(x, y, btnW, 20).build());
    }
}
