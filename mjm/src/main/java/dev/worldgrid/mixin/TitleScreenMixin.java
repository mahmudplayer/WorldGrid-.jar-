package dev.worldgrid.mixin;

import dev.worldgrid.ShadowlessText;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Mixin(TitleScreen.class)
public class TitleScreenMixin {
    @Unique
    private final Map<Button, String> wg$labels = new HashMap<>();

    @Inject(method = "init", at = @At("RETURN"), require = 0)
    private void wg$layoutTitleScreen(CallbackInfo ci) {
        TitleScreen self = (TitleScreen) (Object) this;
        this.wg$labels.clear();

        Minecraft mc = Minecraft.getInstance();
        String lang = (mc != null && mc.getLanguageManager() != null)
                ? mc.getLanguageManager().getSelected().toLowerCase()
                : "en_us";
        boolean turkish = lang.startsWith("tr");
        String playLabel = turkish ? "Oyna" : "Play";

        Button playBtn = null;
        Button optionsBtn = null;
        Button quitBtn = null;
        List<Button> extraBtns = new ArrayList<>();

        for (GuiEventListener child : self.children()) {
            if (!(child instanceof Button btn)) continue;
            String raw = btn.getMessage().getString().trim();
            String lower = raw.toLowerCase();

            if (wg$isCopyrightText(lower)) {
                btn.visible = false;
                btn.active = false;
            } else if (wg$isMultiplayerOrRealms(lower)) {
                btn.visible = false;
                btn.active = false;
            } else if (wg$isSingleplayer(lower)) {
                this.wg$labels.put(btn, playLabel);
                btn.setMessage(Component.empty());
                playBtn = btn;
            } else if (wg$isOptions(lower)) {
                this.wg$labels.put(btn, raw);
                btn.setMessage(Component.empty());
                optionsBtn = btn;
            } else if (wg$isQuit(lower)) {
                this.wg$labels.put(btn, raw);
                btn.setMessage(Component.empty());
                quitBtn = btn;
            } else {
                this.wg$labels.put(btn, raw);
                btn.setMessage(Component.empty());
                extraBtns.add(btn);
            }
        }

        int btnW = Math.min(200, Math.max(120, Math.round(200 * 0.84f)));
        int btnH = Math.round(20 * 1.8f);
        int gap = 3;
        int centerX = (self.width - btnW) / 2;
        int startY = Math.max(54, self.height / 4 + 24);

        if (playBtn != null) {
            playBtn.setWidth(btnW);
            playBtn.setHeight(btnH);
            playBtn.setPosition(centerX, startY);
        }

        int nextY = startY + btnH + gap;
        if (optionsBtn != null) {
            optionsBtn.setWidth(btnW);
            optionsBtn.setHeight(btnH);
            optionsBtn.setPosition(centerX, nextY);
            nextY += btnH + gap;
        }

        if (quitBtn != null) {
            quitBtn.setWidth(btnW);
            quitBtn.setHeight(btnH);
            quitBtn.setPosition(centerX, nextY);
            nextY += btnH + gap + 3;
        }

        if (!extraBtns.isEmpty()) {
            int extraH = 20;
            int extraGap = 3;
            int perRow = Math.min(3, extraBtns.size());
            int extraW = Math.max(56, (btnW - extraGap * (perRow - 1)) / perRow);
            int rowUsedW = extraW * perRow + extraGap * (perRow - 1);
            int rowStartX = (self.width - rowUsedW) / 2;

            for (int i = 0; i < extraBtns.size(); i++) {
                Button b = extraBtns.get(i);
                int r = i / perRow;
                int c = i % perRow;
                int bx = rowStartX + c * (extraW + extraGap);
                int by = nextY + r * (extraH + extraGap);
                if (by + extraH > self.height - 22) {
                    by = Math.max(startY, self.height - 22 - extraH);
                }
                b.setWidth(extraW);
                b.setHeight(extraH);
                b.setPosition(bx, by);
            }
        }
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"), require = 0)
    private void wg$drawBedrockButtons(GuiGraphicsExtractor g, int mx, int my, float pt, CallbackInfo ci) {
        TitleScreen self = (TitleScreen) (Object) this;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.font == null) return;

        for (GuiEventListener child : self.children()) {
            if (!(child instanceof Button btn) || !btn.visible) continue;

            int x = btn.getX();
            int y = btn.getY();
            int w = btn.getWidth();
            int h = btn.getHeight();
            boolean hover = btn.active && mx >= x && mx < x + w && my >= y && my < y + h;

            int baseFace = !btn.active ? 0xFF7A7A7A : (hover ? 0xFFDADADA : 0xFFC6C6C6);
            int topBevel  = !btn.active ? 0xFF969696 : (hover ? 0xFFF7F7F7 : 0xFFE8E8E8);
            int botBevel  = !btn.active ? 0xFF565656 : (hover ? 0xFF767676 : 0xFF646464);
            int border    = hover ? 0xFFFFFFFF : 0xFF141414;

            g.fill(x + 1, y + 3, x + w + 1, y + h + 2, 0x55000000);
            g.fill(x, y, x + w, y + h, baseFace);
            g.fill(x + 1, y + 1, x + w - 1, y + 3, topBevel);
            g.fill(x + 1, y + 1, x + 3, y + h - 1, topBevel);
            g.fill(x + 1, y + h - 3, x + w - 1, y + h - 1, botBevel);
            g.fill(x + w - 3, y + 1, x + w - 1, y + h - 1, botBevel);
            g.fill(x, y, x + w, y + 1, border);
            g.fill(x, y + h - 1, x + w, y + h, border);
            g.fill(x, y, x + 1, y + h, border);
            g.fill(x + w - 1, y, x + w, y + h, border);

            String label = this.wg$labels.getOrDefault(btn, "");
            if (!label.isEmpty()) {
                int textColor = !btn.active ? 0xFF3A3A3A : (hover ? 0xFFFFFF55 : 0xFF1E1E1E);
                int textY = y + (h - mc.font.lineHeight) / 2 + 1;
                wg$drawShadowlessCentered(g, mc.font, label, x + w / 2, textY, textColor);
            }
        }
    }

