package dev.worldgrid;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

public class AdvancedVideoSettingsScreen extends Screen {
    private record ModEntry(String name, String id, Runnable opener) {}

    private final Screen parent;
    private final List<ModEntry> entries = new ArrayList<>();
    private Component status = Component.empty();

    public AdvancedVideoSettingsScreen(Screen parent) {
        super(Component.literal("Advanced Video Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.entries.clear();
        this.entries.add(new ModEntry("Sodium Video Settings", "sodium", () -> openByClasses(
                "net.caffeinemc.mods.sodium.client.gui.SodiumOptionsGUI",
                "me.jellysquid.mods.sodium.client.gui.SodiumOptionsGUI"
        )));
        this.entries.add(new ModEntry("Iris Shader Packs", "iris", () -> openByClasses(
                "net.irisshaders.iris.gui.ShaderPackScreen",
                "net.coderbot.iris.gui.ShaderPackScreen"
        )));
        this.entries.add(new ModEntry("EntityCulling", "entityculling", () -> openClothOrConfig("entityculling")));
        this.entries.add(new ModEntry("MoreCulling", "moreculling", () -> openClothOrConfig("moreculling")));
        this.entries.add(new ModEntry("ImmediatelyFast", "immediatelyfast", () -> openClothOrConfig("immediatelyfast")));
        this.entries.add(new ModEntry("RenderScale", "renderscale", () -> openClothOrConfig("renderscale")));
        this.entries.add(new ModEntry("FerriteCore", "ferritecore", () -> openClothOrConfig("ferritecore")));
        this.entries.add(new ModEntry("Lithium", "lithium", () -> openClothOrConfig("lithium")));

        int leftW = Math.min(180, this.width / 3);
        this.addRenderableWidget(Button.builder(Component.literal("< Video Settings"), b -> this.onClose())
                .bounds(12, 10, 118, 20).build());

        int listX = leftW + 24;
        int listW = Math.max(180, this.width - listX - 20);
        int y = 44;

        for (ModEntry entry : this.entries) {
            boolean loaded = FabricLoader.getInstance().isModLoaded(entry.id());
            Button btn = Button.builder(
                    Component.literal(entry.name() + (loaded ? "" : " (Yok)")),
                    b -> {
                        if (!loaded) {
                            this.status = Component.literal(entry.name() + " yüklü değil");
                            return;
                        }
                        entry.opener().run();
                    }
            ).bounds(listX, y, listW, 20).build();
            btn.active = loaded;
            this.addRenderableWidget(btn);
            y += 24;
        }
    }

    private void openClothOrConfig(String modId) {
        if (openByClasses(
                "me.shedaniel.autoconfig.AutoConfig",
                "dev.worldgrid.compat." + modId + "ConfigScreen"
        )) {
            return;
        }
        for (ModContainer c : FabricLoader.getInstance().getAllMods()) {
            if (c.getMetadata().getId().equals(modId)) {
                this.status = Component.literal(c.getMetadata().getName() + " v" + c.getMetadata().getVersion().getFriendlyString());
                return;
            }
        }
        this.status = Component.literal("Ayrı arayüz bulunamadı");
    }

    private boolean openByClasses(String... classNames) {
        if (this.minecraft == null) return false;
        for (String cn : classNames) {
            try {
                Class<?> clazz = Class.forName(cn);
                for (Constructor<?> ctor : clazz.getConstructors()) {
                    Class<?>[] params = ctor.getParameterTypes();
                    if (params.length == 1 && Screen.class.isAssignableFrom(params[0])) {
                        Object inst = ctor.newInstance(this);
                        if (inst instanceof Screen s) {
                            this.minecraft.setScreenAndShow(s);
                            return true;
                        }
                    }
                }
                for (Method m : clazz.getMethods()) {
                    if (m.getParameterCount() == 1 && Screen.class.isAssignableFrom(m.getParameterTypes()[0])
                            && Screen.class.isAssignableFrom(m.getReturnType())) {
                        Object s = m.invoke(null, this);
                        if (s instanceof Screen scr) {
                            this.minecraft.setScreenAndShow(scr);
                            return true;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        this.status = Component.literal("Ekran açılamadı");
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractRenderState(g, mx, my, pt);
        int leftW = Math.min(180, this.width / 3);

        // Bedrock tarzı sol kategori paneli ve sağ ayar paneli
        g.fill(0, 0, this.width, this.height, 0xCC1B1B1B);
        g.fill(0, 0, this.width, 36, 0xEE262626);
        g.fill(0, 36, this.width, 37, 0xFF4A4A4A);

        g.fill(0, 37, leftW, this.height, 0xEE222222);
        g.fill(leftW, 37, leftW + 2, this.height, 0xFF4A4A4A);

        g.centeredText(this.font, this.title, this.width / 2, 14, 0xFFFFFFFF);
        g.text(this.font, Component.literal("PERFORMANCE"), 14, 48, 0xFFCCCCCC);
        g.text(this.font, Component.literal("Sodium / Iris / Mods"), 14, 62, 0xFF9A9A9A);

        if (!this.status.getString().isEmpty()) {
            g.text(this.font, this.status, 14, this.height - 18, 0xFFFFAA00);
        }

        for (var child : this.children()) {
            if (child instanceof Button b && b.visible) {
                b.extractRenderState(g, mx, my, pt);
            }
        }
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(this.parent);
        }
    }
}
