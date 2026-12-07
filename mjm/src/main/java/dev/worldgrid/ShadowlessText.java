package dev.worldgrid;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Method;

public final class ShadowlessText {
    private ShadowlessText() {}

    public static void drawCentered(GuiGraphicsExtractor g, Font font, String text, int centerX, int y, int color) {
        if (g == null || font == null || text == null || text.isEmpty()) return;
        int drawX = centerX - font.width(text) / 2;
        drawLeft(g, font, text, drawX, y, color);
    }

    public static void drawLeft(GuiGraphicsExtractor g, Font font, String text, int x, int y, int color) {
        if (g == null || font == null || text == null || text.isEmpty()) return;
        Component comp = Component.literal(text);

        for (Method m : g.getClass().getMethods()) {
            int pc = m.getParameterCount();
            if (pc >= 5) {
                Class<?>[] p = m.getParameterTypes();
                if (p[pc - 1] == boolean.class) {
                    Object[] args = buildArgs(p, font, text, comp, x, y, color);
                    if (args != null) {
                        try {
                            m.invoke(g, args);
                            return;
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        }

        g.text(font, comp, x, y, color);
    }

    private static Object[] buildArgs(Class<?>[] p, Font font, String text, Component comp, int x, int y, int color) {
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
                if (intIdx == 0) args[i] = x;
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
}