        @Unique
    private static void wg$drawShadowlessCentered(GuiGraphicsExtractor g, Font font, String text, int centerX, int y, int color) {
        ShadowlessText.drawCentered(g, font, text, centerX, y, color);
    }

    @Unique
    private static Object[] wg$buildArgs(Class<?>[] p, Font font, String text, Component comp, int drawX, int centerX, int y, int color) {
        int n = p.length;
        Object[] args = new Object[n];
        int intIdx = 0;
        for (int i = 0; i < n; i++) {
            Class<?> c = p[i];
            if (i == n - 1 && c == boolean.class) {
                args[i] = false;
            } else if (c == Font.class) {
                args[i] = font;
            } else if (c == String.class) {
                args[i] = text;
            } else if (Component.class.isAssignableFrom(c)) {
                args[i] = comp;
            } else if (c == int.class) {
                if (intIdx == 0) args[i] = drawX;
                else if (intIdx == 1) args[i] = y;
                else if (intIdx == 2) args[i] = color;
                else return null;
                intIdx++;
            } else {
                return null;
            }
        }
        return intIdx == 3 ? args : null;
    }

    @Unique
    private static boolean wg$isCopyrightText(String lowerMsg) {
        return lowerMsg.contains("mojang")
                || lowerMsg.contains("telif")
                || lowerMsg.contains("copyright")
                || lowerMsg.contains("dağıtmayın");
    }

    @Unique
    private static boolean wg$isMultiplayerOrRealms(String lowerMsg) {
        return lowerMsg.contains("multiplayer")
                || lowerMsg.contains("çok oyunculu")
                || lowerMsg.contains("cok oyunculu")
                || lowerMsg.contains("realms");
    }

    @Unique
    private static boolean wg$isSingleplayer(String lowerMsg) {
        return lowerMsg.contains("singleplayer")
                || lowerMsg.contains("tek oyunculu")
                || lowerMsg.equals("play")
                || lowerMsg.equals("oyna");
    }

    @Unique
    private static boolean wg$isOptions(String lowerMsg) {
        return lowerMsg.contains("options") || lowerMsg.contains("ayarlar");
    }

    @Unique
    private static boolean wg$isQuit(String lowerMsg) {
        return lowerMsg.contains("quit") || lowerMsg.contains("çık") || lowerMsg.contains("cik");
    }
}
