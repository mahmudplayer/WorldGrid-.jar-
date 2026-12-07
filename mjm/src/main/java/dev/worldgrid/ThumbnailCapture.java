package dev.worldgrid;

import com.mojang.blaze3d.platform.NativeImage;
import dev.worldgrid.mixin.GameRendererAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.level.storage.LevelResource;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class ThumbnailCapture {
    private static boolean active;
    private static boolean hideMenu;
    private static boolean hidHud;
    private static int ticks;
    private static Path outputFile;
    private static Runnable onComplete;

    public static boolean isHidingMenu() {
        return active && hideMenu;
    }

    public static boolean begin(Minecraft mc, Runnable afterCapture) {
        if (active) return false;
        var server = mc.getSingleplayerServer();
        if (server == null || mc.level == null || mc.gameRenderer == null) return false;

        outputFile = server.getWorldPath(LevelResource.ROOT).resolve("thumbnail.png");
        onComplete = afterCapture;
        ticks = 0;
        active = true;
        hideMenu = true;
        hidHud = false;

        if (mc.gui != null && mc.gui.hud != null && !mc.gui.hud.isHidden()) {
            mc.gui.hud.toggle();
            hidHud = true;
        }
        return true;
    }

    public static void tick(Minecraft mc) {
        if (!active) return;

        if (mc.level == null || mc.getSingleplayerServer() == null || mc.gameRenderer == null) {
            finish(mc, false);
            return;
        }

        ticks++;
        if (ticks == 3) {
            try {
                var target = ((GameRendererAccessor) mc.gameRenderer).wg$getMainRenderTarget();
                Screenshot.takeScreenshot(target, nativeImg -> {
                    try {
                        writeThumbnailPng(nativeImg);
                    } catch (Exception ex) {
                        ex.printStackTrace();
                    } finally {
                        nativeImg.close();
                        mc.execute(() -> finish(mc, true));
                    }
                });
            } catch (Throwable err) {
                err.printStackTrace();
                finish(mc, true);
            }
        } else if (ticks > 20) {
            finish(mc, true);
        }
    }

    private static void finish(Minecraft mc, boolean restoreHud) {
        if (!active) return;
        hideMenu = false;
        active = false;
        if (restoreHud && hidHud && mc != null && mc.level != null && mc.gui != null && mc.gui.hud != null && mc.gui.hud.isHidden()) {
            mc.gui.hud.toggle();
        }
        hidHud = false;
        Runnable action = onComplete;
        onComplete = null;
        if (action != null) {
            action.run();
        }
    }

    private static void writeThumbnailPng(NativeImage img) throws Exception {
        int w = img.getWidth();
        int h = img.getHeight();
        BufferedImage raw = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = img.getPixel(x, y);
                int r = (argb >>> 16) & 0xFF;
                int g = (argb >>> 8) & 0xFF;
                int b = argb & 0xFF;
                raw.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }

        int cropW = w;
        int cropH = (w * 9) / 16;
        if (cropH > h) {
            cropH = h;
            cropW = (h * 16) / 9;
        }
        int sx = Math.max(0, (w - cropW) / 2);
        int sy = Math.max(0, (h - cropH) / 2);

        BufferedImage scaled = new BufferedImage(640, 360, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = scaled.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.drawImage(raw, 0, 0, 640, 360, sx, sy, sx + cropW, sy + cropH, null);
        g2.dispose();

        if (outputFile.getParent() != null) {
            Files.createDirectories(outputFile.getParent());
        }
        Path temp = outputFile.resolveSibling("thumbnail.png.tmp");
        ImageIO.write(scaled, "png", temp.toFile());
        Files.move(temp, outputFile, StandardCopyOption.REPLACE_EXISTING);
    }
}
